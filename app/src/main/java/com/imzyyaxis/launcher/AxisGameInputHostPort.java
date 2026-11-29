package com.imzyyaxis.launcher;

import org.json.JSONArray;

/**
 * Native input port used by the AXIS Minecraft host after the JVM and LWJGL
 * window/input backend are ready. The host must poll on its game/window thread.
 */
final class AxisGameInputHostPort {
    private AxisGameInputHostPort() { }

    static boolean attachAfterWindowReady(String gameSessionId) {
        return AxisNativeEngine.attachGameHost(gameSessionId);
    }

    static JSONArray pollOnGameThread(int maxEvents) {
        return AxisNativeEngine.pollGameInput(maxEvents);
    }

    static int releasePressedInputs() {
        return AxisNativeEngine.releaseAllGameInput();
    }

    static void detachOnGameExit() {
        AxisNativeEngine.detachGameHost();
    }
}
