package com.imzyyaxis.runtime;

/**
 * Event endpoint for AXIS's Android GLFW/LWJGL backend.
 * Implementations must call these methods from the LWJGL window/game thread.
 */
public interface AxisLwjglEventSink {
    void onKey(int glfwKey, int action, int modifiers);
    void onMouseButton(int glfwButton, int action, int modifiers);
    void onCursorPosition(double x, double y);
    void onScroll(double xOffset, double yOffset);
    void onCommand(String command, float value);

    /** Unicode scalar callback; implementations map this to GLFW character input. */
    default void onChar(int codePoint) { }

    default void onCursorEnter(boolean entered) { }

    default void onWindowFocus(boolean focused) { }

    default void onWindowSize(int width, int height) { }

    /** Raw pointer callback retained for touch-aware game adapters. */
    default void onTouchPointer(int pointerId, int action, double x, double y) { }
}
