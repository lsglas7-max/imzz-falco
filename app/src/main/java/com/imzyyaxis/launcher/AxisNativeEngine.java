package com.imzyyaxis.launcher;

import android.app.Application;
import android.view.Surface;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** JNI boundary for AXIS native diagnostics and the Minecraft-host input queue. */
final class AxisNativeEngine {
    private static final boolean LOADED;
    private static final String LOAD_ERROR;

    static {
        boolean loaded = false;
        String error = "";
        try {
            System.loadLibrary("axisengine");
            loaded = true;
        } catch (Throwable throwable) {
            error = throwable.getClass().getSimpleName() + ": " + String.valueOf(throwable.getMessage());
        }
        LOADED = loaded;
        LOAD_ERROR = error;
    }

    private AxisNativeEngine() { }

    static JSONObject getBridgeInfo() {
        if (!LOADED) return error("native_bridge_unavailable", LOAD_ERROR);
        try {
            return new JSONObject(nativeBridgeInfo());
        } catch (Exception exception) {
            return error("native_bridge_invalid_response", exception.getMessage());
        }
    }

    static JSONObject inspectElf(String path, boolean requireJvmSymbol) {
        if (!LOADED) return error("native_bridge_unavailable", LOAD_ERROR);
        if (path == null || path.trim().isEmpty()) return error("empty_path", "Path file kosong.");
        try {
            return new JSONObject(nativeInspectElf(path, requireJvmSymbol));
        } catch (Exception exception) {
            return error("elf_inspection_failed", exception.getMessage());
        }
    }

    static JSONObject probeVulkanCapabilities() {
        if (!LOADED) return error("native_bridge_unavailable", LOAD_ERROR);
        try {
            return new JSONObject(nativeProbeVulkan());
        } catch (Exception exception) {
            return error("vulkan_probe_failed", exception.getMessage());
        }
    }

    static boolean isLoaded() {
        return LOADED;
    }

    static JSONObject getGameInputStatus() {
        if (!LOADED) return error("native_bridge_unavailable", LOAD_ERROR);
        try {
            return new JSONObject(nativeGetGameInputStatus());
        } catch (Exception exception) {
            return error("native_input_status_failed", exception.getMessage());
        }
    }

    static JSONObject dispatchGameInput(String type, String code, int x, int y, float value, int pointerId) {
        if (!LOADED) return error("native_bridge_unavailable", LOAD_ERROR);
        if (!isAllowedInputType(type)) return error("invalid_input_type", "Jenis input tidak diizinkan.");
        if (code == null || code.length() > 255) return error("invalid_input_code", "Kode input tidak valid.");
        if (!Float.isFinite(value)) return error("invalid_input_value", "Nilai input harus berupa angka finite.");
        try {
            if (!nativeIsGameInputConnected()) {
                return error("game_runtime_not_attached", "Native router siap, tetapi belum ada Minecraft game host yang aktif.");
            }
            if (!nativeDispatchGameInput(type, code, x, y, value, pointerId)) {
                return error("game_input_queue_full", "Antrean input penuh; game host harus mengambil event lebih cepat.");
            }
            JSONObject result = new JSONObject();
            result.put("ok", true);
            result.put("queued", true);
            result.put("gameInputConnected", true);
            result.put("message", "Input masuk ke antrean native AXIS untuk diproses game host.");
            return result;
        } catch (Exception exception) {
            return error("game_input_dispatch_failed", exception.getMessage());
        }
    }

    static boolean attachGameHost(String sessionId) {
        if (!LOADED || sessionId == null || sessionId.trim().isEmpty()) return false;
        return nativeAttachGameHost(sessionId.trim());
    }

    static void detachGameHost() {
        if (LOADED) nativeDetachGameHost();
    }

    static JSONArray pollGameInput(int maxEvents) {
        if (!LOADED) return new JSONArray();
        int bounded = Math.max(0, Math.min(512, maxEvents));
        try {
            return new JSONArray(nativePollGameInput(bounded));
        } catch (JSONException exception) {
            return new JSONArray();
        }
    }

    static int releaseAllGameInput() {
        return LOADED ? nativeReleaseAllGameInput() : 0;
    }

    static int launchEmbeddedJvm(String jliPath, String runtimeRoot, String workDir,
            String nativePath, String logPath, String inputSocket, String renderer, Application application, String[] arguments) {
        if (!LOADED || jliPath == null || runtimeRoot == null || workDir == null
                || nativePath == null || logPath == null || inputSocket == null || application == null
                || arguments == null) return -1000;
        try {
            return nativeLaunchEmbeddedJvm(jliPath, runtimeRoot, workDir, nativePath,
                    logPath, inputSocket, renderer == null ? "auto" : renderer, application, arguments);
        } catch (RuntimeException exception) {
            return -5;
        }
    }

    static boolean setGameSurface(Surface surface) {
        return LOADED && surface != null && nativeSetGameSurface(surface);
    }

    static void clearGameSurface() {
        if (LOADED) nativeClearGameSurface();
    }

    static JSONObject getGameSurfaceStatus() {
        if (!LOADED) return error("native_bridge_unavailable", LOAD_ERROR);
        try { return new JSONObject(nativeGetGameSurfaceStatus()); }
        catch (Exception exception) { return error("native_surface_status_failed", exception.getMessage()); }
    }

    static int spawnJvmProcess(String linker, String javaBinary, String runtimeHome,
            String workingDirectory, String nativeLibraryPath, String logPath,
            String inputSocketPath, String[] arguments) {
        if (!LOADED) return -1000;
        if (javaBinary == null || runtimeHome == null || workingDirectory == null || arguments == null) return -22;
        try {
            return nativeSpawnJvmProcess(linker == null ? "" : linker, javaBinary, runtimeHome,
                    workingDirectory, nativeLibraryPath == null ? "" : nativeLibraryPath,
                    logPath == null ? "" : logPath, inputSocketPath == null ? "" : inputSocketPath,
                    arguments);
        } catch (RuntimeException exception) {
            return -5;
        }
    }

    static int waitJvmProcess(int processId) {
        return LOADED && processId > 0 ? nativeWaitJvmProcess(processId) : -22;
    }

    static boolean signalJvmProcess(int processId, boolean force) {
        return LOADED && processId > 0 && nativeSignalJvmProcess(processId, force);
    }

    static boolean startGameInputIpc(String socketPath) {
        return LOADED && socketPath != null && nativeStartGameInputIpc(socketPath);
    }

    static void stopGameInputIpc() {
        if (LOADED) nativeStopGameInputIpc();
    }

    static boolean isGameInputIpcConnected() {
        return LOADED && nativeIsGameInputIpcConnected();
    }

    private static boolean isAllowedInputType(String type) {
        if (type == null) return false;
        return type.equals("keyDown") || type.equals("keyUp") || type.equals("mouseDown")
                || type.equals("mouseUp") || type.equals("mouseMove") || type.equals("mouseScroll")
                || type.equals("command") || type.equals("charInput") || type.equals("cursorEnter")
                || type.equals("windowFocus") || type.equals("windowSize") || type.equals("touchDown")
                || type.equals("touchMove") || type.equals("touchUp");
    }

    private static JSONObject error(String code, String message) {
        JSONObject result = new JSONObject();
        try {
            result.put("ok", false);
            result.put("error", code);
            result.put("message", message == null ? "Tidak diketahui" : message);
            result.put("nativeRouterReady", LOADED);
        } catch (JSONException ignored) { }
        return result;
    }

    private static native String nativeBridgeInfo();
    private static native String nativeProbeVulkan();
    private static native String nativeInspectElf(String path, boolean requireJvmSymbol);
    private static native String nativeGetGameInputStatus();
    private static native boolean nativeAttachGameHost(String sessionId);
    private static native void nativeDetachGameHost();
    private static native int nativeReleaseAllGameInput();
    private static native String nativePollGameInput(int maxEvents);
    private static native boolean nativeIsGameInputConnected();
    private static native boolean nativeDispatchGameInput(String type, String code, int x, int y, float value, int pointerId);
    private static native int nativeLaunchEmbeddedJvm(String jliPath, String runtimeRoot,
            String workDir, String nativePath, String logPath, String inputSocket,
            String renderer, Application application, String[] arguments);
    private static native boolean nativeSetGameSurface(Surface surface);
    private static native void nativeClearGameSurface();
    private static native String nativeGetGameSurfaceStatus();
    private static native int nativeSpawnJvmProcess(String linker, String javaBinary, String runtimeHome,
            String workingDirectory, String nativeLibraryPath, String logPath, String inputSocketPath,
            String[] arguments);
    private static native int nativeWaitJvmProcess(int processId);
    private static native boolean nativeSignalJvmProcess(int processId, boolean force);
    private static native boolean nativeStartGameInputIpc(String socketPath);
    private static native void nativeStopGameInputIpc();
    private static native boolean nativeIsGameInputIpcConnected();
}
