package com.imzyyknox.gameturbo;

import android.content.Context;
import android.content.SharedPreferences;
import android.provider.Settings;

/** KNOX-local game presets. These remain useful even when Android GameManager/Shizuku is unavailable. */
final class GameModeEngine {
    static final String PERFORMANCE = "performance";
    static final String LOW_LATENCY = "low_latency";
    static final String BALANCED = "balanced";
    static final String BATTERY = "battery";
    static final String TOUCH = "touch";
    static final String COOL = "cool";

    private GameModeEngine() { }

    static String key(String pkg) { return "game_profile." + pkg + ".local_mode"; }

    static boolean hasSavedMode(Context context, String pkg) {
        return context.getSharedPreferences("turbo", Context.MODE_PRIVATE).contains(key(pkg));
    }

    static String applySaved(Context context, String pkg) {
        String mode = context.getSharedPreferences("turbo", Context.MODE_PRIVATE).getString(key(pkg), "");
        return mode.isEmpty() ? "" : applyLocal(context, pkg, mode);
    }

    static String applyLocal(Context context, String packageName, String mode) {
        if (packageName == null || !packageName.matches("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+")) {
            return "Pilih aplikasi/game terlebih dahulu.";
        }
        try { context.getPackageManager().getApplicationInfo(packageName, 0); }
        catch (Exception e) { return "Aplikasi tidak ditemukan. Pilih ulang dari daftar game."; }

        final boolean awake;
        final boolean wifi;
        final boolean touch;
        final boolean useMaxRefresh;
        final boolean use60Refresh;
        final String label;
        switch (mode) {
            case PERFORMANCE:
                awake = true; wifi = false; touch = false; useMaxRefresh = true; use60Refresh = false; label = "PERFORMANCE"; break;
            case LOW_LATENCY:
                awake = true; wifi = true; touch = true; useMaxRefresh = true; use60Refresh = false; label = "LOW LATENCY"; break;
            case BATTERY:
                awake = false; wifi = false; touch = false; useMaxRefresh = false; use60Refresh = true; label = "BATTERY SAVER"; break;
            case TOUCH:
                awake = true; wifi = false; touch = true; useMaxRefresh = true; use60Refresh = false; label = "TOUCH PRECISION"; break;
            case COOL:
                awake = true; wifi = false; touch = false; useMaxRefresh = false; use60Refresh = true; label = "COOL SESSION"; break;
            case BALANCED:
            default:
                mode = BALANCED; awake = false; wifi = false; touch = false; useMaxRefresh = false; use60Refresh = false; label = "BALANCED"; break;
        }

        SharedPreferences prefs = context.getSharedPreferences("turbo", Context.MODE_PRIVATE);
        prefs.edit()
                .putString(key(packageName), mode)
                .putBoolean("awake", awake)
                .putBoolean("thermal_guard", true)
                .putBoolean("net_boost", wifi)
                .putBoolean("active_game_awake", awake)
                .putString("active_game_package", packageName)
                .apply();

        StringBuilder result = new StringBuilder(label).append(" • ").append(GameDetector.labelFor(context, packageName));
        if (useMaxRefresh || use60Refresh) {
            try {
                if (Settings.System.canWrite(context)) {
                    int target = useMaxRefresh ? FpsEngine.pick(context, 0) : FpsEngine.pick(context, 60);
                    boolean applied = FpsEngine.apply(context, target);
                    result.append(applied ? " • layar " + target + " Hz" : " • refresh mengikuti sistem");
                } else {
                    result.append(" • refresh mengikuti sistem");
                }
            } catch (Throwable ignored) {
                result.append(" • refresh mengikuti sistem");
            }
        } else {
            try { FpsEngine.reset(context); } catch (Throwable ignored) { }
            result.append(" • refresh otomatis");
        }

        try {
            if (wifi) result.append(NetEngine.lockOn(context) ? " • Wi-Fi low-latency aktif" : " • Wi-Fi lock tidak tersedia");
            else NetEngine.lockOff();
        } catch (Throwable ignored) {
            result.append(" • Wi-Fi mengikuti sistem");
        }

        if (touch) {
            try {
                TouchEngine.Result tr = TouchEngine.apply(context, true, 1);
                result.append(tr.ok ? " • touch aktif" : " • touch opsional tidak tersedia");
            } catch (Throwable ignored) {
                result.append(" • touch mengikuti sistem");
            }
        } else if (mode.equals(BATTERY) || mode.equals(BALANCED) || mode.equals(COOL)) {
            try { TouchEngine.apply(context, false, 0); } catch (Throwable ignored) { }
        }

        try { FloatingService.applySessionSettings(context); } catch (Throwable ignored) { }
        return result.toString();
    }
}
