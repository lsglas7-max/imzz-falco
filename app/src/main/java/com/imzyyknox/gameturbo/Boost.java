package com.imzyyknox.gameturbo;

import android.app.ActivityManager;
import android.content.Context;

/** Lightweight status/boost helper. It never deletes this app's cache or another app's data. */
public class Boost {
    static ActivityManager.MemoryInfo mem(Context c) {
        ActivityManager.MemoryInfo m = new ActivityManager.MemoryInfo();
        ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
        if (am != null) am.getMemoryInfo(m);
        return m;
    }

    /** Android controls reclamation of background memory; ordinary apps do not kill other apps. */
    @Deprecated
    static int killBg(Context c) { return 0; }

    /** mode 0 = lightweight turbo status, 1 = RAM reading, 2 = cache message only (no local wipe). */
    static String run(Context c, int mode) {
        ActivityManager.MemoryInfo current = mem(c);
        long availableMb = Math.max(0, current.availMem >> 20);
        if (mode == 1) {
            return "RAM tersedia " + availableMb + " MB • " + AndroidDeviceInfo.label()
                    + " • aplikasi lain dikelola Android";
        }
        if (mode == 2) {
            return "Cache Game Turbo tetap aman • gunakan PER APP untuk membersihkan aplikasi lain";
        }
        return "Turbo lokal aktif • RAM tersedia " + availableMb + " MB • cache Game Turbo tidak disentuh • "
                + AndroidDeviceInfo.label();
    }
}
