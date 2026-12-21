package com.imzyyaxis.runtime;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.LockSupport;

/**
 * Single-owner, configurable 30–240 FPS loop for an AXIS Android GLFW provider.
 * It drains input callbacks before each frame and confines all callbacks to
 * this thread. Minecraft's own game loop must still be connected by a renderer
 * adapter before this loop can be considered a Minecraft rendering loop.
 */
public final class AxisAndroidGameLoop implements AutoCloseable {
    public interface FrameCallback {
        /** Return false to stop the loop. */
        boolean onFrame(long frameTimeNanos, float deltaSeconds) throws Exception;
        void onLoopError(Throwable error);
    }

    private final AxisGlfwAndroidBackend backend;
    private final int fpsLimit;
    private final long frameIntervalNanos;
    private final FrameCallback frameCallback;
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final Object pauseLock = new Object();
    private volatile boolean paused;
    private volatile int pendingWidth;
    private volatile int pendingHeight;
    private volatile Boolean pendingFocus;
    private Thread thread;

    public AxisAndroidGameLoop(AxisGlfwAndroidBackend backend, FrameCallback frameCallback) {
        this(backend, frameCallback, 60);
    }

    public AxisAndroidGameLoop(AxisGlfwAndroidBackend backend, FrameCallback frameCallback, int fpsLimit) {
        if (backend == null || frameCallback == null) throw new IllegalArgumentException("Backend and frame callback are required");
        this.backend = backend;
        this.frameCallback = frameCallback;
        this.frameIntervalNanos = frameIntervalNanos(fpsLimit);
        this.fpsLimit = fpsLimit;
    }

    /** Returns a target frame duration for a supported AXIS frame-rate cap. */
    public static long frameIntervalNanos(int fpsLimit) {
        if (fpsLimit < 30 || fpsLimit > 240) throw new IllegalArgumentException("FPS cap must be between 30 and 240.");
        return 1_000_000_000L / fpsLimit;
    }

    public int fpsLimit() { return fpsLimit; }

    public synchronized void start(String threadName) {
        if (!running.compareAndSet(false, true)) throw new IllegalStateException("Game loop is already running");
        thread = new Thread(this::runLoop, threadName == null || threadName.trim().isEmpty() ? "AXIS-GameLoop" : threadName);
        thread.setDaemon(true);
        thread.start();
    }

    public void pause() {
        paused = true;
        synchronized (pauseLock) { pauseLock.notifyAll(); }
    }

    public void resume() {
        paused = false;
        synchronized (pauseLock) { pauseLock.notifyAll(); }
    }

    public void surfaceChanged(int width, int height) {
        if (width > 0 && height > 0) {
            pendingWidth = width;
            pendingHeight = height;
        }
    }

    public void focusChanged(boolean focused) {
        pendingFocus = Boolean.valueOf(focused);
    }

    private void runLoop() {
        long previous = System.nanoTime();
        try {
            while (running.get()) {
                if (paused) {
                    synchronized (pauseLock) {
                        if (paused && running.get()) {
                            try { pauseLock.wait(250L); }
                            catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); break; }
                        }
                    }
                    previous = System.nanoTime();
                    continue;
                }
                int width = pendingWidth;
                int height = pendingHeight;
                if (width > 0 && height > 0) {
                    pendingWidth = 0;
                    pendingHeight = 0;
                    backend.surfaceChanged(width, height);
                }
                Boolean focus = pendingFocus;
                if (focus != null) {
                    pendingFocus = null;
                    backend.focusChanged(focus.booleanValue());
                }
                long frameTime = System.nanoTime();
                float delta = (float) Math.min(0.25d, Math.max(0.0d, (frameTime - previous) / 1_000_000_000.0d));
                previous = frameTime;
                backend.pollEvents(128);
                if (!frameCallback.onFrame(frameTime, delta)) break;
                long spent = System.nanoTime() - frameTime;
                long sleep = frameIntervalNanos - spent;
                if (sleep > 0L) LockSupport.parkNanos(sleep);
            }
        } catch (Throwable error) {
            frameCallback.onLoopError(error);
        } finally {
            running.set(false);
            try { backend.close(); }
            catch (Throwable closeError) { frameCallback.onLoopError(closeError); }
        }
    }

    public synchronized boolean isRunning() { return running.get(); }

    public synchronized void stop() {
        running.set(false);
        synchronized (pauseLock) { pauseLock.notifyAll(); }
        Thread current = thread;
        if (current == null) {
            // A loop that was constructed but never started still owns a backend
            // object; close it here so callers do not leak the callback bridge.
            backend.close();
            return;
        }
        if (current != Thread.currentThread()) {
            current.interrupt();
            try { current.join(2000L); }
            catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
        }
        if (!current.isAlive()) thread = null;
    }

    @Override public void close() { stop(); }
}
