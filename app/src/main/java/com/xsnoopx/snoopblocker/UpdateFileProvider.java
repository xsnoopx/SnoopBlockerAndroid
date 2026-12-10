package com.xsnoopx.snoopblocker;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;

public class UpdateFileProvider extends ContentProvider {

    private static final String AUTHORITY_SUFFIX = ".updates";

    public static Uri getUriForFile(Context context, File file) throws IOException {
        File base = baseDir(context).getCanonicalFile();
        File canonicalFile = file.getCanonicalFile();
        if (!base.equals(canonicalFile.getParentFile())
                || !canonicalFile.isFile()
                || !canonicalFile.getName().toLowerCase().endsWith(".apk")) {
            throw new IOException("Arquivo fora da pasta de atualizações.");
        }
        return new Uri.Builder()
                .scheme("content")
                .authority(context.getPackageName() + AUTHORITY_SUFFIX)
                .appendPath(file.getName())
                .build();
    }

    private static File baseDir(Context context) {
        return new File(context.getCacheDir(), "updates");
    }

    private File fileForUri(Uri uri) throws IOException {
        if (uri == null || uri.getPathSegments().size() != 1) {
            throw new FileNotFoundException("Arquivo ausente.");
        }
        String name = uri.getLastPathSegment();
        if (name == null || name.isEmpty() || name.contains("/") || name.contains("\\")
                || !name.toLowerCase().endsWith(".apk")) {
            throw new FileNotFoundException("Arquivo ausente.");
        }
        File base = baseDir(getContext()).getCanonicalFile();
        File file = new File(base, name).getCanonicalFile();
        if (!base.equals(file.getParentFile())) {
            throw new FileNotFoundException("Arquivo fora da pasta de atualizações.");
        }
        return file;
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (!"r".equals(mode) && !"rb".equals(mode)) {
            throw new FileNotFoundException("Somente leitura.");
        }
        try {
            File file = fileForUri(uri);
            if (!file.isFile()) throw new FileNotFoundException("APK não encontrado.");
            return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
        } catch (IOException e) {
            throw new FileNotFoundException(e.getMessage());
        }
    }

    @Override
    public String getType(Uri uri) {
        try {
            return fileForUri(uri).isFile()
                    ? "application/vnd.android.package-archive" : null;
        } catch (IOException e) {
            return null;
        }
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection,
                        String[] selectionArgs, String sortOrder) {
        String[] columns = projection != null ? projection
                : new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
        MatrixCursor cursor = new MatrixCursor(columns, 1);
        try {
            File file = fileForUri(uri);
            Object[] row = new Object[columns.length];
            for (int i = 0; i < columns.length; i++) {
                if (OpenableColumns.DISPLAY_NAME.equals(columns[i])) row[i] = file.getName();
                else if (OpenableColumns.SIZE.equals(columns[i])) row[i] = file.length();
            }
            cursor.addRow(row);
        } catch (IOException ignored) {
        }
        return cursor;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        return 0;
    }
}