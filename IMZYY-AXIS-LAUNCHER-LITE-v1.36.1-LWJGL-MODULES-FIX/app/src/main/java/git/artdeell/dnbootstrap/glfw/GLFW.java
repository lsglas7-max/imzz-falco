package git.artdeell.dnbootstrap.glfw;

import android.view.Surface;

import java.nio.ByteBuffer;

/**
 * Java/JNI surface and input contract for AXIS's pinned Android GLFW fork.
 * This is AXIS's Android Surface/input adapter around the pinned GLFW Android
 * platform library. Minecraft's org.lwjgl.glfw JNI module is packaged separately;
 * successful loading of this adapter does not itself prove LWJGL initialized.
 */
public final class GLFW {
    public interface Callbacks {
        default void onInit() { }
        default void onGrabState(boolean grabbed) { }
        default void onCursorPosition(double x, double y) { }
        default GLFWCursor onLoadCursor(ByteBuffer pixels, int width, int height,
                                        int hotspotX, int hotspotY) {
            return new GLFWCursor(pixels, width, height, hotspotX, hotspotY);
        }
        default void onUseCursor(GLFWCursor cursor) { }
        default String getClipboardString() { return ""; }
        default void setClipboardString(String value) { }
        default void enableDirectGamepad(ByteBuffer buttons, ByteBuffer axes) { }
    }

    private static volatile boolean loaded;
    private static volatile Callbacks callbacks;

    private GLFW() {
    }

    public static synchronized boolean load() {
        if (loaded) {
            return true;
        }
        try {
            System.loadLibrary("axis_mojo_glfw");
            initialize();
            loaded = true;
            return true;
        } catch (UnsatisfiedLinkError error) {
            loaded = false;
            return false;
        }
    }

    public static boolean isLoaded() {
        return loaded;
    }

    public static void setCallbacks(Callbacks nextCallbacks) {
        callbacks = nextCallbacks;
    }

    private static void receiveInit() {
        Callbacks current = callbacks;
        if (current != null) current.onInit();
    }

    private static void receiveGrabState(boolean grabbed) {
        Callbacks current = callbacks;
        if (current != null) current.onGrabState(grabbed);
    }

    private static void receiveCursorPos(double x, double y) {
        Callbacks current = callbacks;
        if (current != null) current.onCursorPosition(x, y);
    }

    private static GLFWCursor loadCursor(ByteBuffer pixels, int width, int height,
                                         int hotspotX, int hotspotY) {
        Callbacks current = callbacks;
        return current == null
                ? new GLFWCursor(pixels, width, height, hotspotX, hotspotY)
                : current.onLoadCursor(pixels, width, height, hotspotX, hotspotY);
    }

    private static void useCursor(GLFWCursor cursor) {
        Callbacks current = callbacks;
        if (current != null) current.onUseCursor(cursor);
    }

    private static String getClipboardString() {
        Callbacks current = callbacks;
        String value = current == null ? "" : current.getClipboardString();
        return value == null ? "" : value;
    }

    private static void setClipboardString(String value) {
        Callbacks current = callbacks;
        if (current != null) current.setClipboardString(value == null ? "" : value);
    }

    private static void enableDirectGamepad(ByteBuffer buttons, ByteBuffer axes) {
        Callbacks current = callbacks;
        if (current != null) current.enableDirectGamepad(buttons, axes);
    }

    public static native void initialize();
    public static native void nativeSurfaceCreated(Surface surface);
    public static native void nativeSurfaceUpdated();
    public static native void nativeSurfaceDestroyed();
    public static native void sendMousePosition0(double x, double y);
    public static native void sendKeyEvent(int glfwKey, int state, int modifiers);
    public static native boolean sendRawKeyEvent(int androidKey, int state, int modifiers, char codePoint);
    public static native void sendMouseEvent(int glfwButton, int state, int modifiers);
    public static native void sendBulkUnicodeEvent(String text, int modifiers);
    public static native void sendScrollEvent(double xOffset, double yOffset);
    public static native void nativeSetWindowAttribs(int attribute, boolean value);
    public static native void nativeNotifyGamepadConnected();
}
