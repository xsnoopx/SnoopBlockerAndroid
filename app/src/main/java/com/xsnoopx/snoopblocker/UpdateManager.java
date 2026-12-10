package com.xsnoopx.snoopblocker;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.util.Log;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

public final class UpdateManager {

    private static final String TAG = "SnoopUpdate";
    public static final String UPDATE_URL = "https://snoop-apps.pages.dev/updates.json";
    public static final String KEY_AUTO_UPDATE = "auto_update";
    public static final String KEY_LAST_CHECK = "last_update_check";
    public static final long CHECK_INTERVAL_MS = 12L * 60L * 60L * 1000L;
    private static final String UPDATE_HOST = "snoop-apps.pages.dev";
    private static final int MAX_JSON_BYTES = 256 * 1024;
    private static final long MAX_APK_BYTES = 64L * 1024L * 1024L;
    private static final Object LOCK = new Object();

    private UpdateManager() {}

    public interface Progress {
        void onProgress(long downloaded, long total);
    }

    public static final class UpdateInfo {
        public final int versionCode;
        public final String versionName;
        public final String url;
        public final String fileName;
        public final long size;
        public final String sha256;
        public final String notes;

        UpdateInfo(int versionCode, String versionName, String url, String fileName,
                   long size, String sha256, String notes) {
            this.versionCode = versionCode;
            this.versionName = versionName;
            this.url = url;
            this.fileName = fileName;
            this.size = size;
            this.sha256 = sha256;
            this.notes = notes;
        }
    }

    public static UpdateInfo fetch(Context context) throws Exception {
        synchronized (LOCK) {
            return fetchLocked(context);
        }
    }

    private static UpdateInfo fetchLocked(Context context) throws Exception {
        HttpURLConnection connection = null;
        try {
            URL url = new URL(UPDATE_URL);
            connection = (HttpURLConnection) url.openConnection();
            connection.setConnectTimeout(12000);
            connection.setReadTimeout(15000);
            connection.setRequestProperty("User-Agent", "SnoopBlocker/" + BuildConfig.VERSION_NAME);
            connection.setRequestProperty("Cache-Control", "no-cache");
            connection.setInstanceFollowRedirects(false);
            int status = connection.getResponseCode();
            if (status < 200 || status >= 300) {
                throw new IOException("Servidor de atualização respondeu " + status);
            }
            validateUpdateUrl(connection.getURL().toString());
            long jsonLength = connection.getContentLengthLong();
            if (jsonLength > MAX_JSON_BYTES) throw new IOException("Resposta de atualização grande demais.");
            String body = readAll(connection.getInputStream());
            JSONObject root = new JSONObject(body);
            JSONObject apps = root.getJSONObject("apps");
            JSONObject app = apps.optJSONObject("blocker-android");
            if (app == null) throw new IOException("Entrada blocker-android ausente.");
            JSONObject android = app.getJSONObject("android");
            int versionCode = android.getInt("versionCode");
            String versionName = android.getString("versionName");
            String apkUrl = android.getString("url");
            String fileName = android.optString("file", "");
            long size = android.optLong("size", 0L);
            String sha256 = android.optString("sha256", "").toLowerCase();
            String notes = android.optString("notes", "");
            validateUpdateUrl(apkUrl);
            if (versionCode <= 0 || versionCode > 2000000000) {
                throw new IOException("Código de versão inválido.");
            }
            if (versionName.isEmpty() || versionName.length() > 64
                    || versionName.contains("/") || versionName.contains("\\")) {
                throw new IOException("Nome de versão inválido.");
            }
            if (size <= 0 || size > MAX_APK_BYTES) {
                throw new IOException("Tamanho da atualização inválido.");
            }
            if (!sha256.matches("[0-9a-f]{64}")) {
                throw new IOException("SHA-256 da atualização inválido.");
            }
            fileName = new File(fileName).getName();
            if (fileName.isEmpty() || !fileName.toLowerCase().endsWith(".apk")) {
                fileName = "SnoopBlocker-" + versionName + ".apk";
            }
            if (notes.length() > 2000) notes = notes.substring(0, 2000);
            return new UpdateInfo(versionCode, versionName, apkUrl, fileName, size, sha256, notes);
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    public static File download(Context context, UpdateInfo info, Progress progress) throws Exception {
        synchronized (LOCK) {
            return downloadLocked(context, info, progress);
        }
    }

    private static File downloadLocked(Context context, UpdateInfo info, Progress progress) throws Exception {
        File dir = new File(context.getCacheDir(), "updates");
        if (!dir.exists() && !dir.mkdirs()) throw new IOException("Não foi possível criar a pasta de atualização.");
        String safeName = new File(info.fileName).getName();
        if (!safeName.toLowerCase().endsWith(".apk")) safeName = "SnoopBlocker-update.apk";
        File target = new File(dir, safeName);
        File partial = new File(dir, safeName + ".part");
        validateUpdateUrl(info.url);
        if (info.size <= 0 || info.size > MAX_APK_BYTES
                || info.sha256 == null || !info.sha256.toLowerCase().matches("[0-9a-f]{64}")) {
            throw new IOException("Dados da atualização inválidos.");
        }
        HttpURLConnection connection = null;
        try {
            String currentUrl = info.url;
            int status = 0;
            for (int redirect = 0; redirect <= 5; redirect++) {
                validateUpdateUrl(currentUrl);
                connection = (HttpURLConnection) new URL(currentUrl).openConnection();
                connection.setConnectTimeout(15000);
                connection.setReadTimeout(30000);
                connection.setInstanceFollowRedirects(false);
                connection.setRequestProperty("User-Agent", "SnoopBlocker/" + BuildConfig.VERSION_NAME);
                status = connection.getResponseCode();
                if (status >= 300 && status < 400) {
                    String location = connection.getHeaderField("Location");
                    connection.disconnect();
                    connection = null;
                    if (location == null || redirect == 5) {
                        throw new IOException("Redirecionamento de download inválido.");
                    }
                    currentUrl = new URL(new URL(currentUrl), location).toString();
                    continue;
                }
                break;
            }
            if (connection == null || status < 200 || status >= 300) {
                throw new IOException("Download respondeu " + status);
            }
            validateUpdateUrl(connection.getURL().toString());
            long total = connection.getContentLengthLong();
            if (total > MAX_APK_BYTES || (total > 0 && total != info.size)) {
                throw new IOException("Tamanho do download não confere.");
            }
            total = info.size;
            long downloaded = 0L;
            byte[] buffer = new byte[16384];
            try (InputStream input = connection.getInputStream();
                 FileOutputStream output = new FileOutputStream(partial)) {
                int read;
                while ((read = input.read(buffer)) != -1) {
                    output.write(buffer, 0, read);
                    downloaded += read;
                    if (downloaded > info.size || downloaded > MAX_APK_BYTES) {
                        throw new IOException("Download maior que o esperado.");
                    }
                    if (progress != null) progress.onProgress(downloaded, total);
                }
                output.flush();
            }
            if (downloaded != info.size) {
                throw new IOException("Tamanho do APK baixado não confere.");
            }
            String actual = sha256(partial);
            if (!actual.equalsIgnoreCase(info.sha256)) {
                throw new IOException("SHA-256 não confere. O arquivo foi descartado.");
            }
            if (target.exists() && !target.delete()) {
                throw new IOException("Não foi possível substituir o APK anterior.");
            }
            if (!partial.renameTo(target)) throw new IOException("Não foi possível finalizar o APK.");
            return target;
        } catch (Exception e) {
            if (partial.exists()) partial.delete();
            throw e;
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    public static boolean canInstall(Context context) {
        if (Build.VERSION.SDK_INT < 26) return true;
        return context.getPackageManager().canRequestPackageInstalls();
    }

    public static void openInstallPermissionSettings(Context context) {
        try {
            Intent intent = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES);
            intent.setData(Uri.parse("package:" + context.getPackageName()));
            context.startActivity(intent);
        } catch (Exception e) {
            try {
                context.startActivity(new Intent(Settings.ACTION_SECURITY_SETTINGS));
            } catch (Exception ignored) {
                Log.w(TAG, "Não foi possível abrir as configurações de instalação", ignored);
            }
        }
    }

    public static void install(Context context, File apk) throws Exception {
        if (!apk.exists()) throw new IOException("APK de atualização não encontrado.");
        Uri uri = UpdateFileProvider.getUriForFile(context, apk);
        Intent intent = new Intent(Intent.ACTION_VIEW);
        intent.setDataAndType(uri, "application/vnd.android.package-archive");
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        context.startActivity(intent);
    }

    private static void validateUpdateUrl(String value) throws IOException {
        if (value == null || value.isEmpty()) throw new IOException("URL de atualização ausente.");
        URL url = new URL(value);
        if (!"https".equalsIgnoreCase(url.getProtocol())
                || !UPDATE_HOST.equalsIgnoreCase(url.getHost())
                || url.getUserInfo() != null
                || (url.getPort() != -1 && url.getPort() != 443)) {
            throw new IOException("URL de atualização não permitida.");
        }
    }

    private static String readAll(InputStream input) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int read;
        while ((read = input.read(buffer)) != -1) {
            if (output.size() + read > MAX_JSON_BYTES) {
                throw new IOException("Resposta de atualização grande demais.");
            }
            output.write(buffer, 0, read);
        }
        return output.toString(StandardCharsets.UTF_8.name());
    }

    private static String sha256(File file) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (FileInputStream input = new FileInputStream(file)) {
            byte[] buffer = new byte[16384];
            int read;
            while ((read = input.read(buffer)) != -1) digest.update(buffer, 0, read);
        }
        StringBuilder hex = new StringBuilder();
        for (byte b : digest.digest()) hex.append(String.format("%02x", b & 0xFF));
        return hex.toString();
    }

    public static String formatBytes(long bytes) {
        if (bytes <= 0) return "tamanho desconhecido";
        if (bytes < 1024L * 1024L) return String.format("%.0f KB", bytes / 1024.0);
        return String.format("%.1f MB", bytes / (1024.0 * 1024.0));
    }
}