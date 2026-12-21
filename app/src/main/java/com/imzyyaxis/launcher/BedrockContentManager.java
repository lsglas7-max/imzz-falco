package com.imzyyaxis.launcher;

import android.app.Activity;
import android.content.ContentResolver;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.provider.OpenableColumns;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.Locale;

/** Hands validated Bedrock content to the official Android game without modifying its private data. */
public final class BedrockContentManager {
    public static final String PACKAGE_STABLE = "com.mojang.minecraftpe";
    public static final String PACKAGE_PREVIEW = "com.mojang.minecraftpe.preview";
    private static final String PREFS = "axis_bedrock_content";
    private static final String HISTORY = "import_history";
    private static final String[] PACKAGES = {PACKAGE_STABLE, PACKAGE_PREVIEW};

    private BedrockContentManager() { }

    public static String queryDisplayName(ContentResolver resolver, Uri uri) {
        if (resolver == null || uri == null) return "bedrock-content";
        try (Cursor cursor = resolver.query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (index >= 0) {
                    String value = cursor.getString(index);
                    if (value != null && !value.trim().isEmpty()) return value;
                }
            }
        } catch (Exception ignored) { }
        String last = uri.getLastPathSegment();
        return last == null ? "bedrock-content" : last;
    }

    public static long querySize(ContentResolver resolver, Uri uri) {
        if (resolver == null || uri == null) return -1L;
        try (Cursor cursor = resolver.query(uri, new String[]{OpenableColumns.SIZE}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int index = cursor.getColumnIndex(OpenableColumns.SIZE);
                if (index >= 0 && !cursor.isNull(index)) return cursor.getLong(index);
            }
        } catch (Exception ignored) { }
        return -1L;
    }

    public static void persistReadPermission(Activity activity, Uri uri, int resultFlags) {
        if (activity == null || uri == null) return;
        if ((resultFlags & Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION) == 0) return;
        try {
            activity.getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (SecurityException ignored) {
            // Some document providers grant only a transient read permission. The immediate handoff still works.
        }
    }

    public static JSONObject openPickedContent(Activity activity, Uri sourceUri, String displayName,
                                                BedrockPackValidator.Result validation) {
        JSONObject result = new JSONObject();
        if (activity == null || sourceUri == null || validation == null || !validation.valid) {
            return failure(result, "File tidak lolos validasi Bedrock.");
        }
        String targetPackage = findInstalledMinecraft(activity.getPackageManager());
        if (targetPackage == null) {
            return failure(result, "Minecraft Bedrock Android tidak ditemukan. File belum diimpor; pasang Minecraft resmi lalu coba lagi.");
        }
        Uri importUri = sourceUri;
        String lower = displayName == null ? "" : displayName.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".zip")) {
            try {
                importUri = copyZipAsMcpack(activity, sourceUri, displayName);
            } catch (Exception exception) {
                return failure(result, "Gagal menyiapkan ZIP sebagai MCpack: " + safeMessage(exception));
            }
        }
        boolean opened = tryOpenContent(activity, targetPackage, importUri, displayName);
        if (!opened) return failure(result, "Minecraft terpasang, tetapi tidak menerima file ini melalui Android. File tidak ditandai sebagai berhasil diimpor.");
        recordHistory(activity, displayName, validation.kind, validation.expandedBytes, "HANDED_TO_MINECRAFT");
        try {
            result.put("ok", true);
            result.put("handedOff", true);
            result.put("imported", false);
            result.put("name", displayName == null ? "Bedrock content" : displayName);
            result.put("kind", validation.kind);
            result.put("entries", validation.entries);
            result.put("packageName", targetPackage);
            result.put("message", "File dibuka dengan Minecraft. AXIS belum dapat membaca hasil impor dari proses game; cek notifikasi Import Successful di Minecraft.");
        } catch (JSONException ignored) { }
        return result;
    }

    public static JSONObject openGeneratedMcpack(Activity activity, File pack) {
        JSONObject result = new JSONObject();
        if (activity == null || pack == null || !pack.isFile()) return failure(result, "File MCpack hasil template tidak ditemukan.");
        String targetPackage = findInstalledMinecraft(activity.getPackageManager());
        if (targetPackage == null) return failure(result, "Minecraft Bedrock tidak terpasang. Template tersimpan di cache AXIS, tetapi belum dikirim ke game.");
        try {
            Uri uri = AxisBedrockFileProvider.getUriForFile(activity, pack);
            boolean opened = tryOpenContent(activity, targetPackage, uri, pack.getName());
            if (!opened) return failure(result, "Minecraft tidak menerima template MCpack melalui Android.");
            recordHistory(activity, pack.getName(), "shader-template", pack.length(), "HANDED_TO_MINECRAFT");
            result.put("ok", true);
            result.put("handedOff", true);
            result.put("imported", false);
            result.put("name", pack.getName());
            result.put("packageName", targetPackage);
            result.put("message", "Template dibuka dengan Minecraft. Konfirmasi impor di Minecraft; GLSL Java tidak ikut diterjemahkan.");
            return result;
        } catch (Exception exception) {
            return failure(result, "Gagal membuka template: " + safeMessage(exception));
        }
    }

    public static JSONObject launchMinecraft(Activity activity) {
        JSONObject result = new JSONObject();
        String targetPackage = findInstalledMinecraft(activity.getPackageManager());
        if (targetPackage == null) return failure(result, "Minecraft Bedrock resmi tidak terpasang di perangkat ini.");
        try {
            Intent launch = activity.getPackageManager().getLaunchIntentForPackage(targetPackage);
            if (launch == null) return failure(result, "Minecraft terdeteksi, tetapi Android tidak menyediakan activity peluncur.");
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            activity.startActivity(launch);
            result.put("ok", true);
            result.put("packageName", targetPackage);
            result.put("message", "Minecraft Bedrock dibuka. AXIS tetap berada di proses terpisah.");
        } catch (Exception exception) {
            return failure(result, "Tidak dapat membuka Minecraft: " + safeMessage(exception));
        }
        return result;
    }

    public static JSONObject getStatus(Activity activity) {
        JSONObject result = new JSONObject();
        String packageName = findInstalledMinecraft(activity.getPackageManager());
        try {
            result.put("minecraftInstalled", packageName != null);
            result.put("packageName", packageName == null ? JSONObject.NULL : packageName);
            result.put("versionName", packageName == null ? JSONObject.NULL : getVersionName(activity.getPackageManager(), packageName));
            result.put("displayRefreshHz", getDisplayRefreshRate(activity));
            result.put("bedrockFpsAvailable", false);
            result.put("fpsMessage", "FPS proses Minecraft eksternal tidak diekspos ke AXIS. Angka Hz layar bukan FPS game.");
            result.put("history", getHistory(activity));
            result.put("integration", "OFFICIAL_APP_HANDOFF");
        } catch (JSONException ignored) { }
        return result;
    }

    private static boolean tryOpenContent(Activity activity, String packageName, Uri uri, String name) {
        String[] mimeTypes = {"application/octet-stream", "application/zip"};
        for (String mime : mimeTypes) {
            try {
                Intent intent = new Intent(Intent.ACTION_VIEW);
                intent.setPackage(packageName);
                intent.setDataAndType(uri, mime);
                intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
                intent.putExtra(Intent.EXTRA_TITLE, name == null ? "Minecraft Bedrock import" : name);
                activity.startActivity(intent);
                return true;
            } catch (Exception ignored) { }
        }
        return false;
    }

    private static Uri copyZipAsMcpack(Activity activity, Uri uri, String sourceName) throws Exception {
        File directory = new File(activity.getCacheDir(), "bedrock-export");
        if (!directory.exists() && !directory.mkdirs()) throw new IllegalStateException("Tidak dapat membuat folder sementara.");
        String safe = (sourceName == null ? "resource-pack" : sourceName).replaceAll("(?i)\\.zip$", "").replaceAll("[^A-Za-z0-9._-]", "_");
        if (safe.length() < 3) safe = "resource-pack";

        InputStream source = activity.getContentResolver().openInputStream(uri);
        if (source == null) throw new IllegalStateException("File sumber tidak dapat dibuka.");

        // Use a unique cache file: importing the same ZIP twice must not overwrite an
        // already staged pack, and a failed copy must never leave a visible .mcpack.
        File target = File.createTempFile(safe + "-", ".mcpack", directory);
        boolean complete = false;
        try (InputStream input = source; FileOutputStream output = new FileOutputStream(target, false)) {
            byte[] buffer = new byte[64 * 1024];
            int read;
            long total = 0;
            while ((read = input.read(buffer)) != -1) {
                total += read;
                if (total > 512L * 1024L * 1024L) throw new IllegalStateException("ZIP resource pack melebihi batas 512 MiB.");
                output.write(buffer, 0, read);
            }
            output.flush();
            complete = true;
        } finally {
            if (!complete && target.exists() && !target.delete()) target.deleteOnExit();
        }

        try {
            return AxisBedrockFileProvider.getUriForFile(activity, target);
        } catch (Exception exception) {
            if (target.exists() && !target.delete()) target.deleteOnExit();
            throw exception;
        }
    }

    private static String findInstalledMinecraft(PackageManager manager) {
        for (String candidate : PACKAGES) {
            try {
                if (Build.VERSION.SDK_INT >= 33) manager.getPackageInfo(candidate, PackageManager.PackageInfoFlags.of(0));
                else manager.getPackageInfo(candidate, 0);
                return candidate;
            } catch (PackageManager.NameNotFoundException ignored) { }
        }
        return null;
    }

    private static String getVersionName(PackageManager manager, String packageName) {
        try {
            PackageInfo info;
            if (Build.VERSION.SDK_INT >= 33) info = manager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0));
            else info = manager.getPackageInfo(packageName, 0);
            return info.versionName == null ? "unknown" : info.versionName;
        } catch (Exception exception) { return "unknown"; }
    }

    private static float getDisplayRefreshRate(Activity activity) {
        try {
            if (Build.VERSION.SDK_INT >= 30 && activity.getDisplay() != null) return activity.getDisplay().getRefreshRate();
            return activity.getWindowManager().getDefaultDisplay().getRefreshRate();
        } catch (Exception ignored) { return 0f; }
    }

    private static void recordHistory(Activity activity, String name, String kind, long bytes, String status) {
        try {
            SharedPreferences prefs = activity.getSharedPreferences(PREFS, Activity.MODE_PRIVATE);
            JSONArray old = new JSONArray(prefs.getString(HISTORY, "[]"));
            JSONArray next = new JSONArray();
            JSONObject item = new JSONObject();
            item.put("name", name == null ? "Bedrock content" : name);
            item.put("kind", kind == null ? "unknown" : kind);
            item.put("bytes", bytes);
            item.put("status", status);
            item.put("time", System.currentTimeMillis());
            next.put(item);
            for (int i = 0; i < old.length() && next.length() < 20; i++) next.put(old.getJSONObject(i));
            prefs.edit().putString(HISTORY, next.toString()).apply();
        } catch (Exception ignored) { }
    }

    private static JSONArray getHistory(Activity activity) {
        try { return new JSONArray(activity.getSharedPreferences(PREFS, Activity.MODE_PRIVATE).getString(HISTORY, "[]")); }
        catch (Exception ignored) { return new JSONArray(); }
    }

    private static JSONObject failure(JSONObject result, String message) {
        try { result.put("ok", false); result.put("message", message); } catch (JSONException ignored) { }
        return result;
    }

    private static String safeMessage(Exception exception) {
        return exception.getMessage() == null ? exception.getClass().getSimpleName() : exception.getMessage();
    }
}
