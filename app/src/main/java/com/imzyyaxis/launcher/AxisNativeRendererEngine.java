package com.imzyyaxis.launcher;

import org.json.JSONObject;

/** Loads an AXIS renderer adapter against an already-current Android EGL14 context. */
final class AxisNativeRendererEngine implements AutoCloseable {
    private boolean opened;

    static { System.loadLibrary("axisengine"); }

    synchronized JSONObject open(String absoluteLibraryPath, String rendererId,
            AxisEglContextHost egl, int width, int height) {
        if (opened) return error("renderer_already_open", "Close the current renderer before opening another adapter.");
        if (absoluteLibraryPath == null || rendererId == null || egl == null
                || width < 1 || height < 1 || egl.displayHandle() == 0L
                || egl.surfaceHandle() == 0L || egl.contextHandle() == 0L) {
            return error("renderer_arguments_invalid", "A valid module, renderer ID, EGL context and dimensions are required.");
        }
        if (!egl.makeCurrent()) return error("egl_not_current", "AXIS could not make the EGL context current on the renderer thread.");
        try {
            JSONObject result = new JSONObject(nativeOpen(absoluteLibraryPath, rendererId,
                    egl.displayHandle(), egl.surfaceHandle(), egl.contextHandle(), width, height));
            opened = result.optBoolean("ok", false);
            return result;
        } catch (Exception exception) {
            return error("renderer_open_failed", exception.getClass().getSimpleName() + ": " + exception.getMessage());
        }
    }

    synchronized boolean resize(int width, int height) {
        return opened && width > 0 && height > 0 && nativeResize(width, height);
    }

    synchronized boolean renderFrame(long frameTimeNanos) {
        return opened && nativeRenderFrame(frameTimeNanos);
    }

    synchronized boolean isOpen() { return opened; }

    @Override public synchronized void close() {
        if (!opened) return;
        nativeClose();
        opened = false;
    }

    private static JSONObject error(String code, String message) {
        JSONObject result = new JSONObject();
        try { result.put("ok", false).put("error", code).put("message", message); }
        catch (Exception ignored) { }
        return result;
    }

    private static native String nativeOpen(String path, String rendererId, long eglDisplay,
            long eglSurface, long eglContext, int width, int height);
    private static native boolean nativeResize(int width, int height);
    private static native boolean nativeRenderFrame(long frameTimeNanos);
    private static native void nativeClose();
}
