package com.imzyyaxis.runtime;

/** Child-JVM bridge to the AXIS Android process through a private Unix socket. */
public final class AxisRuntimeBridge {
    private static final String INPUT_SOCKET_ENV = "AXIS_INPUT_SOCKET";
    private static volatile boolean libraryLoaded;

    private AxisRuntimeBridge() { }

    public static synchronized boolean connectInputFromEnvironment() {
        String path = System.getenv(INPUT_SOCKET_ENV);
        if (path == null || path.length() == 0) return false;
        return connectInput(path);
    }

    public static synchronized boolean connectInput(String socketPath) {
        if (socketPath == null || socketPath.length() == 0) return false;
        try {
            ensureNativeLibrary();
            return nativeConnectInput(socketPath);
        } catch (UnsatisfiedLinkError error) {
            System.err.println("AXIS input bridge unavailable: " + error.getMessage());
            return false;
        }
    }

    public static String[] pollInputEvent() {
        ensureNativeLibrary();
        return nativePollInput();
    }

    public static boolean isInputConnected() {
        if (!libraryLoaded) return false;
        return nativeInputConnected();
    }

    public static synchronized void disconnectInput() {
        if (libraryLoaded) nativeDisconnectInput();
    }

    /** Opens an OpenAL Soft device/context in this child JVM process. */
    public static synchronized String openAudio() {
        try {
            ensureNativeLibrary();
            return nativeOpenAudio();
        } catch (Throwable error) {
            return "{\"ok\":false,\"error\":\"audio_library_unavailable\",\"message\":\"" + escapeJson(error.getMessage()) + "\"}";
        }
    }

    public static synchronized String audioStatus() {
        try {
            ensureNativeLibrary();
            return nativeAudioStatus();
        } catch (Throwable error) {
            return "{\"ok\":false,\"error\":\"audio_status_unavailable\"}";
        }
    }

    public static synchronized void closeAudio() {
        if (libraryLoaded) nativeCloseAudio();
    }

    private static String escapeJson(String value) {
        if (value == null) return "";
        return value.replace("\\", "\\\\").replace("\"", "\\\"")
                .replace("\r", " ").replace("\n", " ");
    }

    public static AxisLwjglEventConsumer createLwjglConsumer() {
        if (!isInputConnected() && !connectInputFromEnvironment()) {
            throw new IllegalStateException("AXIS_INPUT_SOCKET is missing or the launcher input host is not available.");
        }
        return new AxisLwjglEventConsumer(new AxisLwjglEventConsumer.InputSource() {
            @Override
            public String[] poll() {
                return pollInputEvent();
            }
        });
    }

    private static synchronized void ensureNativeLibrary() {
        if (libraryLoaded) return;
        String absoluteLibrary = System.getenv("AXIS_NATIVE_LIBRARY");
        if (absoluteLibrary != null && absoluteLibrary.length() > 0) {
            java.io.File candidate = new java.io.File(absoluteLibrary);
            if (candidate.isFile() && candidate.canRead()) {
                System.load(candidate.getAbsolutePath());
                libraryLoaded = true;
                return;
            }
        }
        System.loadLibrary("axisengine");
        libraryLoaded = true;
    }

    private static native boolean nativeConnectInput(String socketPath);
    private static native String[] nativePollInput();
    private static native void nativeDisconnectInput();
    private static native boolean nativeInputConnected();
    private static native String nativeOpenAudio();
    private static native String nativeAudioStatus();
    private static native void nativeCloseAudio();
}
