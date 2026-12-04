package com.imzyyknox.gameturbo;

import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Catatan "kenapa floating mati": menyimpan crash terakhir dan membaca riwayat kematian proses dari Android
 * (ApplicationExitInfo), supaya penyebabnya kelihatan jelas: crash, RAM habis, dibunuh manajer baterai, dst.
 */
final class CrashGuard {
    private static final String PREF = "crashlog";

    private CrashGuard() { }

    private static SharedPreferences sp(Context c) { return c.getSharedPreferences(PREF, Context.MODE_PRIVATE); }

    /**
     * Pasang pencatat crash. Selama panel floating aktif, error di thread latar tidak lagi
     * mematikan seluruh proses (itu penyebab floating hilang tiba-tiba): thread itu saja yang berhenti.
     */
    static void install(final Context c) {
        final Context app = c.getApplicationContext() != null ? c.getApplicationContext() : c;
        final Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
            try { write(app, "CRASH di thread " + thread.getName(), error, true); } catch (Throwable ignored) { }
            boolean mainThread = thread == Looper.getMainLooper().getThread();
            if (!mainThread && FloatingService.running) return; // tahan: jangan bunuh proses overlay
            if (previous != null) previous.uncaughtException(thread, error);
        });
    }

    /**
     * Penjaga thread utama: bila ada error di callback UI saat floating aktif, error dicatat lalu
     * loop utama dilanjutkan. Dibatasi 6 kali per menit; kalau lebih, proses dibiarkan crash normal
     * supaya keadaan rusak tidak menumpuk.
     */
    static void installMainLoopGuard(final Context c) {
        final Context app = c.getApplicationContext() != null ? c.getApplicationContext() : c;
        new Handler(Looper.getMainLooper()).post(() -> {
            long windowStart = SystemClock.elapsedRealtime();
            int hits = 0;
            while (true) {
                try {
                    Looper.loop();
                    return; // loop utama berhenti normal
                } catch (Throwable error) {
                    try { write(app, "DITAHAN di thread utama", error, true); } catch (Throwable ignored) { }
                    long now = SystemClock.elapsedRealtime();
                    if (now - windowStart > 60000L) { windowStart = now; hits = 0; }
                    hits++;
                    if (!FloatingService.running || hits > 6) {
                        Thread.UncaughtExceptionHandler handler = Thread.getDefaultUncaughtExceptionHandler();
                        if (handler != null) handler.uncaughtException(Thread.currentThread(), error);
                        return;
                    }
                }
            }
        });
    }

    /** Error yang ditangkap dan diabaikan supaya floating tidak ikut mati. */
    static void record(Context c, String where, Throwable error) {
        try { write(c, "DITAHAN di " + where, error, false); } catch (Throwable ignored) { }
    }

    private static void write(Context c, String where, Throwable error, boolean sync) {
        StringWriter sw = new StringWriter();
        error.printStackTrace(new PrintWriter(sw));
        String trace = sw.toString();
        if (trace.length() > 1800) trace = trace.substring(0, 1800);
        SharedPreferences.Editor e = sp(c).edit()
                .putLong("last_time", System.currentTimeMillis())
                .putString("last_where", where)
                .putString("last_trace", trace)
                .putInt("count", sp(c).getInt("count", 0) + 1);
        if (sync) e.commit(); else e.apply();
    }

    private static String reasonName(int reason) {
        switch (reason) {
            case 1: return "KELUAR SENDIRI";
            case 2: return "DIBUNUH SINYAL (biasanya manajer baterai/OEM)";
            case 3: return "RAM HABIS (dibunuh sistem)";
            case 4: return "CRASH APLIKASI";
            case 5: return "CRASH NATIVE";
            case 6: return "ANR (macet)";
            case 7: return "GAGAL START";
            case 8: return "IZIN DIUBAH (proses dimulai ulang)";
            case 9: return "RESOURCE BERLEBIHAN";
            case 10: return "DIHENTIKAN PENGGUNA (force stop / swipe)";
            case 11: return "DIHENTIKAN PENGGUNA";
            case 12: return "DEPENDENSI MATI";
            case 13: return "LAINNYA";
            case 14: return "DIBEKUKAN SISTEM (freezer)";
            case 15: return "STATUS PAKET BERUBAH";
            case 16: return "APLIKASI DIUPDATE";
            default: return "KODE " + reason;
        }
    }

    /** Laporan singkat yang bisa dibaca atau disalin ke chat. */
    static String report(Context c) {
        StringBuilder out = new StringBuilder();
        SimpleDateFormat fmt = new SimpleDateFormat("dd/MM HH:mm:ss", Locale.US);
        out.append("KNOX ").append(BuildInfo.version(c)).append(" • Android ").append(Build.VERSION.SDK_INT).append(" • ")
                .append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append('\n');
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
                List<ApplicationExitInfo> list = am == null ? null : am.getHistoricalProcessExitReasons(c.getPackageName(), 0, 6);
                if (list == null || list.isEmpty()) {
                    out.append("Riwayat mati proses: belum ada.\n");
                } else {
                    out.append("Riwayat proses mati (terbaru di atas):\n");
                    for (ApplicationExitInfo info : list) {
                        out.append("• ").append(fmt.format(new Date(info.getTimestamp()))).append("  ")
                                .append(reasonName(info.getReason()));
                        String desc = info.getDescription();
                        if (desc != null && !desc.isEmpty()) out.append("  [").append(desc.length() > 60 ? desc.substring(0, 60) : desc).append(']');
                        out.append("  status=").append(info.getStatus()).append('\n');
                    }
                }
            } catch (Throwable error) {
                out.append("Riwayat mati proses tidak bisa dibaca.\n");
            }
        } else {
            out.append("Riwayat mati proses butuh Android 11+.\n");
        }
        out.append('\n').append(ServiceRecovery.statusReport(c)).append('\n');
        SharedPreferences p = sp(c);
        long when = p.getLong("last_time", 0L);
        if (when > 0L) {
            out.append("\nError terakhir tercatat (").append(p.getInt("count", 0)).append("x): ")
                    .append(fmt.format(new Date(when))).append("\n").append(p.getString("last_where", "")).append('\n');
            String trace = p.getString("last_trace", "");
            String[] lines = trace.split("\n");
            for (int i = 0; i < lines.length && i < 7; i++) out.append(lines[i]).append('\n');
        } else {
            out.append("\nTidak ada error tercatat.\n");
        }
        return out.toString().trim();
    }
}
