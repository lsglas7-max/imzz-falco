package com.imzyyaxis.runtime;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Converts AXIS IPC records into GLFW-style keyboard, mouse, cursor and scroll events.
 * drainOnWindowThread must be called by the Android GLFW backend during its poll loop.
 */
public final class AxisLwjglEventConsumer {
    public interface InputSource {
        /** Returns the next 8-field AXIS event or null when no event is available. */
        String[] poll();
    }

    public static final int GLFW_RELEASE = 0;
    public static final int GLFW_PRESS = 1;
    public static final int GLFW_MOD_SHIFT = 0x0001;
    public static final int GLFW_MOD_CONTROL = 0x0002;
    public static final int GLFW_MOD_ALT = 0x0004;
    public static final int GLFW_MOD_CAPS_LOCK = 0x0010;

    private final InputSource source;
    private final Set<String> pressedKeys = new HashSet<String>();
    private Thread ownerThread;
    private double cursorX;
    private double cursorY;
    private int primaryTouchPointer = -1;

    public AxisLwjglEventConsumer(InputSource source) {
        if (source == null) throw new IllegalArgumentException("InputSource is required");
        this.source = source;
    }

    /** Drain up to maxEvents. Call only from the GLFW/game window thread. */
    public int drainOnWindowThread(AxisLwjglEventSink sink, int maxEvents) {
        if (sink == null) throw new IllegalArgumentException("LWJGL event sink is required");
        if (maxEvents < 1 || maxEvents > 512) throw new IllegalArgumentException("maxEvents must be between 1 and 512");
        Thread current = Thread.currentThread();
        if (ownerThread == null) ownerThread = current;
        else if (ownerThread != current) throw new IllegalStateException("LWJGL input events must be drained on the same window thread");

        int consumed = 0;
        while (consumed < maxEvents) {
            String[] event = source.poll();
            if (event == null) break;
            consumed++;
            if (event.length < 8) continue;
            dispatch(event, sink);
        }
        return consumed;
    }

    public void resetWindowThread() {
        ownerThread = null;
        pressedKeys.clear();
        cursorX = 0;
        cursorY = 0;
        primaryTouchPointer = -1;
    }

    private void dispatch(String[] e, AxisLwjglEventSink sink) {
        String type = e[0];
        String code = e[1] == null ? "" : e[1].toUpperCase(Locale.ROOT);
        int x = parseInt(e[2]);
        int y = parseInt(e[3]);
        float value = parseFloat(e[4]);
        if ("keyDown".equals(type) || "keyUp".equals(type)) {
            int key = glfwKey(code);
            if (key == -1) return;
            if ("keyDown".equals(type)) pressedKeys.add(code);
            else pressedKeys.remove(code);
            sink.onKey(key, "keyDown".equals(type) ? GLFW_PRESS : GLFW_RELEASE, modifiers());
        } else if ("mouseDown".equals(type) || "mouseUp".equals(type)) {
            int button = glfwMouseButton(code);
            if (button >= 0) sink.onMouseButton(button, "mouseDown".equals(type) ? GLFW_PRESS : GLFW_RELEASE, modifiers());
        } else if ("mouseMove".equals(type)) {
            cursorX += x;
            cursorY += y;
            sink.onCursorPosition(cursorX, cursorY);
        } else if ("mouseScroll".equals(type)) {
            double delta = value;
            if (delta == 0.0 && "UP".equals(code)) delta = 1.0;
            if (delta == 0.0 && "DOWN".equals(code)) delta = -1.0;
            sink.onScroll(0.0, delta);
        } else if ("command".equals(type)) {
            sink.onCommand(code, value);
        } else if ("charInput".equals(type)) {
            if (Character.isValidCodePoint(x) && !(x >= 0xD800 && x <= 0xDFFF)) sink.onChar(x);
        } else if ("cursorEnter".equals(type)) {
            sink.onCursorEnter(value > 0.5f);
        } else if ("windowFocus".equals(type)) {
            sink.onWindowFocus(value > 0.5f);
        } else if ("windowSize".equals(type)) {
            if (x > 0 && y > 0) sink.onWindowSize(x, y);
        } else if ("touchDown".equals(type) || "touchMove".equals(type) || "touchUp".equals(type)) {
            int pointerId = parseInt(e[5]);
            int action = "touchDown".equals(type) ? GLFW_PRESS
                    : ("touchUp".equals(type) ? GLFW_RELEASE : 2);
            sink.onTouchPointer(pointerId, action, x, y);
            if ("touchDown".equals(type) && primaryTouchPointer < 0) {
                primaryTouchPointer = pointerId;
                cursorX = x;
                cursorY = y;
                sink.onCursorPosition(cursorX, cursorY);
                sink.onMouseButton(0, GLFW_PRESS, modifiers());
            } else if ("touchMove".equals(type) && pointerId == primaryTouchPointer) {
                cursorX = x;
                cursorY = y;
                sink.onCursorPosition(cursorX, cursorY);
            } else if ("touchUp".equals(type) && pointerId == primaryTouchPointer) {
                cursorX = x;
                cursorY = y;
                sink.onCursorPosition(cursorX, cursorY);
                sink.onMouseButton(0, GLFW_RELEASE, modifiers());
                primaryTouchPointer = -1;
            }
        }
    }

    private int modifiers() {
        int mods = 0;
        if (pressedKeys.contains("LEFT_SHIFT") || pressedKeys.contains("RIGHT_SHIFT") || pressedKeys.contains("SHIFT")) mods |= GLFW_MOD_SHIFT;
        if (pressedKeys.contains("LEFT_CONTROL") || pressedKeys.contains("RIGHT_CONTROL") || pressedKeys.contains("CTRL") || pressedKeys.contains("CONTROL")) mods |= GLFW_MOD_CONTROL;
        if (pressedKeys.contains("LEFT_ALT") || pressedKeys.contains("RIGHT_ALT") || pressedKeys.contains("ALT")) mods |= GLFW_MOD_ALT;
        if (pressedKeys.contains("CAPS_LOCK")) mods |= GLFW_MOD_CAPS_LOCK;
        return mods;
    }

    public static int glfwMouseButton(String code) {
        if ("LEFT".equals(code) || "MOUSE1".equals(code)) return 0;
        if ("RIGHT".equals(code) || "MOUSE2".equals(code)) return 1;
        if ("MIDDLE".equals(code) || "MOUSE3".equals(code)) return 2;
        if ("MOUSE4".equals(code)) return 3;
        if ("MOUSE5".equals(code)) return 4;
        return -1;
    }

    public static int glfwKey(String code) {
        if (code == null || code.length() == 0) return -1;
        if (code.length() == 1) {
            char c = code.charAt(0);
            if (c >= 'A' && c <= 'Z') return c;
            if (c >= '0' && c <= '9') return c;
            switch (c) {
                case ' ': return 32;
                case '\'': return 39;
                case ',': return 44;
                case '-': return 45;
                case '.': return 46;
                case '/': return 47;
                case ';': return 59;
                case '=': return 61;
                case '[': return 91;
                case '\\': return 92;
                case ']': return 93;
                case '`': return 96;
                default: return -1;
            }
        }
        if (code.startsWith("F")) {
            try {
                int n = Integer.parseInt(code.substring(1));
                if (n >= 1 && n <= 25) return 289 + n;
            } catch (NumberFormatException ignored) { }
        }
        if (code.startsWith("KP_")) {
            String key = code.substring(3);
            if (key.length() == 1 && key.charAt(0) >= '0' && key.charAt(0) <= '9') return 320 + key.charAt(0) - '0';
            if ("DECIMAL".equals(key)) return 330;
            if ("DIVIDE".equals(key)) return 331;
            if ("MULTIPLY".equals(key)) return 332;
            if ("SUBTRACT".equals(key)) return 333;
            if ("ADD".equals(key)) return 334;
            if ("ENTER".equals(key)) return 335;
            if ("EQUAL".equals(key)) return 336;
        }
        switch (code) {
            case "SPACE": return 32;
            case "ESC": case "ESCAPE": return 256;
            case "ENTER": case "RETURN": return 257;
            case "TAB": return 258;
            case "BACKSPACE": return 259;
            case "INSERT": return 260;
            case "DELETE": return 261;
            case "RIGHT": return 262;
            case "LEFT": return 263;
            case "DOWN": return 264;
            case "UP": return 265;
            case "PAGE_UP": return 266;
            case "PAGE_DOWN": return 267;
            case "HOME": return 268;
            case "END": return 269;
            case "CAPS_LOCK": return 280;
            case "SCROLL_LOCK": return 281;
            case "NUM_LOCK": return 282;
            case "PRINT_SCREEN": return 283;
            case "PAUSE": return 284;
            case "LEFT_SHIFT": return 340;
            case "LEFT_CONTROL": case "LEFT_CTRL": return 341;
            case "LEFT_ALT": return 342;
            case "LEFT_SUPER": return 343;
            case "RIGHT_SHIFT": return 344;
            case "RIGHT_CONTROL": case "RIGHT_CTRL": return 345;
            case "RIGHT_ALT": return 346;
            case "RIGHT_SUPER": return 347;
            case "MENU": return 348;
            case "SHIFT": return 340;
            case "CTRL": case "CONTROL": return 341;
            case "ALT": return 342;
            default: return -1;
        }
    }

    private static int parseInt(String value) {
        try { return Integer.parseInt(value); }
        catch (Exception ignored) { return 0; }
    }

    private static float parseFloat(String value) {
        try {
            float parsed = Float.parseFloat(value);
            return Float.isFinite(parsed) ? parsed : 0.0F;
        } catch (Exception ignored) { return 0.0F; }
    }
}
