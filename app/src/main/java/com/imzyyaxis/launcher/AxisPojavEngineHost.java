package com.imzyyaxis.launcher;

import android.app.Activity;
import android.view.Surface;

/**
 * Engine-only Android surface adapter following the Pojav/Amethyst MinecraftGLSurface lifecycle.
 * It owns only the native Surface, Bionic linker path and GLFW JNI bridge. AXIS keeps its own
 * launcher screens and in-game touch overlay outside this class.
 */
final class AxisPojavEngineHost {
    interface Platform {
        boolean setNativeSurface(Surface surface);
        void clearNativeSurface();
        void setLinkerSearchPath(String path);
        void bindActivity(Activity activity);
        void ensureBridgeLoaded();
        void setupBridgeWindow(Surface surface);
        void releaseBridgeWindow();
        void sendWindowSize(int width, int height);
        void sendCursorPosition(float x, float y);
        void releaseModifiers();
        void unbindActivity(Activity activity);
    }

    private final Platform platform;
    private Activity activity;
    private Surface surface;
    private String linkerSearchPath;
    private int width = 1;
    private int height = 1;
    private boolean activityBound;
    private boolean bridgeReady;
    private boolean surfaceBound;
    private boolean bridgeWindowSetupAttempted;

    AxisPojavEngineHost(Platform platform) {
        if (platform == null) throw new IllegalArgumentException("Pojav platform adapter is required.");
        this.platform = platform;
    }

    synchronized boolean initialize(Activity activity, Surface surface, String linkerSearchPath,
                                    int width, int height) throws Exception {
        if (bridgeReady) return rebindSurface(surface, width, height);
        if (activity == null) throw new IllegalArgumentException("Android Activity is required.");
        if (linkerSearchPath == null || linkerSearchPath.trim().isEmpty()) {
            throw new IllegalArgumentException("Bionic linker search path is empty.");
        }
        validateSurface(surface);
        this.activity = activity;
        this.linkerSearchPath = linkerSearchPath;
        updateDimensions(width, height);
        try {
            this.surface = surface;
            if (!platform.setNativeSurface(surface)) {
                throw new IllegalStateException("ANativeWindow could not retain the Android Surface.");
            }
            // Match Pojav initialization order: make Bionic dependencies visible before
            // the embedded runtime loads the GLFW/Pojav JNI bridge and binds its window.
            platform.setLinkerSearchPath(linkerSearchPath);
            // Mark ownership before the adapter call: a partially completed bind that
            // throws must still be paired with unbind during rollback.
            activityBound = true;
            platform.bindActivity(activity);
            platform.ensureBridgeLoaded();
            bridgeWindowSetupAttempted = true;
            platform.setupBridgeWindow(surface);
            surfaceBound = true;
            bridgeReady = true;
            publishWindowState();
            return true;
        } catch (Throwable error) {
            rollbackFailedInitialization();
            if (error instanceof Exception) throw (Exception) error;
            throw new IllegalStateException("Pojav engine surface initialization failed.", error);
        }
    }

    synchronized boolean rebindSurface(Surface newSurface, int width, int height) throws Exception {
        if (!bridgeReady || activity == null) return false;
        validateSurface(newSurface);
        updateDimensions(width, height);
        if (surfaceBound) {
            platform.releaseBridgeWindow();
            surfaceBound = false;
        }
        if (!platform.setNativeSurface(newSurface)) {
            platform.clearNativeSurface();
            surface = null;
            throw new IllegalStateException("ANativeWindow could not retain the replacement Surface.");
        }
        surface = newSurface;
        try {
            bridgeWindowSetupAttempted = true;
            platform.setupBridgeWindow(newSurface);
            surfaceBound = true;
            publishWindowState();
            return true;
        } catch (Throwable error) {
            try { platform.releaseBridgeWindow(); } catch (Throwable ignored) { }
            bridgeWindowSetupAttempted = false;
            surfaceBound = false;
            try { platform.clearNativeSurface(); } catch (Throwable ignored) { }
            surface = null;
            if (error instanceof Exception) throw (Exception) error;
            throw new IllegalStateException("Pojav engine Surface rebind failed.", error);
        }
    }

    synchronized void onSurfaceSizeChanged(int width, int height) {
        updateDimensions(width, height);
        if (bridgeReady && surfaceBound) platform.sendWindowSize(this.width, this.height);
    }

    synchronized void onSurfaceDestroyed() {
        releaseSurfaceInternal();
    }

    synchronized void releaseSurface() {
        releaseSurfaceInternal();
    }

    synchronized boolean isBridgeReady() { return bridgeReady; }
    synchronized boolean isSurfaceBound() { return surfaceBound; }

    synchronized void close() {
        releaseSurfaceInternal();
        if (bridgeReady) {
            try { platform.releaseModifiers(); } catch (Throwable ignored) { }
        }
        if (activityBound) {
            try { platform.unbindActivity(activity); } catch (Throwable ignored) { }
        }
        activityBound = false;
        bridgeReady = false;
        activity = null;
        linkerSearchPath = null;
    }

    private void publishWindowState() {
        platform.sendWindowSize(width, height);
        platform.sendCursorPosition(width * 0.5f, height * 0.5f);
    }

    private void updateDimensions(int width, int height) {
        this.width = Math.max(1, width);
        this.height = Math.max(1, height);
    }

    private static void validateSurface(Surface surface) {
        if (surface == null || !surface.isValid()) {
            throw new IllegalStateException("Android Surface is null or invalid.");
        }
    }

    private void releaseSurfaceInternal() {
        if (surfaceBound || bridgeWindowSetupAttempted) {
            try { platform.releaseBridgeWindow(); } catch (Throwable ignored) { }
        }
        bridgeWindowSetupAttempted = false;
        surfaceBound = false;
        if (surface != null) {
            try { platform.clearNativeSurface(); } catch (Throwable ignored) { }
        }
        surface = null;
    }

    private void rollbackFailedInitialization() {
        releaseSurfaceInternal();
        if (activityBound) {
            try { platform.unbindActivity(activity); } catch (Throwable ignored) { }
        }
        activityBound = false;
        bridgeReady = false;
        activity = null;
        linkerSearchPath = null;
    }
}
