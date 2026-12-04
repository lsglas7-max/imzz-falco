package com.imzyyknox.gameturbo;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.text.TextUtils;
import android.util.Log;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Applies the device ANGLE texture sampling profile to detected game packages.
 *
 * ANGLE is selected per package through documented Settings.Global lists. Vulkan
 * feature overrides are a debug system property read by ANGLE when a new renderer
 * context initializes; they are not a universal system-wide texture filter for
 * native OpenGL/Vulkan drivers.
 */
final class AngleEngine {
    private static final String TAG = "KnoxAngleAuto";
    private static final String FEATURE_OVERRIDES =
            "forceNearestFiltering:forceNearestMipFiltering:forceTextureLodOffset4";
    private static final AtomicBoolean RUNNING = new AtomicBoolean(false);
    private static volatile long lastAttemptAt;

    private AngleEngine() { }

    static void scheduleAutoApply(Context context) {
        if (context == null || !ShizukuEngine.isRunning() || !ShizukuEngine.hasPermission()) return;
        long now = android.os.SystemClock.elapsedRealtime();
        if (now - lastAttemptAt < 5000L || !RUNNING.compareAndSet(false, true)) return;
        lastAttemptAt = now;
        Context app = context.getApplicationContext();
        Thread worker = new Thread(() -> {
            ApplyResult result;
            try {
                result = applyNow(app);
                Log.i(TAG, result.message);
                app.getSharedPreferences("turbo", Context.MODE_PRIVATE).edit()
                        .putLong("angle_last_apply_at", System.currentTimeMillis())
                        .putString("angle_last_apply_status", result.message)
                        .putBoolean("angle_last_apply_ok", result.success)
                        .apply();
            } catch (Throwable error) {
                String message = "ANGLE auto-apply gagal: " + safeMessage(error);
                Log.w(TAG, message);
                app.getSharedPreferences("turbo", Context.MODE_PRIVATE).edit()
                        .putLong("angle_last_apply_at", System.currentTimeMillis())
                        .putString("angle_last_apply_status", message)
                        .putBoolean("angle_last_apply_ok", false)
                        .apply();
            } finally {
                RUNNING.set(false);
            }
        }, "knox-angle-auto-apply");
        worker.setDaemon(true);
        worker.start();
    }

    static ApplyResult applyNow(Context context) throws Exception {
        if (!ShizukuEngine.isRunning() || !ShizukuEngine.hasPermission()) {
            return new ApplyResult(false, "Shizuku shell belum tersedia; ANGLE belum diterapkan.", 0);
        }

        ShizukuEngine.Result support = ShizukuEngine.readAngleSupportProperty();
        if (support.isSuccess() && "false".equalsIgnoreCase(support.stdout.trim())) {
            return new ApplyResult(false, "Firmware menyatakan ANGLE tidak didukung (ro.gfx.angle.supported=false).", 0);
        }

        List<String> detected = detectGamePackages(context);
        if (detected.isEmpty()) {
            return new ApplyResult(false, "Belum ada paket game yang terdeteksi.", 0);
        }

        // This property is intentionally set before package selection changes. ANGLE
        // reads it when creating a renderer; already-running game processes must be relaunched.
        ShizukuEngine.Result propertyWrite = ShizukuEngine.setAngleTextureFeatureOverrides();
        ShizukuEngine.Result propertyRead = ShizukuEngine.readAngleTextureFeatureOverrides();
        boolean propertyVerified = propertyRead.isSuccess()
                && FEATURE_OVERRIDES.equals(propertyRead.stdout.trim());

        ShizukuEngine.Result oldPackagesResult = ShizukuEngine.readAngleGlobalSetting("angle_gl_driver_selection_pkgs");
        ShizukuEngine.Result oldValuesResult = ShizukuEngine.readAngleGlobalSetting("angle_gl_driver_selection_values");
        if (!oldPackagesResult.isSuccess() || !oldValuesResult.isSuccess()) {
            return new ApplyResult(false, "Tidak dapat membaca daftar ANGLE Settings.Global.", 0);
        }

        LinkedHashMap<String, String> mapping = parseExistingMapping(oldPackagesResult.stdout, oldValuesResult.stdout, context);
        for (String pkg : detected) mapping.put(pkg, "angle");

        ArrayList<String> packages = new ArrayList<>(mapping.keySet());
        ArrayList<String> drivers = new ArrayList<>();
        for (String pkg : packages) drivers.add(mapping.get(pkg));
        String packageValue = TextUtils.join(",", packages);
        String driverValue = TextUtils.join(",", drivers);

        ShizukuEngine.Result currentPackages = oldPackagesResult;
        ShizukuEngine.Result currentValues = oldValuesResult;
        if (!packageValue.equals(normalizeSetting(currentPackages.stdout))
                || !driverValue.equals(normalizeSetting(currentValues.stdout))) {
            // The two documented lists are parallel arrays. Write both and verify readback.
            ShizukuEngine.Result writePackages = ShizukuEngine.writeAngleGlobalSetting(
                    "angle_gl_driver_selection_pkgs", packageValue);
            ShizukuEngine.Result writeValues = ShizukuEngine.writeAngleGlobalSetting(
                    "angle_gl_driver_selection_values", driverValue);
            if (!writePackages.isSuccess() || !writeValues.isSuccess()) {
                return new ApplyResult(false, "ANGLE package mapping ditolak oleh Settings.Global.", detected.size());
            }
            currentPackages = ShizukuEngine.readAngleGlobalSetting("angle_gl_driver_selection_pkgs");
            currentValues = ShizukuEngine.readAngleGlobalSetting("angle_gl_driver_selection_values");
        }

        boolean mappingVerified = currentPackages.isSuccess() && currentValues.isSuccess()
                && packageValue.equals(normalizeSetting(currentPackages.stdout))
                && driverValue.equals(normalizeSetting(currentValues.stdout));
        boolean okay = mappingVerified && propertyVerified;
        String message = "ANGLE " + (mappingVerified ? "package mapping verified" : "package mapping not verified")
                + " • " + detected.size() + " game package(s)"
                + " • feature property " + (propertyVerified ? "verified" : propertyWrite.message());
        if (mappingVerified) message += " • aktif pada peluncuran berikutnya untuk aplikasi GLES yang memakai ANGLE";
        return new ApplyResult(okay, message, detected.size());
    }

    static List<String> detectGamePackages(Context context) {
        LinkedHashSet<String> result = new LinkedHashSet<>();
        PackageManager pm = context.getPackageManager();
        try {
            List<ApplicationInfo> installed = pm.getInstalledApplications(PackageManager.GET_META_DATA);
            for (ApplicationInfo info : installed) {
                if (info == null || info.packageName == null || info.packageName.equals(context.getPackageName())) continue;
                if (pm.getLaunchIntentForPackage(info.packageName) == null) continue;
                if (info.category == ApplicationInfo.CATEGORY_GAME) addIfValid(result, info.packageName, pm);
            }
        } catch (Throwable error) {
            Log.w(TAG, "PackageManager game category scan unavailable", error);
        }

        // Preserve KNOX's existing manually-added games and Minecraft launcher detections.
        try {
            for (GameDetector.Game game : GameDetector.detect(context)) addIfValid(result, game.packageName, pm);
        } catch (Throwable ignored) { }

        android.content.SharedPreferences prefs = context.getSharedPreferences("turbo", Context.MODE_PRIVATE);
        addCsv(result, prefs.getString("game_pkgs", ""), pm);
        addIfValid(result, prefs.getString("saved_game_package", ""), pm);
        addIfValid(result, prefs.getString("active_game_package", ""), pm);
        result.remove(context.getPackageName());
        return new ArrayList<>(result);
    }

    private static LinkedHashMap<String, String> parseExistingMapping(String rawPackages, String rawValues, Context context) {
        LinkedHashMap<String, String> result = new LinkedHashMap<>();
        String p = normalizeSetting(rawPackages);
        String v = normalizeSetting(rawValues);
        if (p.isEmpty() || v.isEmpty()) return result;
        String[] packages = p.split(",");
        String[] values = v.split(",");
        PackageManager pm = context.getPackageManager();
        int count = Math.min(packages.length, values.length);
        for (int i = 0; i < count; i++) {
            String pkg = packages[i].trim();
            String driver = values[i].trim().toLowerCase(java.util.Locale.ROOT);
            if (!isValidPackage(pkg) || !("angle".equals(driver) || "native".equals(driver) || "default".equals(driver))) continue;
            try { pm.getApplicationInfo(pkg, 0); }
            catch (PackageManager.NameNotFoundException notInstalled) { continue; }
            result.put(pkg, driver);
        }
        return result;
    }

    private static void addCsv(Set<String> target, String raw, PackageManager pm) {
        if (raw == null || raw.trim().isEmpty()) return;
        for (String item : raw.split(",")) addIfValid(target, item.trim(), pm);
    }

    private static void addIfValid(Set<String> target, String pkg, PackageManager pm) {
        if (pkg == null || pkg.trim().isEmpty()) return;
        String value = pkg.trim();
        if (!isValidPackage(value)) return;
        try {
            pm.getApplicationInfo(value, 0);
            target.add(value);
        } catch (PackageManager.NameNotFoundException ignored) { }
        catch (Throwable ignored) { }
    }

    private static boolean isValidPackage(String pkg) {
        return pkg != null && pkg.matches("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+");
    }

    private static String normalizeSetting(String value) {
        if (value == null) return "";
        String v = value.trim();
        return (v.isEmpty() || "null".equalsIgnoreCase(v)) ? "" : v;
    }

    private static String safeMessage(Throwable error) {
        String message = error == null ? null : error.getMessage();
        if (message == null || message.trim().isEmpty()) return error == null ? "unknown" : error.getClass().getSimpleName();
        return message.length() > 220 ? message.substring(0, 220) : message;
    }

    static final class ApplyResult {
        final boolean success;
        final String message;
        final int gamePackages;
        ApplyResult(boolean success, String message, int gamePackages) {
            this.success = success;
            this.message = message;
            this.gamePackages = gamePackages;
        }
    }
}
