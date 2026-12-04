package com.imzyyknox.gameturbo;

import android.app.Application;
import rikka.shizuku.Shizuku;

/** Installs crash logging and silently reapplies the ANGLE game profile when Shizuku reconnects. */
public class App extends Application {
    private final Shizuku.OnBinderReceivedListener angleBinderListener =
            () -> AngleEngine.scheduleAutoApply(App.this);
    private final Shizuku.OnRequestPermissionResultListener anglePermissionListener =
            (requestCode, grantResult) -> {
                if (requestCode == ShizukuEngine.REQUEST_CODE && grantResult == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    AngleEngine.scheduleAutoApply(App.this);
                }
            };

    @Override public void onCreate() {
        super.onCreate();
        CrashGuard.install(this);
        CrashGuard.installMainLoopGuard(this);
        Shizuku.addBinderReceivedListener(angleBinderListener);
        Shizuku.addRequestPermissionResultListener(anglePermissionListener);
        // Silent, best-effort ANGLE setup. It runs only when Shizuku permission is already granted.
        AngleEngine.scheduleAutoApply(this);
    }
}
