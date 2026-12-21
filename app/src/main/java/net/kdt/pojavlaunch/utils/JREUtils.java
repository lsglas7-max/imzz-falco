package net.kdt.pojavlaunch.utils;

import android.view.Surface;

import org.lwjgl.glfw.CallbackBridge;

/** Exact JNI symbol holder required by the pinned Amethyst EGL/ANativeWindow bridge. */
public final class JREUtils {
    static {
        // Match Amethyst's native initialization order: exit hooks first, then
        // PojavExec/GLFW JNI. Both libraries are required by the packaged backend.
        System.loadLibrary("exithook");
        CallbackBridge.ensureLoaded();
    }

    private JREUtils() { }

    /** Updates Android Bionic linker namespace search paths for the embedded ARM64 JRE. */
    public static native void setLdLibraryPath(String ldLibraryPath);
    public static native void setupBridgeWindow(Surface surface);
    public static native void releaseBridgeWindow();
}
