package com.imzyyaxis.runtime;

import java.util.ArrayList;
import java.util.List;

public final class AxisTouchControllerTest {
    private AxisTouchControllerTest() { }

    public static void main(String[] args) {
        final List<String> trace = new ArrayList<String>();
        AxisTouchController controller = new AxisTouchController((type, code, x, y, value, pointerId) -> {
            trace.add(type + ":" + code + ":" + pointerId + ":" + x + ":" + y);
            return true;
        });
        controller.resize(1000, 500);

        float joyX = AxisTouchController.joystickCenterX(1000);
        float joyY = AxisTouchController.joystickCenterY(500);
        controller.onPointer(AxisTouchController.ACTION_DOWN, 10, joyX, joyY);
        controller.onPointer(AxisTouchController.ACTION_MOVE, 10, joyX + 70, joyY - 70);
        controller.onPointer(AxisTouchController.ACTION_UP, 10, joyX + 70, joyY - 70);
        assertContains(trace, "keyDown:W:10:0:0", "Joystick did not map forward movement");
        assertContains(trace, "keyDown:D:10:0:0", "Joystick did not map right movement");
        assertContains(trace, "keyUp:W:10:0:0", "Joystick did not release forward movement");
        assertContains(trace, "keyUp:D:10:0:0", "Joystick did not release right movement");

        trace.clear();
        float jumpX = 1000 * 0.91f;
        float jumpY = 500 * 0.43f;
        controller.onPointer(AxisTouchController.ACTION_DOWN, 11, jumpX, jumpY);
        controller.onPointer(AxisTouchController.ACTION_UP, 11, jumpX, jumpY);
        assertContains(trace, "keyDown:SPACE:11:0:0", "Jump button did not press SPACE");
        assertContains(trace, "keyUp:SPACE:11:0:0", "Jump button did not release SPACE");

        trace.clear();
        float attackX = 1000 * 0.81f;
        float attackY = 500 * 0.66f;
        controller.onPointer(AxisTouchController.ACTION_DOWN, 12, attackX, attackY);
        controller.onPointer(AxisTouchController.ACTION_CANCEL, 12, attackX, attackY);
        assertContains(trace, "mouseDown:LEFT:12:0:0", "Attack did not press left mouse button");
        assertContains(trace, "mouseUp:LEFT:12:0:0", "Cancel did not release active mouse button");
        if (controller.activePointerCount() != 0) throw new AssertionError("Pointer state was not cleared after ACTION_CANCEL");

        trace.clear();
        controller.onPointer(AxisTouchController.ACTION_DOWN, 13, 500, 220);
        controller.onPointer(AxisTouchController.ACTION_MOVE, 13, 520, 210);
        controller.onPointer(AxisTouchController.ACTION_UP, 13, 520, 210);
        assertContains(trace, "mouseMove::13:20:-10", "Look gesture did not emit relative mouse movement");

        trace.clear();
        controller.onPointer(AxisTouchController.ACTION_DOWN, 14, joyX, joyY);
        controller.onPointer(AxisTouchController.ACTION_MOVE, 14, joyX, joyY - 70);
        controller.onPointer(AxisTouchController.ACTION_POINTER_DOWN, 15, attackX, attackY);
        controller.onPointer(AxisTouchController.ACTION_POINTER_UP, 15, attackX, attackY);
        controller.onPointer(AxisTouchController.ACTION_UP, 14, joyX, joyY - 70);
        assertContains(trace, "keyDown:W:14:0:0", "Movement did not remain active during a second touch");
        assertContains(trace, "mouseDown:LEFT:15:0:0", "Second pointer did not activate attack while moving");
        assertContains(trace, "mouseUp:LEFT:15:0:0", "Second pointer did not release attack");
        assertContains(trace, "keyUp:W:14:0:0", "Movement key was not released after the first pointer ended");

        trace.clear();
        controller.onPointer(AxisTouchController.ACTION_DOWN, 16, joyX, joyY);
        controller.onPointer(AxisTouchController.ACTION_MOVE, 16, joyX, joyY - 70);
        controller.resize(600, 1000);
        assertContains(trace, "keyUp:W:16:0:0", "Surface resize did not release a held joystick key");
        if (controller.activePointerCount() != 0) throw new AssertionError("Pointer state survived a surface resize");

        for (AxisTouchController.Button button : AxisTouchController.buttons()) {
            int glfwCode = "mouse".equals(button.type)
                    ? AxisLwjglEventConsumer.glfwMouseButton(button.code)
                    : AxisLwjglEventConsumer.glfwKey(button.code);
            if (glfwCode < 0) throw new AssertionError("Touch button has no GLFW mapping: " + button.id);
        }

        System.out.println("AXIS touch controller tests passed");
    }

    private static void assertContains(List<String> trace, String expected, String message) {
        if (!trace.contains(expected)) throw new AssertionError(message + ": " + trace);
    }
}
