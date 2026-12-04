package com.imzyyknox.gameturbo;

import android.app.ActivityManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.StatFs;
import java.util.Locale;

/** Small, measurable cleanup. It never force-stops or kills other people's apps. */
final class OptimizeEngine {
    private OptimizeEngine() { }
    interface Step { void line(String msg); }

    static final class Report {
        boolean ok;
        String summary = "";
    }

    static String size(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024L * 1024) return String.format(Locale.US, "%.0f KB", bytes / 1024d);
        if (bytes < 1024L * 1024 * 1024) return String.format(Locale.US, "%.1f MB", bytes / (1024d * 1024));
        return String.format(Locale.US, "%.2f GB", bytes / (1024d * 1024 * 1024));
    }

    static Report run(Context c, Step step) {
        Report report = new Report();
        ActivityManager.MemoryInfo beforeMemory = Boost.mem(c);
        long beforeRam = beforeMemory.availMem;
        long beforeStorage = new StatFs(c.getFilesDir().getPath()).getAvailableBytes();

        step.line("Mengecek kondisi RAM dan penyimpanan");
        step.line("Melepas cache sistem hanya jika penyimpanan rendah");
        CacheEngine.Result systemCache = CacheEngine.reclaim(c);

        step.line("Membersihkan cache sementara KNOX");
        long ownCache = Boost.size(c.getCacheDir())
                + (c.getExternalCacheDir() == null ? 0 : Boost.size(c.getExternalCacheDir()));
        Boost.wipe(c.getCacheDir(), c.getCacheDir());
        if (c.getExternalCacheDir() != null) Boost.wipe(c.getExternalCacheDir(), c.getExternalCacheDir());

        ActivityManager.MemoryInfo afterMemory = Boost.mem(c);
        long currentRam = Math.max(0, afterMemory.availMem >> 20);
        long afterStorage = new StatFs(c.getFilesDir().getPath()).getAvailableBytes();
        long storageChange = Math.max(0, afterStorage - beforeStorage);
        long ramChange = Math.max(0, afterMemory.availMem - beforeRam);

        StringBuilder result = new StringBuilder(AndroidDeviceInfo.label());
        result.append(" • RAM tersedia ").append(currentRam).append(" MB");
        if (ramChange > 0) result.append(" (+").append(ramChange >> 20).append(" MB selama proses)");
        result.append(" • cache KNOX ").append(size(ownCache));
        if (storageChange > 0) result.append(" • ruang +").append(size(storageChange));
        result.append(" • ").append(systemCache.msg);

        report.ok = systemCache.ok || ownCache > 0;
        report.summary = result.toString();
        SharedPreferences prefs = c.getSharedPreferences("turbo", Context.MODE_PRIVATE);
        prefs.edit().putLong("last_opt", System.currentTimeMillis())
                .putString("last_opt_info", "RAM " + currentRam + " MB • cache KNOX " + size(ownCache)).apply();
        return report;
    }
}
