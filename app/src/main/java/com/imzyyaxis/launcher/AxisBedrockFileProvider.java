package com.imzyyaxis.launcher;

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

/** Narrow, read-only provider for generated .mcpack files handed to Minecraft. */
public final class AxisBedrockFileProvider extends ContentProvider {
    private static final String AUTH_SUFFIX = ".bedrockfiles";

    public static Uri getUriForFile(Context context, File file) throws IOException {
        File root = new File(context.getCacheDir(), "bedrock-export").getCanonicalFile();
        File canonical = file.getCanonicalFile();
        if (!canonical.getPath().startsWith(root.getPath() + File.separator) || !canonical.isFile()) {
            throw new IOException("File di luar direktori ekspor Bedrock AXIS.");
        }
        String authority = context.getPackageName() + AUTH_SUFFIX;
        return new Uri.Builder().scheme("content").authority(authority).appendPath("bedrock-export").appendPath(canonical.getName()).build();
    }

    @Override public boolean onCreate() { return true; }

    @Override public String getType(Uri uri) { return "application/octet-stream"; }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        File file;
        try { file = resolve(uri); } catch (Exception exception) { return null; }
        String[] columns = projection == null ? new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE} : projection;
        MatrixCursor cursor = new MatrixCursor(columns);
        Object[] row = new Object[columns.length];
        for (int i = 0; i < columns.length; i++) {
            if (OpenableColumns.DISPLAY_NAME.equals(columns[i])) row[i] = file.getName();
            else if (OpenableColumns.SIZE.equals(columns[i])) row[i] = file.length();
        }
        cursor.addRow(row);
        return cursor;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (!"r".equals(mode)) throw new FileNotFoundException("Provider Bedrock hanya mendukung read-only.");
        try { return ParcelFileDescriptor.open(resolve(uri), ParcelFileDescriptor.MODE_READ_ONLY); }
        catch (Exception exception) { throw new FileNotFoundException(exception.getMessage()); }
    }

    private File resolve(Uri uri) throws IOException {
        if (uri == null || uri.getPathSegments().size() != 2 || !"bedrock-export".equals(uri.getPathSegments().get(0))) {
            throw new IOException("URI Bedrock tidak valid.");
        }
        Context context = getContext();
        if (context == null) throw new IOException("Provider belum terhubung ke Context.");
        File root = new File(context.getCacheDir(), "bedrock-export").getCanonicalFile();
        File file = new File(root, uri.getPathSegments().get(1)).getCanonicalFile();
        if (!file.getPath().startsWith(root.getPath() + File.separator) || !file.isFile()) throw new IOException("File ekspor tidak ditemukan.");
        return file;
    }

    @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException("Read-only provider"); }
    @Override public int delete(Uri uri, String selection, String[] selectionArgs) { throw new UnsupportedOperationException("Read-only provider"); }
    @Override public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) { throw new UnsupportedOperationException("Read-only provider"); }
}
