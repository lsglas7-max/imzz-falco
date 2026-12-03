package com.imzyyknox.gameturbo;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;
import android.provider.Settings;

/** Best-effort service recovery for OEM task/process cleanup; it never overrides a user STOP. */
final class ServiceRecovery {
    static final String ACTION_RESTORE = "com.imzyyknox.gameturbo.RESTORE_FLOATING_SERVICE";
    private ServiceRecovery() { }

    static boolean shouldRun(Context context) {
        return context.getSharedPreferences("turbo", Context.MODE_PRIVATE).getBoolean("service_enabled", false)
                && Settings.canDrawOverlays(context);
    }

    static void schedule(Context context, long delayMs) {
        if (!shouldRun(context)) return;
        AlarmManager alarm = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (alarm == null) return;
        Intent intent = new Intent(context, ServiceRecoveryReceiver.class).setAction(ACTION_RESTORE);
        PendingIntent pending = PendingIntent.getBroadcast(context, 8612, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        try {
            alarm.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP,
                    SystemClock.elapsedRealtime() + Math.max(3000L, delayMs), pending);
        } catch (RuntimeException ignored) {
            try { alarm.set(AlarmManager.ELAPSED_REALTIME_WAKEUP,
                    SystemClock.elapsedRealtime() + Math.max(10000L, delayMs), pending); }
            catch (RuntimeException ignoredAgain) { }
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
        if (attempts <= 3) schedule(context, 12000L * attempts);
    }

    static void cancel(Context context) {
        AlarmManager alarm = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        Intent intent = new Intent(context, ServiceRecoveryReceiver.class).setAction(ACTION_RESTORE);
        PendingIntent pending = PendingIntent.getBroadcast(context, 8612, intent,
                PendingIntent.FLAG_NO_CREATE | PendingIntent.FLAG_IMMUTABLE);
        if (pending != null) {
            if (alarm != null) alarm.cancel(pending);
            pending.cancel();
        }
    }
}
