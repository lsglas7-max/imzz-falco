package com.imzyyknox.gameturbo;

import android.content.Context;
import android.content.SharedPreferences;
import android.provider.Settings;
import android.content.ContentResolver;
import java.util.List;

/** Applies only controls actually exposed by Android and keeps local modes usable without special access. */
final class ProfileEngine {
    private ProfileEngine() { }

    /** Local Battery Balance always activates; display refresh limiting is an optional system-side extra. */
    static boolean batteryBalance(Context context, boolean enabled) {
        SharedPreferences prefs = context.getSharedPreferences("turbo", Context.MODE_PRIVATE);
        boolean canWrite = Settings.System.canWrite(context);
        try {
            if (enabled) {
                if (!prefs.contains("battery_prev_awake")) {
                    prefs.edit()
                            .putBoolean("battery_prev_awake", prefs.getBoolean("awake", false))
                            .putBoolean("battery_prev_net", prefs.getBoolean("net_boost", false))
                            .apply();
                }
                prefs.edit().putBoolean("battery_profile", true)
                        .putBoolean("awake", false)
                        .putBoolean("net_boost", false)
                        .putBoolean("battery_display_applied", false)
                        .apply();
                NetEngine.lockOff();
                boolean displayApplied = false;
                if (canWrite) displayApplied = FpsEngine.apply(context, FpsEngine.pick(context, 60));
                prefs.edit().putBoolean("battery_display_applied", displayApplied).apply();
            } else {
                boolean previousAwake = prefs.getBoolean("battery_prev_awake", false);
                boolean previousNet = prefs.getBoolean("battery_prev_net", false);
                prefs.edit().putBoolean("battery_profile", false)
                        .putBoolean("awake", previousAwake)
                        .putBoolean("net_boost", previousNet)
                        .remove("battery_prev_awake")
                        .remove("battery_prev_net")
                        .putBoolean("battery_display_applied", false)
                        .apply();
                if (canWrite) FpsEngine.reset(context);
                if (previousNet) NetEngine.lockOn(context);
            }
            FloatingService.applySessionSettings(context);
            return true;
        } catch (Throwable error) {
            // Local state is still saved. A display OEM rejection must not make the whole switch unusable.
            prefs.edit().putBoolean("battery_profile", enabled).apply();
            FloatingService.applySessionSettings(context);
            return true;
        }
    }

    static String applyGraphics(Context c, int mode) {
        List<Integer> rates = FpsEngine.rates(c);
        if (rates.isEmpty()) return "Mode refresh rate tidak tersedia.";
        int target;
        switch (mode) {
            case 1: target = rates.get(rates.size() - 1); break;
            case 2: target = FpsEngine.pick(c, 60); break;
            case 3: target = rates.get(rates.size() - 1); break;
            case 4: target = rates.get(0); break;
            default:
                int thermal = android.os.Build.VERSION.SDK_INT >= 29
                        ? ((android.os.PowerManager) c.getSystemService(Context.POWER_SERVICE)).getCurrentThermalStatus() : 0;
                target = thermal >= 3 ? rates.get(0) : FpsEngine.pick(c, 60);
        }
        if (!FpsEngine.apply(c, target)) return "Izin Ubah setelan sistem diperlukan untuk menerapkan refresh rate.";
        return "Refresh rate layar diterapkan: " + target + " Hz. Kualitas tekstur/shader tetap diatur dari dalam game.";
    }
}
