package com.imzyyknox.gameturbo;

import android.content.Context;
import android.content.pm.PackageManager;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.opengl.GLES20;
import android.provider.Settings;

/** GPU identity and the few display settings that Android permits this app to change. */
final class GpuEngine {
    private static String[] cached;
    private GpuEngine() { }

    /** Returns {renderer, vendor, GLES version}. Call from a worker thread. */
    static synchronized String[] info() {
        if (cached != null) return cached;
        String[] out = {knownGpuModel(), "ARM", "OpenGL ES"};
        EGLDisplay display = EGL14.EGL_NO_DISPLAY;
        EGLContext context = EGL14.EGL_NO_CONTEXT;
        EGLSurface surface = EGL14.EGL_NO_SURFACE;
        boolean initialized = false;
        try {
            display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
            if (display == null || display == EGL14.EGL_NO_DISPLAY) throw new IllegalStateException("EGL display unavailable");
            int[] version = new int[2];
            initialized = EGL14.eglInitialize(display, version, 0, version, 1);
            if (!initialized) throw new IllegalStateException("EGL initialize failed");
            int[] attributes = {EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                    EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT, EGL14.EGL_NONE};
            EGLConfig[] configs = new EGLConfig[1];
            int[] count = new int[1];
            if (!EGL14.eglChooseConfig(display, attributes, 0, configs, 0, 1, count, 0)
                    || count[0] < 1 || configs[0] == null) throw new IllegalStateException("No EGL config");
            context = EGL14.eglCreateContext(display, configs[0], EGL14.EGL_NO_CONTEXT,
                    new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE}, 0);
            if (context == null || context == EGL14.EGL_NO_CONTEXT) throw new IllegalStateException("EGL context failed");
            surface = EGL14.eglCreatePbufferSurface(display, configs[0],
                    new int[]{EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE}, 0);
            if (surface == null || surface == EGL14.EGL_NO_SURFACE) throw new IllegalStateException("EGL pbuffer failed");
            if (!EGL14.eglMakeCurrent(display, surface, surface, context)) throw new IllegalStateException("EGL makeCurrent failed");
            String renderer = GLES20.glGetString(GLES20.GL_RENDERER);
            String vendor = GLES20.glGetString(GLES20.GL_VENDOR);
            String versionString = GLES20.glGetString(GLES20.GL_VERSION);
            if (renderer != null && !renderer.trim().isEmpty() && !"null".equalsIgnoreCase(renderer.trim())) out[0] = renderer.trim();
            if (vendor != null && !vendor.trim().isEmpty() && !"null".equalsIgnoreCase(vendor.trim())) out[1] = vendor.trim();
            if (versionString != null && !versionString.trim().isEmpty() && !"null".equalsIgnoreCase(versionString.trim())) out[2] = versionString.trim();
        } catch (Throwable ignored) {
            // Fall back to the detected hardware model; never display a fake utilization value.
        } finally {
            try {
                if (display != null && display != EGL14.EGL_NO_DISPLAY) {
                    EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
                    if (surface != null && surface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, surface);
                    if (context != null && context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context);
                    if (initialized) EGL14.eglTerminate(display);
                }
            } catch (Throwable ignored) { }
        }
        if (out[0] == null || out[0].isEmpty()) out[0] = knownGpuModel();
        cached = out;
        return out;
    }

    private static String knownGpuModel() {
        String identity = (android.os.Build.MODEL + " " + android.os.Build.PRODUCT + " "
                + android.os.Build.HARDWARE).toLowerCase(java.util.Locale.ROOT);
        if (identity.contains("sm-a075f") || identity.contains("sm-a075m")
                || identity.contains("a07xx") || identity.contains("mt6789")) return "Mali-G57 MC2";
        return "GPU model tersedia";
    }

    static boolean canSecure(Context c) {
        return c.checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS") == PackageManager.PERMISSION_GRANTED;
    }

    /** System animation scale (window, transition, animator). Requires WRITE_SECURE_SETTINGS. */
    static boolean setAnim(Context c, float scale) {
        try {
            android.content.ContentResolver cr = c.getContentResolver();
            Settings.Global.putFloat(cr, Settings.Global.WINDOW_ANIMATION_SCALE, scale);
            Settings.Global.putFloat(cr, Settings.Global.TRANSITION_ANIMATION_SCALE, scale);
            Settings.Global.putFloat(cr, Settings.Global.ANIMATOR_DURATION_SCALE, scale);
            return true;
        } catch (Throwable e) { return false; }
    }
}
