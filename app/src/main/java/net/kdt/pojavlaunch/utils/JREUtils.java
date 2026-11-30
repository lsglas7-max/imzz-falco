package net.kdt.pojavlaunch.utils;

import android.view.Surface;

import org.lwjgl.glfw.CallbackBridge;

/** Exact JNI symbol holder required by the pinned Amethyst EGL/ANativeWindow bridge. */
public final class JREUtils {
    static {
        CallbackBridge.ensureLoaded();
    }

    private JREUtils() { }

    public static native void setupBridgeWindow(Surface surface);
    public static native void releaseBridgeWindow();
}
