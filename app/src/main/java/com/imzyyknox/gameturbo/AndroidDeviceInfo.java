package com.imzyyknox.gameturbo;

import android.os.Build;

/** Runtime OS identification. Never assumes a fixed Android release. */
final class AndroidDeviceInfo {
    private AndroidDeviceInfo() { }

    static String label() {
        String release = Build.VERSION.RELEASE;
        if (release == null || release.trim().isEmpty()) release = "API " + Build.VERSION.SDK_INT;
        return "Android " + release + " (API " + Build.VERSION.SDK_INT + ")";
    }
}
