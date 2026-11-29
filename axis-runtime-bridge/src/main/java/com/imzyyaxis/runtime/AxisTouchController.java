package com.imzyyaxis.runtime;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Multi-touch Minecraft control mapper. It converts Android pointer positions
 * into GLFW-compatible key/mouse records; the caller supplies the IPC sink.
 */
public final class AxisTouchController {
    public interface InputSink {
        boolean dispatch(String type, String code, int x, int y, float value, int pointerId);
    }

    public static final int ACTION_DOWN = 0;
    public static final int ACTION_UP = 1;
    public static final int ACTION_MOVE = 2;
    public static final int ACTION_CANCEL = 3;
    public static final int ACTION_POINTER_DOWN = 5;
    public static final int ACTION_POINTER_UP = 6;

    public static final class Button {
        public final String id;
        public final String label;
        public final String type;
        public final String code;
        public final float x;
        public final float y;

        private Button(String id, String label, String type, String code, float x, float y) {
            this.id = id;
            this.label = label;
            this.type = type;
            this.code = code;
            this.x = x;
            this.y = y;
        }
    }

    private static final Button[] BUTTONS = new Button[] {
        new Button("jump", "JUMP", "key", "SPACE", 0.91f, 0.43f),
        new Button("attack", "HIT", "mouse", "LEFT", 0.81f, 0.66f),
        new Button("use", "USE", "mouse", "RIGHT", 0.94f, 0.66f),
        new Button("sprint", "RUN", "key", "LEFT_CONTROL", 0.68f, 0.43f),
        new Button("sneak", "SNEAK", "key", "LEFT_SHIFT", 0.81f, 0.89f),
        new Button("inventory", "INV", "key", "E", 0.94f, 0.89f),
        new Button("drop", "DROP", "key", "Q", 0.68f, 0.89f),
        new Button("perspective", "VIEW", "key", "F5", 0.55f, 0.76f)
    };

    private enum PointerKind { JOYSTICK, BUTTON, LOOK }

    private static final class PointerState {
        final PointerKind kind;
        final Button button;
        float lastX;
        float lastY;

        PointerState(PointerKind kind, Button button, float x, float y) {
            this.kind = kind;
            this.button = button;
            this.lastX = x;
            this.lastY = y;
        }
    }

    private final InputSink sink;
    private final Map<Integer, PointerState> pointers = new HashMap<Integer, PointerState>();
    private final Set<String> joystickKeys = new HashSet<String>();
    private int width;
    private int height;
    private int joystickPointer = -1;

    public AxisTouchController(InputSink sink) {
        if (sink == null) throw new IllegalArgumentException("Touch input sink is required");
        this.sink = sink;
    }

    public static Button[] buttons() {
        Button[] copy = new Button[BUTTONS.length];
        System.arraycopy(BUTTONS, 0, copy, 0, BUTTONS.length);
        return copy;
    }

    public static float joystickCenterX(int width) { return width * 0.18f; }
    public static float joystickCenterY(int height) { return height * 0.75f; }
    public static float joystickRadius(int width, int height) { return Math.min(width, height) * 0.135f; }
    public static float buttonRadius(int width, int height) { return Math.min(width, height) * 0.066f; }

    public void resize(int newWidth, int newHeight) {
        if (newWidth < 1 || newHeight < 1) throw new IllegalArgumentException("Touch surface dimensions must be positive");
        if (width > 0 && height > 0 && (width != newWidth || height != newHeight)) releaseAll();
        width = newWidth;
        height = newHeight;
    }

    public boolean onPointer(int action, int pointerId, float x, float y) {
        if (width < 1 || height < 1) return false;
        if (action == ACTION_CANCEL) {
            releaseAll();
            return true;
        }
        if (action == ACTION_DOWN || action == ACTION_POINTER_DOWN) {
            beginPointer(pointerId, x, y);
            return true;
        }
        if (action == ACTION_MOVE) {
            movePointer(pointerId, x, y);
            return true;
        }
        if (action == ACTION_UP || action == ACTION_POINTER_UP) {
            endPointer(pointerId);
            return true;
        }
        return false;
    }

    public void releaseAll() {
        for (Map.Entry<Integer, PointerState> entry : new ArrayList<Map.Entry<Integer, PointerState>>(pointers.entrySet())) {
            PointerState state = entry.getValue();
            int id = entry.getKey();
            if (state.kind == PointerKind.BUTTON) releaseButton(state.button, id);
        }
        for (String key : new HashSet<String>(joystickKeys)) {
            sink.dispatch("keyUp", key, 0, 0, 0.0f, joystickPointer);
        }
        joystickKeys.clear();
        pointers.clear();
        joystickPointer = -1;
    }

    public int activePointerCount() { return pointers.size(); }

    private void beginPointer(int pointerId, float x, float y) {
        if (pointers.containsKey(pointerId)) endPointer(pointerId);
        Button button = hitButton(x, y);
        if (button != null) {
            PointerState state = new PointerState(PointerKind.BUTTON, button, x, y);
            pointers.put(pointerId, state);
            pressButton(button, pointerId);
            return;
        }
        if (joystickPointer < 0 && isInJoystickZone(x, y)) {
            joystickPointer = pointerId;
            pointers.put(pointerId, new PointerState(PointerKind.JOYSTICK, null, x, y));
            updateJoystick(pointerId, x, y);
            return;
        }
        pointers.put(pointerId, new PointerState(PointerKind.LOOK, null, x, y));
    }

    private void movePointer(int pointerId, float x, float y) {
        PointerState state = pointers.get(pointerId);
        if (state == null) return;
        if (state.kind == PointerKind.JOYSTICK) {
            updateJoystick(pointerId, x, y);
        } else if (state.kind == PointerKind.LOOK) {
            int deltaX = Math.round(x - state.lastX);
            int deltaY = Math.round(y - state.lastY);
            if (deltaX != 0 || deltaY != 0) {
                sink.dispatch("mouseMove", "", deltaX, deltaY, 0.0f, pointerId);
            }
        }
        state.lastX = x;
        state.lastY = y;
    }

    private void endPointer(int pointerId) {
        PointerState state = pointers.remove(pointerId);
        if (state == null) return;
        if (state.kind == PointerKind.BUTTON) releaseButton(state.button, pointerId);
        if (state.kind == PointerKind.JOYSTICK) {
            for (String key : new HashSet<String>(joystickKeys)) {
                sink.dispatch("keyUp", key, 0, 0, 0.0f, pointerId);
            }
            joystickKeys.clear();
            joystickPointer = -1;
        }
    }

    private boolean isInJoystickZone(float x, float y) {
        float cx = joystickCenterX(width);
        float cy = joystickCenterY(height);
        float radius = joystickRadius(width, height) * 1.85f;
        float dx = x - cx;
        float dy = y - cy;
        return x <= width * 0.40f && y >= height * 0.40f && dx * dx + dy * dy <= radius * radius;
    }

    private Button hitButton(float x, float y) {
        float radius = buttonRadius(width, height) * 1.35f;
        float radiusSquared = radius * radius;
        for (Button button : BUTTONS) {
            float dx = x - width * button.x;
            float dy = y - height * button.y;
            if (dx * dx + dy * dy <= radiusSquared) return button;
        }
        return null;
    }

    private void updateJoystick(int pointerId, float x, float y) {
        float dx = (x - joystickCenterX(width)) / joystickRadius(width, height);
        float dy = (y - joystickCenterY(height)) / joystickRadius(width, height);
        Set<String> next = new HashSet<String>();
        if (Math.abs(dx) >= 0.28f) next.add(dx < 0 ? "A" : "D");
        if (Math.abs(dy) >= 0.28f) next.add(dy < 0 ? "W" : "S");
        for (String previous : new HashSet<String>(joystickKeys)) {
            if (!next.contains(previous)) sink.dispatch("keyUp", previous, 0, 0, 0.0f, pointerId);
        }
        for (String current : next) {
            if (!joystickKeys.contains(current)) sink.dispatch("keyDown", current, 0, 0, 1.0f, pointerId);
        }
        joystickKeys.clear();
        joystickKeys.addAll(next);
    }

    private void pressButton(Button button, int pointerId) {
        sink.dispatch("mouse".equals(button.type) ? "mouseDown" : "keyDown",
                button.code, 0, 0, 1.0f, pointerId);
    }

    private void releaseButton(Button button, int pointerId) {
        sink.dispatch("mouse".equals(button.type) ? "mouseUp" : "keyUp",
                button.code, 0, 0, 0.0f, pointerId);
    }
}
