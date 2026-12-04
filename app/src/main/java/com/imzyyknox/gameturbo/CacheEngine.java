package com.imzyyknox.gameturbo;

import android.content.Context;
import android.os.StatFs;
import java.io.File;

/**
 * Safe cache maintenance. Android owns caches belonging to other packages; this engine
 * measures storage pressure and never allocates a huge temporary file to force cache eviction.
 */
final class CacheEngine {
    static final class Result {
        long freed;
        boolean ok;
        String msg;
    }

    private static final long LOW_STORAGE_LIMIT = 512L * 1024 * 1024;

    static long cacheOf(Context context, String packageName) {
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
     * Does not try to delete another application's cache directly. That is managed by Android
     * and the user-facing system cache-clear flow. This call only reports whether storage is low.
     */
    static Result reclaim(Context context) {
        Result result = new Result();
        try {
            File files = context.getFilesDir();
            long available = new StatFs(files.getPath()).getAvailableBytes();
            result.freed = 0L;
            result.ok = true;
            if (available < LOW_STORAGE_LIMIT) {
                if (ShizukuEngine.hasPermission()) {
                    long before = available;
                    ShizukuEngine.Result trim = ShizukuEngine.trimCaches(512);
                    long after = new StatFs(files.getPath()).getAvailableBytes();
                    result.freed = Math.max(0L, after - before);
                    result.ok = trim.isSuccess();
                    result.msg = trim.isSuccess()
                            ? "Android menyelesaikan trim cache" + (result.freed > 0 ? " • ruang +" + OptimizeEngine.size(result.freed) : "")
                            : "Android menolak trim cache: " + trim.message();
                } else {
                    result.msg = "Penyimpanan rendah • aktifkan Shizuku untuk trim cache sistem, atau gunakan BERSIHKAN TUNTAS";
                }
            } else {
                result.msg = "Penyimpanan cukup • trim cache sistem dilewati";
            }
        } catch (Throwable error) {
            result.ok = false;
            result.msg = "Status penyimpanan tidak dapat dibaca: " + error.getClass().getSimpleName();
        }
        return result;
    }
}
