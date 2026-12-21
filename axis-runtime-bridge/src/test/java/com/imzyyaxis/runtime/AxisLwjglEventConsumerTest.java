package com.imzyyaxis.runtime;

import java.util.ArrayDeque;
import java.util.Queue;

public final class AxisLwjglEventConsumerTest {
    private AxisLwjglEventConsumerTest() { }

    public static void main(String[] args) {
        final Queue<String[]> events = new ArrayDeque<String[]>();
        events.add(event("keyDown", "W", "0", "0", "1"));
        events.add(event("keyDown", "LEFT_SHIFT", "0", "0", "1"));
        events.add(event("keyUp", "LEFT_SHIFT", "0", "0", "0"));
        events.add(event("mouseDown", "LEFT", "0", "0", "1"));
        events.add(event("mouseMove", "", "15", "-4", "0"));
        events.add(event("mouseScroll", "UP", "0", "0", "0"));
        events.add(event("charInput", "", "128578", "0", "0"));
        events.add(event("cursorEnter", "", "0", "0", "1"));
        events.add(event("windowFocus", "", "0", "0", "1"));
        events.add(event("windowSize", "", "1280", "720", "0"));
        events.add(event("touchDown", "", "400", "200", "1", "7"));
        events.add(event("touchMove", "", "420", "210", "0", "7"));
        events.add(event("touchUp", "", "420", "210", "0", "7"));

        final StringBuilder trace = new StringBuilder();
        AxisLwjglEventSink sink = new AxisLwjglEventSink() {
            @Override public void onKey(int key, int action, int mods) { trace.append("K:").append(key).append(':').append(action).append(':').append(mods).append(';'); }
            @Override public void onMouseButton(int button, int action, int mods) { trace.append("M:").append(button).append(':').append(action).append(';'); }
            @Override public void onCursorPosition(double x, double y) { trace.append("C:").append(x).append(':').append(y).append(';'); }
            @Override public void onScroll(double x, double y) { trace.append("S:").append(x).append(':').append(y).append(';'); }
            @Override public void onCommand(String command, float value) { trace.append("D:").append(command).append(';'); }
            @Override public void onChar(int codePoint) { trace.append("T:").append(codePoint).append(';'); }
            @Override public void onCursorEnter(boolean entered) { trace.append("E:").append(entered).append(';'); }
            @Override public void onWindowFocus(boolean focused) { trace.append("F:").append(focused).append(';'); }
            @Override public void onWindowSize(int width, int height) { trace.append("W:").append(width).append(':').append(height).append(';'); }
            @Override public void onTouchPointer(int pointerId, int action, double x, double y) { trace.append("P:").append(pointerId).append(':').append(action).append(';'); }
        };
        AxisLwjglEventConsumer consumer = new AxisLwjglEventConsumer(new AxisLwjglEventConsumer.InputSource() {
            @Override public String[] poll() { return events.poll(); }
        });
        int count = consumer.drainOnWindowThread(sink, 16);
        if (count != 13) throw new AssertionError("Expected 13 events, got " + count);
        String output = trace.toString();
        if (!output.contains("K:87:1:0;")) throw new AssertionError("W key mapping failed: " + output);
        if (!output.contains("K:340:1:1;")) throw new AssertionError("Shift modifier mapping failed: " + output);
        if (!output.contains("K:340:0:0;")) throw new AssertionError("Shift release mapping failed: " + output);
        if (!output.contains("M:0:1;")) throw new AssertionError("Left mouse mapping failed: " + output);
        if (!output.contains("C:15.0:-4.0;")) throw new AssertionError("Relative cursor mapping failed: " + output);
        if (!output.contains("S:0.0:1.0;")) throw new AssertionError("Scroll mapping failed: " + output);
        if (!output.contains("T:128578;")) throw new AssertionError("Unicode character mapping failed: " + output);
        if (!output.contains("E:true;")) throw new AssertionError("Cursor-enter callback failed: " + output);
        if (!output.contains("F:true;")) throw new AssertionError("Window-focus callback failed: " + output);
        if (!output.contains("W:1280:720;")) throw new AssertionError("Window-size callback failed: " + output);
        if (!output.contains("P:7:1;")) throw new AssertionError("Touch-pointer callback failed: " + output);
        if (!output.contains("M:0:1;") || !output.contains("M:0:0;")) throw new AssertionError("Primary touch mouse translation failed: " + output);
        if (!output.contains("C:400.0:200.0;") || !output.contains("C:420.0:210.0;")) throw new AssertionError("Touch cursor translation failed: " + output);

        final boolean[] rejected = new boolean[1];
        Thread checker = new Thread(new Runnable() {
            @Override public void run() {
                try { consumer.drainOnWindowThread(sink, 1); }
                catch (IllegalStateException expected) { rejected[0] = true; }
            }
        });
        checker.start();
        try { checker.join(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new AssertionError(e); }
        if (!rejected[0]) throw new AssertionError("Consumer accepted events from a different thread");
        System.out.println("AXIS LWJGL event consumer tests passed");
    }

    private static String[] event(String type, String code, String x, String y, String value) {
        return event(type, code, x, y, value, "0");
    }

    private static String[] event(String type, String code, String x, String y, String value, String pointerId) {
        return new String[]{type, code, x, y, value, pointerId, "1", "1"};
    }
}
