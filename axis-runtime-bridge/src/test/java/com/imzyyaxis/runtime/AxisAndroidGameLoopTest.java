package com.imzyyaxis.runtime;

import java.util.ArrayDeque;
import java.util.Queue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** Deterministic smoke test for the Android GLFW callback/game-loop provider. */
public final class AxisAndroidGameLoopTest {
    private AxisAndroidGameLoopTest() { }

    public static void main(String[] args) throws Exception {
        if (AxisAndroidGameLoop.frameIntervalNanos(120) != 8_333_333L) {
            throw new AssertionError("120 FPS frame interval is incorrect");
        }
        if (AxisAndroidGameLoop.frameIntervalNanos(30) != 33_333_333L) {
            throw new AssertionError("30 FPS frame interval is incorrect");
        }
        try {
            AxisAndroidGameLoop.frameIntervalNanos(20);
            throw new AssertionError("Unsupported FPS cap was accepted");
        } catch (IllegalArgumentException expected) {
            // Expected validation result.
        }
        final Queue<String[]> events = new ArrayDeque<String[]>();
        events.add(new String[]{"keyDown", "W", "0", "0", "1", "1", "1", "1"});
        final AtomicInteger keyDown = new AtomicInteger();
        final AtomicInteger frames = new AtomicInteger();
        final CountDownLatch finished = new CountDownLatch(1);
        AxisGlfwAndroidBackend backend = new AxisGlfwAndroidBackend(() -> events.poll(), new AxisGlfwAndroidBackend.Callbacks() {
            @Override public void onKey(int windowId, int key, int scanCode, int action, int modifiers) {
                if (windowId == 7 && key == 87 && action == AxisLwjglEventConsumer.GLFW_PRESS) keyDown.incrementAndGet();
            }
            @Override public void onMouseButton(int windowId, int button, int action, int modifiers) { }
            @Override public void onCursorPosition(int windowId, double x, double y) { }
            @Override public void onScroll(int windowId, double xOffset, double yOffset) { }
            @Override public void onCommand(String command, float value) { }
            @Override public void onWindowFocus(boolean focused) { }
            @Override public void onWindowSize(int width, int height) { }
        }, 7, 800, 450);
        AxisAndroidGameLoop loop = new AxisAndroidGameLoop(backend, new AxisAndroidGameLoop.FrameCallback() {
            @Override public boolean onFrame(long frameTimeNanos, float deltaSeconds) {
                if (frames.incrementAndGet() >= 3) { finished.countDown(); return false; }
                return true;
            }
            @Override public void onLoopError(Throwable error) { throw new AssertionError(error); }
        }, 120);
        if (loop.fpsLimit() != 120) throw new AssertionError("Configured FPS cap was not retained");
        loop.start("AXIS-test-loop");
        if (!finished.await(2, TimeUnit.SECONDS)) throw new AssertionError("Game loop did not complete three frames");
        loop.stop();
        if (frames.get() < 3) throw new AssertionError("Expected at least three frames");
        if (keyDown.get() != 1) throw new AssertionError("W input did not reach the Android GLFW callback");
        if (loop.isRunning()) throw new AssertionError("Game loop did not stop");
        System.out.println("AXIS Android game-loop, FPS pacing and GLFW callback tests passed");
    }
}
