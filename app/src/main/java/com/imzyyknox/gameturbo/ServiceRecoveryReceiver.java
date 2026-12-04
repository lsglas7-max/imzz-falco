package com.imzyyknox.gameturbo;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Restarts the user-enabled overlay service when Android/OEM cleanup permits it. */
public class ServiceRecoveryReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        if (intent == null || !ServiceRecovery.ACTION_RESTORE.equals(intent.getAction())) return;
        // ensureRunning() re-arms the next alarm before it tries to start anything,
        // so a blocked start can no longer break the recovery chain.
        ServiceRecovery.ensureRunning(context);
    }
}
