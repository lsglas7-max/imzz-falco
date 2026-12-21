package com.imzyyaxis.runtime;

/**
 * AXIS-owned Android input/window callback bridge. The Android surface provider
 * supplies Callbacks; all input is drained on the single render/window thread.
 * This is an AXIS platform adapter contract, not the upstream LWJGL libglfw ABI.
 */
public final class AxisGlfwAndroidBackend implements AxisLwjglEventSink, AutoCloseable {
    public interface Callbacks {
        void onKey(int windowId, int key, int scanCode, int action, int modifiers);
        void onMouseButton(int windowId, int button, int action, int modifiers);
        void onCursorPosition(int windowId, double x, double y);
        void onScroll(int windowId, double xOffset, double yOffset);
        void onCommand(String command, float value);
        void onWindowFocus(boolean focused);
        void onWindowSize(int width, int height);

        default void onChar(int windowId, int codePoint) { }
        default void onCursorEnter(int windowId, boolean entered) { }
        default void onTouchPointer(int windowId, int pointerId, int action, double x, double y) { }
    }

    private final AxisLwjglEventConsumer consumer;
    private final Callbacks callbacks;
    private final int windowId;
    private Thread windowThread;
    private volatile boolean closed;
    private int width;
    private int height;

    public AxisGlfwAndroidBackend(AxisLwjglEventConsumer.InputSource source,
            Callbacks callbacks, int windowId, int width, int height) {
        this(new AxisLwjglEventConsumer(source), callbacks, windowId, width, height);
    }

    private AxisGlfwAndroidBackend(AxisLwjglEventConsumer consumer,
            Callbacks callbacks, int windowId, int width, int height) {
        if (consumer == null || callbacks == null) throw new IllegalArgumentException("Input consumer and callbacks are required");
        if (width < 1 || height < 1) throw new IllegalArgumentException("Window dimensions must be positive");
        this.consumer = consumer;
        this.callbacks = callbacks;
        this.windowId = windowId;
        this.width = width;
        this.height = height;
    }

    /** Connects to the launcher's Unix socket using AXIS_RUNTIME_BRIDGE. */
    public static AxisGlfwAndroidBackend connect(AxisLwjglEventConsumer.InputSource source,
            Callbacks callbacks, int windowId, int width, int height) {
        return new AxisGlfwAndroidBackend(source, callbacks, windowId, width, height);
    }

    /** Connects the child JVM to the launcher's AXIS_INPUT_SOCKET IPC endpoint. */
    public static AxisGlfwAndroidBackend connectToLauncher(Callbacks callbacks,
            int windowId, int width, int height) {
        return new AxisGlfwAndroidBackend(AxisRuntimeBridge.createLwjglConsumer(),
                callbacks, windowId, width, height);
    }

    /** Called once for every window/game-loop iteration on the same thread. */
    public int pollEvents(int maxEvents) {
        checkWindowThread();
        if (closed) return 0;
        return consumer.drainOnWindowThread(this, maxEvents);
    }

    public void surfaceChanged(int newWidth, int newHeight) {
        checkWindowThread();
        if (closed || newWidth < 1 || newHeight < 1) return;
        width = newWidth;
        height = newHeight;
        callbacks.onWindowSize(width, height);
    }

    public void focusChanged(boolean focused) {
        checkWindowThread();
        if (!closed) callbacks.onWindowFocus(focused);
    }

    @Override public void onKey(int key, int action, int modifiers) {
        checkWindowThread();
        if (!closed) callbacks.onKey(windowId, key, 0, action, modifiers);
    }
    @Override public void onMouseButton(int button, int action, int modifiers) {
        checkWindowThread();
        if (!closed) callbacks.onMouseButton(windowId, button, action, modifiers);
    }
    @Override public void onCursorPosition(double x, double y) {
        checkWindowThread();
        if (!closed) callbacks.onCursorPosition(windowId, x, y);
    }
    @Override public void onScroll(double xOffset, double yOffset) {
        checkWindowThread();
        if (!closed) callbacks.onScroll(windowId, xOffset, yOffset);
    }
    @Override public void onCommand(String command, float value) {
        checkWindowThread();
        if (!closed) callbacks.onCommand(command, value);
    }
    @Override public void onChar(int codePoint) {
        checkWindowThread();
        if (!closed) callbacks.onChar(windowId, codePoint);
    }
    @Override public void onCursorEnter(boolean entered) {
        checkWindowThread();
        if (!closed) callbacks.onCursorEnter(windowId, entered);
    }
    @Override public void onWindowFocus(boolean focused) {
        checkWindowThread();
        if (!closed) callbacks.onWindowFocus(focused);
    }
    @Override public void onWindowSize(int newWidth, int newHeight) {
        checkWindowThread();
        if (!closed && newWidth > 0 && newHeight > 0) {
            width = newWidth;
            height = newHeight;
            callbacks.onWindowSize(width, height);
        }
    }
    @Override public void onTouchPointer(int pointerId, int action, double x, double y) {
        checkWindowThread();
        if (!closed) callbacks.onTouchPointer(windowId, pointerId, action, x, y);
    }

    private void checkWindowThread() {
        Thread current = Thread.currentThread();
        if (windowThread == null) windowThread = current;
        else if (windowThread != current) throw new IllegalStateException("Android GLFW callbacks must stay on the owning render thread");
    }

    @Override public void close() {
        checkWindowThread();
        if (closed) return;
        closed = true;
        consumer.resetWindowThread();
    }
}
