package com.imzyyknox.gameturbo;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;
import android.provider.Settings;

/** Best-effort restart watchdog. It respects an explicit STOP and Android background limits. */
final class ServiceRecovery {
    static final String ACTION_RESTORE = "com.imzyyknox.gameturbo.RESTORE_FLOATING_SERVICE";
    private static final int RETRY_REQUEST = 8612;
    private static final int WATCHDOG_REQUEST = 8613;
    private static final long WATCHDOG_INTERVAL_MS = 60L * 1000L;
    private static final long HEARTBEAT_STALE_MS = 35L * 1000L;
    private static final String HEARTBEAT_KEY = "service_heartbeat_wall_ms";

    private ServiceRecovery() { }

    static boolean shouldRun(Context context) {
        return context.getSharedPreferences("turbo", Context.MODE_PRIVATE).getBoolean("service_enabled", false)
                && Settings.canDrawOverlays(context);
    }

    static void touchHeartbeat(Context context) {
        context.getSharedPreferences("turbo", Context.MODE_PRIVATE).edit()
                .putLong(HEARTBEAT_KEY, System.currentTimeMillis()).apply();
    }

    static boolean heartbeatFresh(Context context) {
        long last = context.getSharedPreferences("turbo", Context.MODE_PRIVATE).getLong(HEARTBEAT_KEY, 0L);
        long now = System.currentTimeMillis();
        return last > 0L && now >= last && now - last <= HEARTBEAT_STALE_MS;
    }

    static void clearHeartbeat(Context context) {
        context.getSharedPreferences("turbo", Context.MODE_PRIVATE).edit().remove(HEARTBEAT_KEY).apply();
    }

    static void schedule(Context context, long delayMs) {
        scheduleAlarm(context, RETRY_REQUEST, delayMs);
    }

    /** A rolling alarm can recover a process death even when onDestroy was not delivered. */
    static void scheduleWatchdog(Context context) {
        scheduleAlarm(context, WATCHDOG_REQUEST, WATCHDOG_INTERVAL_MS);
    }

    private static void scheduleAlarm(Context context, int requestCode, long delayMs) {
        if (!shouldRun(context)) return;
        AlarmManager alarm = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (alarm == null) return;
        Intent intent = new Intent(context, ServiceRecoveryReceiver.class).setAction(ACTION_RESTORE);
        PendingIntent pending = PendingIntent.getBroadcast(context, requestCode, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        long delay = Math.max(3000L, delayMs);
        try {
            alarm.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP,
                    SystemClock.elapsedRealtime() + delay, pending);
        } catch (RuntimeException ignored) {
            try {
                alarm.set(AlarmManager.ELAPSED_REALTIME_WAKEUP,
                        SystemClock.elapsedRealtime() + Math.max(10000L, delay), pending);
            } catch (RuntimeException ignoredAgain) { }
        }
    }

    static void resetFailures(Context context) {
        context.getSharedPreferences("turbo", Context.MODE_PRIVATE).edit().putInt("recovery_fail_count", 0).apply();
    }

    static void scheduleRetryAfterFailure(Context context) {
        if (!shouldRun(context)) return;
        android.content.SharedPreferences prefs = context.getSharedPreferences("turbo", Context.MODE_PRIVATE);
        int attempts = prefs.getInt("recovery_fail_count", 0) + 1;
        prefs.edit().putInt("recovery_fail_count", attempts).apply();
        if (attempts <= 5) schedule(context, 12000L * attempts);
        // The rolling watchdog remains scheduled separately for a later recovery opportunity.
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
}
