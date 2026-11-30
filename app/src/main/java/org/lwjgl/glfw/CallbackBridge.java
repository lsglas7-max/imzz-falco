package org.lwjgl.glfw;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.util.DisplayMetrics;

import java.lang.ref.WeakReference;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

/**
 * Minimal Android-side ABI companion for Amethyst's pinned LWJGL 3.3.3 GLFW stub.
 * The JRE-side CallbackBridge lives in the embedded OpenJDK VM; this class lives
 * in Android ART. libpojavexec connects the two VMs through JNI_OnLoad.
 */
public final class CallbackBridge {
    public static final int CLIPBOARD_COPY = 2000;
    public static final int CLIPBOARD_PASTE = 2001;
    public static final int CLIPBOARD_OPEN = 2002;

    private static volatile WeakReference<Activity> activityReference = new WeakReference<>(null);
    private static volatile boolean nativeLoaded;
    private static volatile boolean grabbing;
    private static volatile boolean directInputEnabled;
    private static volatile int modifiers;

    public static final ByteBuffer sGamepadButtonBuffer;
    public static final FloatBuffer sGamepadAxisBuffer;

    static {
        ByteBuffer buttons = null;
        FloatBuffer axes = null;
        try {
            System.loadLibrary("pojavexec");
            buttons = nativeCreateGamepadButtonBuffer();
            ByteBuffer axisBytes = nativeCreateGamepadAxisBuffer();
            if (axisBytes != null) axes = axisBytes.order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer();
            nativeLoaded = buttons != null && axes != null;
        } catch (Throwable error) {
            nativeLoaded = false;
            throw new ExceptionInInitializerError(error);
        }
        sGamepadButtonBuffer = buttons;
        sGamepadAxisBuffer = axes;
    }

    private CallbackBridge() { }

    public static void bindActivity(Activity activity) {
        activityReference = new WeakReference<>(activity);
    }

    public static void unbindActivity(Activity activity) {
        Activity current = activityReference.get();
        if (current == activity) activityReference = new WeakReference<>(null);
    }

    public static void ensureLoaded() {
        if (!nativeLoaded) throw new IllegalStateException("Amethyst PojavExec JNI bridge is not initialized.");
    }

    public static boolean isNativeReady() { return nativeLoaded; }
    public static boolean isGrabbing() { return grabbing; }
    public static boolean isDirectInputEnabled() { return directInputEnabled; }

    /** JNI callback invoked by libpojavexec in the Android ART VM. */
    @SuppressWarnings("unused")
    public static String accessAndroidClipboard(int type, String copy) {
        Activity activity = activityReference.get();
        if (activity == null) return type == CLIPBOARD_PASTE ? "" : null;
        ClipboardManager clipboard = (ClipboardManager) activity.getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard == null) return type == CLIPBOARD_PASTE ? "" : null;
        try {
            if (type == CLIPBOARD_COPY) {
                clipboard.setPrimaryClip(ClipData.newPlainText("Minecraft", copy == null ? "" : copy));
                return null;
            }
            if (type == CLIPBOARD_PASTE) {
                if (!clipboard.hasPrimaryClip()) return "";
                ClipDescription description = clipboard.getPrimaryClipDescription();
                if (description == null || !description.hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN)) return "";
                ClipData data = clipboard.getPrimaryClip();
                if (data == null || data.getItemCount() == 0 || data.getItemAt(0).getText() == null) return "";
                return data.getItemAt(0).getText().toString();
            }
            if (type == CLIPBOARD_OPEN && copy != null) {
                Uri uri = Uri.parse(copy);
                String scheme = uri.getScheme();
                if ("https".equalsIgnoreCase(scheme) || "http".equalsIgnoreCase(scheme)) {
                    activity.runOnUiThread(() -> {
                        try {
                            Intent intent = new Intent(Intent.ACTION_VIEW, uri);
                            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                            activity.startActivity(intent);
                        } catch (Exception ignored) { }
                    });
                }
            }
        } catch (RuntimeException ignored) { }
        return null;
    }

    /** JNI callback invoked when Minecraft grabs/releases the pointer. */
    @SuppressWarnings("unused")
    public static void onGrabStateChanged(boolean value) { grabbing = value; }

    /** JNI callback used by the upstream GLFW stub when direct gamepad input is requested. */
    @SuppressWarnings("unused")
    public static void onDirectInputEnable() { directInputEnabled = true; }

    /** JNI callback used by GLFW content-scale queries. */
    @SuppressWarnings("unused")
    public static float getAndroidDPI() {
        Activity activity = activityReference.get();
        if (activity == null) return 1.0f;
        DisplayMetrics metrics = activity.getResources().getDisplayMetrics();
        return metrics == null ? 1.0f : Math.max(0.5f, metrics.density);
    }

    /** SDL-specific notifications are deliberately not claimed by AXIS. */
    @SuppressWarnings("unused")
    public static boolean notifyLauncher(int type, int[] action) { return false; }

    public static void sendUpdateWindowSize(int width, int height) {
        ensureLoaded();
        if (width > 0 && height > 0) nativeSendScreenSize(width, height);
    }

    public static void sendKey(int key, int scanCode, int action) {
        ensureLoaded();
        updateModifiers(key, action != 0);
        nativeSendKey(key, scanCode, action, modifiers);
    }

    public static void sendTextCodePoint(int codePoint) {
        ensureLoaded();
        if (!Character.isValidCodePoint(codePoint)) return;
        for (char character : Character.toChars(codePoint)) {
            if (!Character.isISOControl(character)) {
                nativeSendCharMods(character, modifiers);
                nativeSendChar(character);
            }
        }
    }

    public static void sendMouseButton(int button, int action) {
        ensureLoaded();
        nativeSendMouseButton(button, action, modifiers);
    }

    public static void sendCursorPos(float x, float y) {
        ensureLoaded();
        nativeSendCursorPos(x, y);
    }

    public static void sendScroll(double x, double y) {
        ensureLoaded();
        nativeSendScroll(x, y);
    }

    public static void releaseModifiers() {
        ensureLoaded();
        int[] keys = {340, 344, 341, 345, 342, 346, 343, 347};
        for (int key : keys) sendKey(key, 0, 0);
    }

    private static void updateModifiers(int key, boolean down) {
        int bit = 0;
        switch (key) {
            case 340: case 344: bit = 0x0001; break; // SHIFT
            case 341: case 345: bit = 0x0002; break; // CONTROL
            case 342: case 346: bit = 0x0004; break; // ALT
            case 343: case 347: bit = 0x0008; break; // SUPER
            case 280: bit = 0x0010; break; // CAPS LOCK
            case 282: bit = 0x0020; break; // NUM LOCK
            default: return;
        }
        if (down) modifiers |= bit;
        else modifiers &= ~bit;
    }

    public static native void nativeSetWindowAttrib(int attribute, int value);
    private static native void nativeSetUseInputStackQueue(boolean useInputStackQueue);
    private static native boolean nativeSendChar(char codePoint);
    private static native boolean nativeSendCharMods(char codePoint, int mods);
    private static native void nativeSendKey(int key, int scanCode, int action, int mods);
    private static native void nativeSendCursorPos(float x, float y);
    private static native void nativeSendMouseButton(int button, int action, int mods);
    private static native void nativeSendScroll(double xOffset, double yOffset);
    private static native void nativeSendScreenSize(int width, int height);
    private static native ByteBuffer nativeCreateGamepadButtonBuffer();
    private static native ByteBuffer nativeCreateGamepadAxisBuffer();
}
