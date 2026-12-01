package net.kdt.pojavlaunch.utils;

import androidx.annotation.Keep;

/** Minimal AXIS-owned JNI facade matching Amethyst/Pojav's exact native ABI. */
@Keep
public final class JREUtils {
    static {
        // Also loaded by CallbackBridge; System.loadLibrary is idempotent per class loader.
        System.loadLibrary("pojavexec");
    }

    private JREUtils() { }

    /** Keep Object: upstream JNI descriptor is (Ljava/lang/Object;)V. */
    @Keep
    public static native void setupBridgeWindow(Object surface);

    @Keep
    public static native void releaseBridgeWindow();
}
