package com.imzyyknox.gameturbo;

import android.content.Context;
import android.os.StatFs;
import java.io.File;

/** Cache inventory and storage status only. Package cleanup is always targeted to other apps. */
final class CacheEngine {
    static final class Result {
        long freed;
        boolean ok;
        String msg;
    }

    private static final long LOW_STORAGE_LIMIT = 512L * 1024 * 1024;

    static long cacheOf(Context context, String packageName) {
        if (context == null || packageName == null || packageName.equals(context.getPackageName())) return -1L;
        try {
            android.app.usage.StorageStatsManager stats = (android.app.usage.StorageStatsManager)
                    context.getSystemService(Context.STORAGE_STATS_SERVICE);
            return stats.queryStatsForPackage(android.os.storage.StorageManager.UUID_DEFAULT,
                    packageName, android.os.Process.myUserHandle()).getCacheBytes();
        } catch (Throwable ignored) {
            return -1L;
        }
    }

    /**
     * Deliberately avoids system-wide cache reclamation APIs because Android cannot exclude
     * this app from those operations. Other apps are cleaned only through the explicit
     * per-package Shizuku path, which rejects this package name.
     */
    static Result reclaim(Context context) {
        Result result = new Result();
        try {
            File files = context.getFilesDir();
            long available = new StatFs(files.getPath()).getAvailableBytes();
            result.freed = 0L;
            result.ok = true;
            result.msg = available < LOW_STORAGE_LIMIT
                    ? "Penyimpanan rendah • gunakan PER APP untuk cache aplikasi lain; cache Game Turbo tetap aman"
                    : "Penyimpanan cukup • tidak ada cache yang dihapus; cache Game Turbo tetap aman";
        } catch (Throwable error) {
            result.ok = false;
            result.msg = "Status penyimpanan tidak dapat dibaca: " + error.getClass().getSimpleName();
        }
        return result;
    }
}
