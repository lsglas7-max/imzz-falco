package org.lwjgl.glfw;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ClipDescription;
import android.content.Intent;
import android.net.Uri;

import androidx.annotation.Keep;

import java.lang.ref.WeakReference;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Android-side callback endpoint expected by Amethyst/Pojav's libpojavexec.
 * This class is loaded by AXIS' Android class loader. The patched LWJGL jar
 * contains its own game-side org.lwjgl.glfw.CallbackBridge in the embedded JVM.
 */
@Keep
public final class CallbackBridge {
    public static final int CLIPBOARD_COPY = 2000;
    public static final int CLIPBOARD_PASTE = 2001;
    public static final int CLIPBOARD_OPEN = 2002;

    private static final int GLFW_KEY_CAPS_LOCK = 280;
    private static final int GLFW_KEY_NUM_LOCK = 282;
    private static final int GLFW_KEY_LEFT_SHIFT = 340;
    private static final int GLFW_KEY_RIGHT_SHIFT = 344;
    private static final int GLFW_KEY_LEFT_CONTROL = 341;
    private static final int GLFW_KEY_RIGHT_CONTROL = 345;
    private static final int GLFW_KEY_LEFT_ALT = 342;
    private static final int GLFW_KEY_RIGHT_ALT = 346;
    private static final int GLFW_KEY_LEFT_SUPER = 343;
    private static final int GLFW_KEY_RIGHT_SUPER = 347;

    private static final int GLFW_MOD_SHIFT = 0x0001;
    private static final int GLFW_MOD_CONTROL = 0x0002;
    private static final int GLFW_MOD_ALT = 0x0004;
    private static final int GLFW_MOD_SUPER = 0x0008;
    private static final int GLFW_MOD_CAPS_LOCK = 0x0010;
    private static final int GLFW_MOD_NUM_LOCK = 0x0020;

    private static volatile WeakReference<Activity> activityRef = new WeakReference<>(null);
    private static final Set<Integer> pressedKeys = ConcurrentHashMap.newKeySet();
    private static final Set<Integer> pressedButtons = ConcurrentHashMap.newKeySet();
    private static volatile boolean grabbed;
    private static volatile boolean nativeAvailable;
    private static volatile Throwable loadFailure;

    public static final ByteBuffer sGamepadButtonBuffer;
    public static final FloatBuffer sGamepadAxisBuffer;
    public static volatile boolean sGamepadDirectInput;

    static {
        ByteBuffer buttons = null;
        FloatBuffer axes = null;
        try {
            System.loadLibrary("pojavexec");
            // Upstream GLFW queues Android input until the game-side event pump drains it.
            nativeSetUseInputStackQueue(true);
            buttons = nativeCreateGamepadButtonBuffer();
            ByteBuffer axisBytes = nativeCreateGamepadAxisBuffer();
            axes = axisBytes == null ? null : axisBytes.order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer();
            nativeAvailable = true;
        } catch (Throwable failure) {
            loadFailure = failure;
            nativeAvailable = false;
        }
        sGamepadButtonBuffer = buttons;
        sGamepadAxisBuffer = axes;
    }

    private CallbackBridge() { }

    public static void ensureLoaded() {
        if (!nativeAvailable) {
            throw new IllegalStateException("Amethyst/Pojav Android GLFW bridge is unavailable.", loadFailure);
        }
    }

    public static boolean isLoaded() { return nativeAvailable; }

    public static void attach(Activity activity) {
        if (activity != null) activityRef = new WeakReference<>(activity);
    }

    public static void detach(Activity activity) {
        Activity current = activityRef.get();
        if (current == activity) activityRef = new WeakReference<>(null);
        releaseAllInputs();
    }

    public static void sendKey(int key, int scancode, boolean down) {
        if (!nativeAvailable || key < 0) return;
        if (down) pressedKeys.add(key); else pressedKeys.remove(key);
        nativeSendKey(key, scancode, down ? 1 : 0, currentModifiers());
    }

    public static void sendCodePoint(int codePoint) {
        if (!nativeAvailable || !Character.isValidCodePoint(codePoint)) return;
        char[] chars = Character.toChars(codePoint);
        int modifiers = currentModifiers();
        for (char value : chars) {
            nativeSendCharMods(value, modifiers);
            nativeSendChar(value);
        }
    }

    public static void sendCursorPos(float x, float y) {
        if (nativeAvailable && Float.isFinite(x) && Float.isFinite(y)) nativeSendCursorPos(x, y);
    }

    public static void sendMouseButton(int button, boolean down) {
        if (!nativeAvailable || button < 0 || button > 7) return;
        if (down) pressedButtons.add(button); else pressedButtons.remove(button);
        nativeSendMouseButton(button, down ? 1 : 0, currentModifiers());
    }

    public static void sendScroll(double x, double y) {
        if (nativeAvailable && Double.isFinite(x) && Double.isFinite(y)) nativeSendScroll(x, y);
    }

    public static void sendScreenSize(int width, int height) {
        if (nativeAvailable && width > 0 && height > 0) nativeSendScreenSize(width, height);
    }

    public static void releaseAllInputs() {
        if (!nativeAvailable) {
            pressedKeys.clear();
            pressedButtons.clear();
            return;
        }
        for (Integer key : pressedKeys.toArray(new Integer[0])) sendKey(key, 0, false);
        for (Integer button : pressedButtons.toArray(new Integer[0])) sendMouseButton(button, false);
    }

    public static boolean isGrabbing() { return grabbed; }

    private static int currentModifiers() {
        int modifiers = 0;
        if (pressedKeys.contains(GLFW_KEY_LEFT_SHIFT) || pressedKeys.contains(GLFW_KEY_RIGHT_SHIFT)) modifiers |= GLFW_MOD_SHIFT;
        if (pressedKeys.contains(GLFW_KEY_LEFT_CONTROL) || pressedKeys.contains(GLFW_KEY_RIGHT_CONTROL)) modifiers |= GLFW_MOD_CONTROL;
        if (pressedKeys.contains(GLFW_KEY_LEFT_ALT) || pressedKeys.contains(GLFW_KEY_RIGHT_ALT)) modifiers |= GLFW_MOD_ALT;
        if (pressedKeys.contains(GLFW_KEY_LEFT_SUPER) || pressedKeys.contains(GLFW_KEY_RIGHT_SUPER)) modifiers |= GLFW_MOD_SUPER;
        if (pressedKeys.contains(GLFW_KEY_CAPS_LOCK)) modifiers |= GLFW_MOD_CAPS_LOCK;
        if (pressedKeys.contains(GLFW_KEY_NUM_LOCK)) modifiers |= GLFW_MOD_NUM_LOCK;
        return modifiers;
    }

    /** Called from libpojavexec on the Android VM. Keep the exact JNI signature. */
    @Keep
    public static String accessAndroidClipboard(int type, String copy) {
        Activity activity = activityRef.get();
        if (activity == null) return type == CLIPBOARD_PASTE ? "" : null;
        try {
            ClipboardManager clipboard = (ClipboardManager) activity.getSystemService(Activity.CLIPBOARD_SERVICE);
            if (clipboard == null) return type == CLIPBOARD_PASTE ? "" : null;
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
            if (type == CLIPBOARD_OPEN && copy != null && !copy.trim().isEmpty()) {
                Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(copy));
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                activity.startActivity(intent);
            }
        } catch (Throwable ignored) { }
        return null;
    }

    /** Called by libpojavexec when GLFW changes cursor capture state. */
    @Keep
    public static void onGrabStateChanged(boolean value) { grabbed = value; }

    /** Android gamepad hook is optional; AXIS touch and physical input remain available. */
    @Keep
    public static void onDirectInputEnable() { sGamepadDirectInput = true; }

    @Keep
    public static float getAndroidDPI() {
        Activity activity = activityRef.get();
        if (activity == null) return 160.0f;
        try { return activity.getResources().getDisplayMetrics().densityDpi; }
        catch (Throwable ignored) { return 160.0f; }
    }

    @Keep
    public static boolean notifyLauncher(int type, int[] action) { return false; }

    // Registered by libpojavexec::JNI_OnLoad on the Android-side class.
    public static native void nativeSetUseInputStackQueue(boolean enabled);
    private static native boolean nativeSendChar(char codePoint);
    private static native boolean nativeSendCharMods(char codePoint, int modifiers);
    private static native void nativeSendKey(int key, int scancode, int action, int modifiers);
    private static native void nativeSendCursorPos(float x, float y);
    private static native void nativeSendMouseButton(int button, int action, int modifiers);
    private static native void nativeSendScroll(double x, double y);
    private static native void nativeSendScreenSize(int width, int height);
    public static native void nativeSetWindowAttrib(int attrib, int value);
    private static native ByteBuffer nativeCreateGamepadButtonBuffer();
    private static native ByteBuffer nativeCreateGamepadAxisBuffer();
}
