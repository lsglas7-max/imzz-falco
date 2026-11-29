package com.imzyyaxis.launcher;

import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.view.Surface;

import org.json.JSONObject;

/** Thread-confined Android EGL14 window-context owner for the AXIS render thread. */
final class AxisEglContextHost implements AutoCloseable {
    private EGLDisplay display = EGL14.EGL_NO_DISPLAY;
    private EGLContext context = EGL14.EGL_NO_CONTEXT;
    private EGLSurface eglSurface = EGL14.EGL_NO_SURFACE;
    private Thread ownerThread;
    private int width;
    private int height;
    private int glesMajor;
    private boolean swapIntervalApplied;

    JSONObject open(Surface surface, int requestedMajor) {
        try {
            if (surface == null || !surface.isValid()) throw new IllegalArgumentException("Android game Surface is invalid.");
            if (requestedMajor < 2 || requestedMajor > 3) throw new IllegalArgumentException("Only GLES 2 and GLES 3 contexts are supported.");
            if (context != EGL14.EGL_NO_CONTEXT) throw new IllegalStateException("EGL context is already open.");

            display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
            if (display == EGL14.EGL_NO_DISPLAY) throw eglError("eglGetDisplay");
            int[] version = new int[2];
            if (!EGL14.eglInitialize(display, version, 0, version, 1)) throw eglError("eglInitialize");

            int actualMajor = requestedMajor;
            EGLConfig config = chooseConfig(actualMajor);
            if (config == null && actualMajor == 3) {
                actualMajor = 2;
                config = chooseConfig(actualMajor);
            }
            if (config == null) throw eglError("eglChooseConfig");

            int[] contextAttributes = {EGL14.EGL_CONTEXT_CLIENT_VERSION, actualMajor, EGL14.EGL_NONE};
            context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, contextAttributes, 0);
            if (context == EGL14.EGL_NO_CONTEXT && actualMajor == 3) {
                actualMajor = 2;
                config = chooseConfig(actualMajor);
                if (config == null) throw eglError("GLES2 eglChooseConfig fallback");
                contextAttributes = new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE};
                context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, contextAttributes, 0);
            }
            if (context == EGL14.EGL_NO_CONTEXT) throw eglError("eglCreateContext");

            int[] surfaceAttributes = {EGL14.EGL_NONE};
            eglSurface = EGL14.eglCreateWindowSurface(display, config, surface, surfaceAttributes, 0);
            if (eglSurface == EGL14.EGL_NO_SURFACE) throw eglError("eglCreateWindowSurface");
            if (!EGL14.eglMakeCurrent(display, eglSurface, eglSurface, context)) throw eglError("eglMakeCurrent");
            swapIntervalApplied = EGL14.eglSwapInterval(display, 1);

            int[] size = new int[1];
            EGL14.eglQuerySurface(display, eglSurface, EGL14.EGL_WIDTH, size, 0);
            width = size[0];
            EGL14.eglQuerySurface(display, eglSurface, EGL14.EGL_HEIGHT, size, 0);
            height = size[0];
            glesMajor = actualMajor;
            ownerThread = Thread.currentThread();

            return new JSONObject().put("ok", true).put("eglVersionMajor", version[0])
                    .put("eglVersionMinor", version[1]).put("glesMajor", glesMajor)
                    .put("width", width).put("height", height)
                    .put("vsyncRequested", true).put("swapIntervalApplied", swapIntervalApplied)
                    .put("displayHandle", display.getNativeHandle())
                    .put("surfaceHandle", eglSurface.getNativeHandle())
                    .put("contextHandle", context.getNativeHandle());
        } catch (Exception error) {
            closeQuietly();
            return error("egl_open_failed", error.getClass().getSimpleName() + ": " + error.getMessage());
        }
    }

    private EGLConfig chooseConfig(int major) {
        int renderable = major >= 3 ? 0x0040 : EGL14.EGL_OPENGL_ES2_BIT;
        int[] attributes = {EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_DEPTH_SIZE, 16, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
                EGL14.EGL_RENDERABLE_TYPE, renderable, EGL14.EGL_NONE};
        EGLConfig[] configs = new EGLConfig[1];
        int[] count = new int[1];
        if (!EGL14.eglChooseConfig(display, attributes, 0, configs, 0, configs.length, count, 0) || count[0] < 1) return null;
        return configs[0];
    }

    boolean makeCurrent() {
        checkThread();
        return display != EGL14.EGL_NO_DISPLAY && context != EGL14.EGL_NO_CONTEXT
                && eglSurface != EGL14.EGL_NO_SURFACE
                && EGL14.eglMakeCurrent(display, eglSurface, eglSurface, context);
    }

    boolean swapBuffers() {
        checkThread();
        return display != EGL14.EGL_NO_DISPLAY && eglSurface != EGL14.EGL_NO_SURFACE
                && EGL14.eglSwapBuffers(display, eglSurface);
    }

    boolean setSwapInterval(int interval) {
        checkThread();
        if (display == EGL14.EGL_NO_DISPLAY || context == EGL14.EGL_NO_CONTEXT) return false;
        int safeInterval = Math.max(0, Math.min(4, interval));
        swapIntervalApplied = EGL14.eglSwapInterval(display, safeInterval);
        return swapIntervalApplied;
    }

    boolean isSwapIntervalApplied() { return swapIntervalApplied; }

    long displayHandle() { return display == EGL14.EGL_NO_DISPLAY ? 0L : display.getNativeHandle(); }
    long surfaceHandle() { return eglSurface == EGL14.EGL_NO_SURFACE ? 0L : eglSurface.getNativeHandle(); }
    long contextHandle() { return context == EGL14.EGL_NO_CONTEXT ? 0L : context.getNativeHandle(); }
    int width() { return width; }
    int height() { return height; }
    int glesMajor() { return glesMajor; }

    @Override public void close() {
        checkThread();
        closeQuietly();
    }

    private void closeQuietly() {
        if (display != EGL14.EGL_NO_DISPLAY) {
            try {
                EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
                if (eglSurface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, eglSurface);
                if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context);
                EGL14.eglTerminate(display);
            } catch (Throwable ignored) { }
        }
        display = EGL14.EGL_NO_DISPLAY;
        context = EGL14.EGL_NO_CONTEXT;
        eglSurface = EGL14.EGL_NO_SURFACE;
        width = 0;
        height = 0;
        glesMajor = 0;
        swapIntervalApplied = false;
        ownerThread = null;
    }

    private void checkThread() {
        if (ownerThread != null && ownerThread != Thread.currentThread()) {
            throw new IllegalStateException("EGL handles must only be used by their owning render thread.");
        }
    }

    private static IllegalStateException eglError(String operation) {
        return new IllegalStateException(operation + " failed with EGL error 0x" + Integer.toHexString(EGL14.eglGetError()));
    }

    private static JSONObject error(String code, String message) {
        try { return new JSONObject().put("ok", false).put("error", code).put("message", message); }
        catch (Exception ignored) { return new JSONObject(); }
    }
}
