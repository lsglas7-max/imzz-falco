package com.imzyyknox.gameturbo;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;

/**
 * Three independent safety nets keep the floating window coming back:
 * 1) a short rolling exact alarm (acts as a dead-man switch: while the service is healthy it keeps
 *    pushing the alarm forward, so it only fires after the process has died),
 * 2) a retry alarm with capped back-off that never gives up while the user wants the panel on,
 * 3) a persisted JobScheduler job that survives reboot and process death.
 * All of it is best-effort: Android and OEM task killers can still stop a Force-Stopped app,
 * and no app can bypass that.
 */
final class ServiceRecovery {
    static final String ACTION_RESTORE = "com.imzyyknox.gameturbo.RESTORE_FLOATING_SERVICE";
    private static final String TAG = "KnoxTurbo";
    private static final int RETRY_REQUEST = 8612;
    private static final int WATCHDOG_REQUEST = 8613;
    static final int JOB_ID = 8614;
    private static final long WATCHDOG_EXACT_MS = 60L * 1000L;
    private static final long WATCHDOG_INEXACT_MS = 90L * 1000L;
    private static final long MAX_RETRY_DELAY_MS = 2L * 60L * 1000L;

    private ServiceRecovery() { }

    static boolean shouldRun(Context context) {
        return context.getSharedPreferences("turbo", Context.MODE_PRIVATE).getBoolean("service_enabled", false)
                && Settings.canDrawOverlays(context);
    }

    static void schedule(Context context, long delayMs) {
        scheduleAlarm(context, RETRY_REQUEST, delayMs);
    }

    /** Re-arms the rolling watchdog. Call it often while healthy; the alarm only matters after a death. */
    static void scheduleWatchdog(Context context) {
        scheduleAlarm(context, WATCHDOG_REQUEST, canUseExact(context) ? WATCHDOG_EXACT_MS : WATCHDOG_INEXACT_MS);
    }

    static boolean canUseExact(Context context) {
        AlarmManager alarm = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (alarm == null) return false;
        try { return Build.VERSION.SDK_INT < 31 || alarm.canScheduleExactAlarms(); }
        catch (Throwable ignored) { return false; }
    }

    private static void scheduleAlarm(Context context, int requestCode, long delayMs) {
        if (!shouldRun(context)) return;
        AlarmManager alarm = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (alarm == null) return;
        Intent intent = new Intent(context, ServiceRecoveryReceiver.class).setAction(ACTION_RESTORE);
        PendingIntent pending = PendingIntent.getBroadcast(context, requestCode, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        long at = SystemClock.elapsedRealtime() + Math.max(3000L, delayMs);
        try {
            if (canUseExact(context)) {
                alarm.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pending);
                return;
            }
        } catch (RuntimeException ignored) { /* fall through to the inexact alarm */ }
        try {
            alarm.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pending);
        } catch (RuntimeException ignored) {
            try { alarm.set(AlarmManager.ELAPSED_REALTIME_WAKEUP, at + 7000L, pending); }
            catch (RuntimeException ignoredAgain) { }
        }
    }

    /** Persisted periodic job: the third, independent way back after process death or reboot. */
    static void scheduleJob(Context context) {
        if (!shouldRun(context)) return;
        try {
            JobScheduler js = (JobScheduler) context.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (js == null || js.getPendingJob(JOB_ID) != null) return;
            JobInfo job = new JobInfo.Builder(JOB_ID, new ComponentName(context, ServiceRecoveryJob.class))
                    .setPeriodic(15L * 60L * 1000L)
                    .setPersisted(true)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_NONE)
                    .build();
            js.schedule(job);
        } catch (Throwable error) {
            Log.w(TAG, "Recovery job could not be scheduled", error);
        }
    }

    static boolean jobPending(Context context) {
        try {
            JobScheduler js = (JobScheduler) context.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            return js != null && js.getPendingJob(JOB_ID) != null;
        } catch (Throwable ignored) { return false; }
    }

    /**
     * Single entry point used by the alarm receiver and the job. It always leaves a next alarm
     * pending first, so a blocked start can never end the chain.
     */
    static void ensureRunning(Context context) {
        if (!shouldRun(context)) return;
        scheduleWatchdog(context);
        scheduleJob(context);
        if (FloatingService.running) return;
        Intent service = new Intent(context, FloatingService.class).setAction("RECOVER_SERVICE");
        try {
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(service);
            else context.startService(service);
        } catch (RuntimeException e) {
            Log.w(TAG, "Service recovery was blocked by Android background-start policy", e);
            scheduleRetryAfterFailure(context);
        }
    }

    static void resetFailures(Context context) {
        context.getSharedPreferences("turbo", Context.MODE_PRIVATE).edit().putInt("recovery_fail_count", 0).apply();
    }

    /** Back-off 12s, 24s, 36s ... capped at 2 minutes. It keeps trying for as long as the user wants the panel on. */
    static void scheduleRetryAfterFailure(Context context) {
        if (!shouldRun(context)) return;
        android.content.SharedPreferences prefs = context.getSharedPreferences("turbo", Context.MODE_PRIVATE);
        int attempts = Math.min(1000, prefs.getInt("recovery_fail_count", 0) + 1);
        prefs.edit().putInt("recovery_fail_count", attempts).apply();
        schedule(context, Math.min(MAX_RETRY_DELAY_MS, 12000L * attempts));
    }

    static void cancel(Context context) {
        cancelRequest(context, RETRY_REQUEST);
    }

    static void cancelWatchdog(Context context) {
        cancelRequest(context, WATCHDOG_REQUEST);
    }

    static void cancelAll(Context context) {
        cancel(context);
        cancelWatchdog(context);
        try {
            JobScheduler js = (JobScheduler) context.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (js != null) js.cancel(JOB_ID);
        } catch (Throwable ignored) { }
    }

    private static void cancelRequest(Context context, int requestCode) {
        AlarmManager alarm = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        Intent intent = new Intent(context, ServiceRecoveryReceiver.class).setAction(ACTION_RESTORE);
        PendingIntent pending = PendingIntent.getBroadcast(context, requestCode, intent,
                PendingIntent.FLAG_NO_CREATE | PendingIntent.FLAG_IMMUTABLE);
        if (pending != null) {
            if (alarm != null) alarm.cancel(pending);
            pending.cancel();
        }
    }

    /** One line per safety net, shown in the "kenapa floating mati" report. */
    static String statusReport(Context context) {
        StringBuilder out = new StringBuilder("PERISAI FLOATING\n");
        out.append("• Alarm presisi: ").append(canUseExact(context) ? "ya (60 dtk)" : "tidak (pakai alarm biasa 90 dtk)").append('\n');
        out.append("• Job pemulihan: ").append(jobPending(context) ? "aktif" : "belum aktif").append('\n');
        boolean ignoring = false;
        try {
            PowerManager pm = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
            ignoring = pm != null && pm.isIgnoringBatteryOptimizations(context.getPackageName());
        } catch (Throwable ignored) { }
        out.append("• Bebas optimasi baterai: ").append(ignoring ? "ya" : "TIDAK (aktifkan lewat ANTI KILL)").append('\n');
        int fails = context.getSharedPreferences("turbo", Context.MODE_PRIVATE).getInt("recovery_fail_count", 0);
        out.append("• Gagal pulih berturut-turut: ").append(fails);
        return out.toString();
    }
}
