package com.imzyyaxis.launcher;

import org.json.JSONObject;
import com.imzyyaxis.runtime.AxisRuntimeBridge;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;

/** Host-JVM smoke test for the real JNI boundary and native input queue. */
public final class AxisNativeEngineJniSmokeTest {
    private AxisNativeEngineJniSmokeTest() { }

    public static void main(String[] args) {
        if (!AxisNativeEngine.isLoaded()) throw new AssertionError("AXIS native library did not load");

        String detachedStatus = AxisNativeEngine.getGameInputStatus().toString();
        if (!detachedStatus.contains("\"gameHostAttached\":false")) {
            throw new AssertionError("Input host must start detached: " + detachedStatus);
        }

        JSONObject rejected = AxisNativeEngine.dispatchGameInput("keyDown", "W", 0, 0, 1.0F, 1);
        if (rejected.optBoolean("ok") || !"game_runtime_not_attached".equals(rejected.optString("error"))) {
            throw new AssertionError("Input must be rejected while no game host is attached");
        }

        if (!AxisNativeEngine.attachGameHost("jni-smoke-session")) {
            throw new AssertionError("Native game host attach failed");
        }
        String attachedStatus = AxisNativeEngine.getGameInputStatus().toString();
        if (!attachedStatus.contains("\"gameHostAttached\":true")
                || !attachedStatus.contains("\"gameInputConnected\":false")
                || !attachedStatus.contains("\"childIpcConnected\":false")) {
            throw new AssertionError("Attaching the queue must not be reported as a connected child JVM: " + attachedStatus);
        }

        dispatch("keyDown", "W", 0, 0, 1.0F, 7);
        dispatch("mouseMove", "", 24, -8, 0.0F, 7);
        dispatch("mouseDown", "LEFT", 0, 0, 1.0F, 7);
        String events = AxisNativeEngine.pollGameInput(8).toString();
        int keyDown = events.indexOf("\"type\":\"keyDown\"");
        int mouseMove = events.indexOf("\"type\":\"mouseMove\"");
        int mouseDown = events.indexOf("\"type\":\"mouseDown\"");
        if (keyDown < 0 || mouseMove < keyDown || mouseDown < mouseMove || !events.contains("\"code\":\"W\"")) {
            throw new AssertionError("Native JNI queue order/payload mismatch: " + events);
        }

        if (AxisNativeEngine.releaseAllGameInput() != 2) {
            throw new AssertionError("Focus release should enqueue both key-up and mouse-up");
        }
        String releases = AxisNativeEngine.pollGameInput(8).toString();
        if (!releases.contains("\"type\":\"keyUp\"")
                || !releases.contains("\"type\":\"mouseUp\"")) {
            throw new AssertionError("Native focus-release events are missing: " + releases);
        }

        AxisNativeEngine.detachGameHost();
        String finalStatus = AxisNativeEngine.getGameInputStatus().toString();
        if (!finalStatus.contains("\"gameInputConnected\":false")) {
            throw new AssertionError("Input host did not detach: " + finalStatus);
        }

        verifyFailedExecReported();
        verifyChildJvmInputIpc();
        verifyOpenAlJniBoundary();
        System.out.println("AXIS Java/JNI/native input + child JVM IPC + OpenAL JNI smoke test passed");
    }

    private static void verifyOpenAlJniBoundary() {
        String opened = AxisRuntimeBridge.openAudio();
        if (!opened.contains("\"ok\":true") || !opened.contains("\"open\":true")) {
            throw new AssertionError("OpenAL JNI open call failed: " + opened);
        }
        String status = AxisRuntimeBridge.audioStatus();
        if (!status.contains("AXIS host-test OpenAL") || !status.contains("AXIS host-test audio device")) {
            throw new AssertionError("OpenAL JNI status is missing test backend details: " + status);
        }
        AxisRuntimeBridge.closeAudio();
        String closed = AxisRuntimeBridge.audioStatus();
        if (!closed.contains("\"open\":false")) {
            throw new AssertionError("OpenAL JNI close call did not close the context: " + closed);
        }
    }

    private static void verifyFailedExecReported() {
        String temp = System.getProperty("java.io.tmpdir");
        String javaHome = System.getProperty("java.home");
        String libraryPath = System.getProperty("java.library.path").split(File.pathSeparator)[0];
        String missingJava = temp + File.separator + "axis-missing-java-" + System.nanoTime();
        String log = temp + File.separator + "axis-failed-exec-" + System.nanoTime() + ".log";
        int result = AxisNativeEngine.spawnJvmProcess("", missingJava, javaHome, temp,
                libraryPath, log, "", new String[]{"-version"});
        if (result != -2) {
            throw new AssertionError("A child exec failure must return -ENOENT synchronously, got " + result);
        }
    }

    private static void verifyChildJvmInputIpc() {
        String temp = System.getProperty("java.io.tmpdir");
        String javaHome = System.getProperty("java.home");
        String javaBinary = javaHome + File.separator + "bin" + File.separator + "java";
        String classPath = System.getProperty("java.class.path");
        String libraryPath = System.getProperty("java.library.path").split(File.pathSeparator)[0];
        String socket = temp + File.separator + "axis-input-" + System.nanoTime() + ".sock";
        String log = temp + File.separator + "axis-input-child-" + System.nanoTime() + ".log";
        File java = new File(javaBinary);
        if (!java.isFile()) throw new AssertionError("Host Java executable not found: " + javaBinary);
        // The host-only process/IPC smoke test does not load an actual GL
        // implementation. This readable sentinel lets the strict resolver
        // select a deterministic backend while keeping device gameplay claims
        // separate from this process-lifecycle test.
        File rendererSentinel = new File(libraryPath, "libmobileglues.so");
        try (FileOutputStream output = new FileOutputStream(rendererSentinel)) {
            output.write("host-smoke-sentinel".getBytes(StandardCharsets.UTF_8));
        } catch (Exception exception) {
            throw new AssertionError("Unable to prepare host renderer sentinel", exception);
        }
        if (!AxisNativeEngine.startGameInputIpc(socket)) throw new AssertionError("Unable to start AXIS input IPC server");
        try {
            if (!AxisNativeEngine.attachGameHost("child-jvm-ipc-smoke")) throw new AssertionError("Unable to attach native input queue for child smoke test");
            String[] arguments = new String[]{"-cp", classPath,
                    "com.imzyyaxis.runtime.AxisInputIpcChildSmokeTest"};
            int pid = AxisNativeEngine.spawnJvmProcess("", javaBinary, javaHome, temp,
                    libraryPath, log, socket, arguments);
            if (pid <= 0) throw new AssertionError("Native child JVM spawn failed: " + pid);
            long connectionDeadline = System.currentTimeMillis() + 5000L;
            while (!AxisNativeEngine.isGameInputIpcConnected() && System.currentTimeMillis() < connectionDeadline) {
                try { Thread.sleep(10L); } catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new AssertionError(e); }
            }
            if (!AxisNativeEngine.isGameInputIpcConnected()) {
                AxisNativeEngine.signalJvmProcess(pid, true);
                int exit = AxisNativeEngine.waitJvmProcess(pid);
                throw new AssertionError("Child JVM did not connect to input IPC; exit=" + exit + ", log=" + readText(log));
            }
            String connectedStatus = AxisNativeEngine.getGameInputStatus().toString();
            if (!connectedStatus.contains("\"inputIpcListening\":true")
                    || !connectedStatus.contains("\"childIpcConnected\":true")
                    || !connectedStatus.contains("\"gameInputConnected\":true")) {
                throw new AssertionError("Child IPC connection was not reflected in runtime status: " + connectedStatus);
            }
            dispatch("keyDown", "W", 0, 0, 1.0F, 4);
            dispatch("mouseDown", "LEFT", 0, 0, 1.0F, 4);
            dispatch("mouseMove", "", 23, -7, 0.0F, 4);
            int exit = AxisNativeEngine.waitJvmProcess(pid);
            if (exit != 0) throw new AssertionError("Child JVM IPC test failed; exit=" + exit + ", log=" + readText(log));
            long disconnectDeadline = System.currentTimeMillis() + 3000L;
            while (AxisNativeEngine.isGameInputIpcConnected() && System.currentTimeMillis() < disconnectDeadline) {
                try { Thread.sleep(10L); }
                catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError("Interrupted while waiting for child IPC disconnect", exception);
                }
            }
            if (AxisNativeEngine.isGameInputIpcConnected()) {
                throw new AssertionError("Child IPC connection remained marked active after the child JVM disconnected");
            }
            String disconnectedStatus = AxisNativeEngine.getGameInputStatus().toString();
            if (!disconnectedStatus.contains("\"childIpcConnected\":false")
                    || !disconnectedStatus.contains("\"gameInputConnected\":false")) {
                throw new AssertionError("Child IPC disconnect was not reflected in runtime status: " + disconnectedStatus);
            }
        } finally {
            AxisNativeEngine.detachGameHost();
            AxisNativeEngine.stopGameInputIpc();
            if (rendererSentinel.exists() && !rendererSentinel.delete()) {
                rendererSentinel.deleteOnExit();
            }
        }
    }

    private static String readText(String path) {
        try {
            byte[] bytes = java.nio.file.Files.readAllBytes(new File(path).toPath());
            return new String(bytes, java.nio.charset.StandardCharsets.UTF_8);
        } catch (Exception ignored) { return "<no child log>"; }
    }

    private static void dispatch(String type, String code, int x, int y, float value, int pointerId) {
        JSONObject result = AxisNativeEngine.dispatchGameInput(type, code, x, y, value, pointerId);
        if (!result.optBoolean("ok")) {
            throw new AssertionError("Native event rejected: " + result);
        }
    }
}
