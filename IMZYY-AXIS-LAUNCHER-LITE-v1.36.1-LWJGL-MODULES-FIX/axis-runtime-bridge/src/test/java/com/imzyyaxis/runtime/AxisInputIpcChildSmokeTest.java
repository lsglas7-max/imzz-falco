package com.imzyyaxis.runtime;

public final class AxisInputIpcChildSmokeTest {
    private AxisInputIpcChildSmokeTest() { }

    public static void main(String[] args) throws Exception {
        final boolean[] received = new boolean[3];
        final double[] cursor = new double[2];
        AxisLwjglEventConsumer consumer = AxisRuntimeBridge.createLwjglConsumer();
        AxisLwjglEventSink sink = new AxisLwjglEventSink() {
            @Override public void onKey(int key, int action, int modifiers) {
                if (key == AxisLwjglEventConsumer.glfwKey("W")
                        && action == AxisLwjglEventConsumer.GLFW_PRESS) received[0] = true;
            }
            @Override public void onMouseButton(int button, int action, int modifiers) {
                if (button == 0 && action == AxisLwjglEventConsumer.GLFW_PRESS) received[1] = true;
            }
            @Override public void onCursorPosition(double x, double y) {
                cursor[0] = x;
                cursor[1] = y;
                if (x == 23.0 && y == -7.0) received[2] = true;
            }
            @Override public void onScroll(double xOffset, double yOffset) { }
            @Override public void onCommand(String command, float value) { }
        };

        long deadline = System.currentTimeMillis() + 5000L;
        while (System.currentTimeMillis() < deadline && !(received[0] && received[1] && received[2])) {
            consumer.drainOnWindowThread(sink, 64);
            Thread.sleep(5L);
        }
        AxisRuntimeBridge.disconnectInput();
        if (!received[0] || !received[1] || !received[2]) {
            throw new AssertionError("Child JVM LWJGL consumer mismatch: key=" + received[0]
                    + ", mouse=" + received[1] + ", cursor=" + cursor[0] + "," + cursor[1]);
        }
        System.out.println("AXIS child JVM LWJGL consumer received key, mouse and cursor callbacks");
    }
}
