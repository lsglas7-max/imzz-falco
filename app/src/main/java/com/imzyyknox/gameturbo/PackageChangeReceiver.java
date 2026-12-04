package com.imzyyknox.gameturbo;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Silently refreshes ANGLE's detected-game package list after installs or removals. */
public final class PackageChangeReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        if (intent == null) return;
        String action = intent.getAction();
        if (!Intent.ACTION_PACKAGE_ADDED.equals(action)
                && !Intent.ACTION_PACKAGE_REMOVED.equals(action)
                && !Intent.ACTION_PACKAGE_REPLACED.equals(action)) return;
        AngleEngine.scheduleAutoApply(context);
    }
}
