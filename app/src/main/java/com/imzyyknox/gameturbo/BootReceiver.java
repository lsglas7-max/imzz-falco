package com.imzyyknox.gameturbo;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.provider.Settings;

/** Restores only the user-enabled overlay service. It does not start microphone/voice capture. */
public class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        if (intent == null) return;
        String action = intent.getAction();
        if (!Intent.ACTION_BOOT_COMPLETED.equals(action) && !Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)) return;
        if (!context.getSharedPreferences("turbo", Context.MODE_PRIVATE).getBoolean("auto_start", true)) return;
        if (!context.getSharedPreferences("turbo", Context.MODE_PRIVATE).getBoolean("service_enabled", false)) return;
        if (!Settings.canDrawOverlays(context)) return;
        Intent service = new Intent(context, FloatingService.class).setAction("RESTORE_AFTER_BOOT");
        try {
            ServiceRecovery.schedule(context, 25000L);
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(service);
            else context.startService(service);
            ServiceRecovery.scheduleWatchdog(context);
        } catch (RuntimeException e) {
            // A bounded alarm retry may recover from a temporary OEM boot/background restriction.
            ServiceRecovery.scheduleRetryAfterFailure(context);
        }
    }
}
