package com.imzyyknox.gameturbo;

import android.app.ActivityManager;
import android.content.Context;
import java.io.File;

/** Honest, low-impact cleanup. Other apps are never force-killed by this ordinary-app path. */
public class Boost {
    static ActivityManager.MemoryInfo mem(Context c) {
        ActivityManager.MemoryInfo m = new ActivityManager.MemoryInfo();
        ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
        if (am != null) am.getMemoryInfo(m);
        return m;
    }

    /** Kept for source compatibility; Android controls memory reclamation of other packages. */
    @Deprecated
    static int killBg(Context c) { return 0; }

    static long size(File f) {
        if (f == null || !f.exists()) return 0;
        if (f.isFile()) return f.length();
        long n = 0;
        File[] files = f.listFiles();
        if (files != null) for (File child : files) n += size(child);
        return n;
    }

    static void wipe(File f, File keep) {
        if (f == null || !f.exists()) return;
        if (f.isDirectory()) {
            File[] files = f.listFiles();
            if (files != null) for (File child : files) wipe(child, keep);
        }
        if (keep == null || !f.equals(keep)) f.delete();
    }

    /** mode 0 = local turbo + own cache, 1 = RAM reading only, 2 = own cache only. */
    static String run(Context c, int mode) {
        long cacheKb = 0;
        if (mode != 1) {
            cacheKb = (size(c.getCacheDir()) + size(c.getExternalCacheDir())) >> 10;
            wipe(c.getCacheDir(), c.getCacheDir());
            if (c.getExternalCacheDir() != null) wipe(c.getExternalCacheDir(), c.getExternalCacheDir());
        }
        ActivityManager.MemoryInfo current = mem(c);
        long availableMb = Math.max(0, current.availMem >> 20);
        if (mode == 1) {
            return "RAM tersedia " + availableMb + " MB • " + AndroidDeviceInfo.label()
                    + " • aplikasi lain dikelola Android";
        }
        if (mode == 2) {
            return "Cache lokal KNOX dibersihkan: " + cacheKb + " KB • " + AndroidDeviceInfo.label();
        }
        return "Turbo lokal aktif • RAM tersedia " + availableMb + " MB • cache KNOX "
                + cacheKb + " KB • " + AndroidDeviceInfo.label();
    }
}
