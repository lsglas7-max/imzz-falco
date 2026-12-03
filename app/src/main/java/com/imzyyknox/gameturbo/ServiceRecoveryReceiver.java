package com.imzyyknox.gameturbo;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.util.Log;
import android.provider.Settings;

/** Restarts the user-enabled overlay after an OEM stops its service. */
public class ServiceRecoveryReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        if (intent == null || !ServiceRecovery.ACTION_RESTORE.equals(intent.getAction())) return;
        if (!ServiceRecovery.shouldRun(context) || !Settings.canDrawOverlays(context)) return;
        Intent service = new Intent(context, FloatingService.class).setAction("RECOVER_SERVICE");
        try {
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(service);
            else context.startService(service);
        } catch (RuntimeException e) {
            // A short, bounded retry handles transient OEM/background-start restrictions.
            Log.w("KnoxTurbo", "Service recovery was blocked by Android background-start policy", e);
            ServiceRecovery.scheduleRetryAfterFailure(context);
        }
    }
}
