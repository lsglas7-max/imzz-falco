package com.imzyyknox.gameturbo;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Small one-time prompt guard for optional developer-settings guidance. Runtime permissions
 * and special access are otherwise requested only from the feature that needs them.
 */
final class Perm {
    private Perm() { }

    private static SharedPreferences sp(Context c) { return c.getSharedPreferences("turbo", Context.MODE_PRIVATE); }

    /** True only the first time this optional guidance is shown. */
    static boolean first(Context c, String key) {
        SharedPreferences p = sp(c);
        if (p.getBoolean("ask_" + key, false)) return false;
        p.edit().putBoolean("ask_" + key, true).apply();
        return true;
    }

    /** Clear one-time guidance flags if a future feature explicitly offers a retry. */
    static void resetAll(Context c) {
        SharedPreferences p = sp(c);
        SharedPreferences.Editor e = p.edit();
        for (String k : p.getAll().keySet()) {
            if (k.startsWith("ask_") || k.startsWith("wiz_")) e.remove(k);
        }
        e.putBoolean("write_settings_prompted", false);
        e.apply();
    }
}
