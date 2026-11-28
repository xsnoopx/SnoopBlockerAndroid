package com.xsnoopx.snoopblocker;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.util.Log;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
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
        HttpURLConnection connection = null;
        try {
            URL url = new URL(UPDATE_URL);
            connection = (HttpURLConnection) url.openConnection();
            connection.setConnectTimeout(12000);
            connection.setReadTimeout(15000);
            connection.setRequestProperty("User-Agent", "SnoopBlocker/" + BuildConfig.VERSION_NAME);
            connection.setRequestProperty("Cache-Control", "no-cache");
            int status = connection.getResponseCode();
            if (status < 200 || status >= 300) {
                throw new IOException("Servidor de atualização respondeu " + status);
            }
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
            if (apkUrl.isEmpty()) throw new IOException("URL do APK ausente.");
            if (sha256.length() != 64) throw new IOException("SHA-256 da atualização inválido.");
            if (fileName.isEmpty()) fileName = "SnoopBlocker-" + versionName + ".apk";
            return new UpdateInfo(versionCode, versionName, apkUrl, fileName, size, sha256, notes);
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    public static File download(Context context, UpdateInfo info, Progress progress) throws Exception {
        File dir = new File(context.getCacheDir(), "updates");
        if (!dir.exists() && !dir.mkdirs()) throw new IOException("Não foi possível criar a pasta de atualização.");
        String safeName = new File(info.fileName).getName();
        if (!safeName.toLowerCase().endsWith(".apk")) safeName = "SnoopBlocker-update.apk";
        File target = new File(dir, safeName);
        File partial = new File(dir, safeName + ".part");
        HttpURLConnection connection = null;
        try {
            URL url = new URL(info.url);
            connection = (HttpURLConnection) url.openConnection();
            connection.setConnectTimeout(15000);
            connection.setReadTimeout(30000);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty("User-Agent", "SnoopBlocker/" + BuildConfig.VERSION_NAME);
            int status = connection.getResponseCode();
            if (status < 200 || status >= 300) {
                throw new IOException("Download respondeu " + status);
            }
            long total = connection.getContentLengthLong();
            long downloaded = 0L;
            byte[] buffer = new byte[16384];
            try (InputStream input = connection.getInputStream();
                 FileOutputStream output = new FileOutputStream(partial)) {
                int read;
                while ((read = input.read(buffer)) != -1) {
                    output.write(buffer, 0, read);
                    downloaded += read;
                    if (progress != null) progress.onProgress(downloaded, total);
                }
                output.flush();
            }
            if (downloaded <= 0) throw new IOException("O APK baixado está vazio.");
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
            context.startActivity(new Intent(Settings.ACTION_SECURITY_SETTINGS));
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

    private static String readAll(InputStream input) throws IOException {
        StringBuilder builder = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(input, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) builder.append(line).append('\n');
        }
        return builder.toString();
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