package com.imzyyaxis.launcher;

import android.app.Activity;
import android.graphics.Color;
import android.opengl.GLES20;
import android.os.Bundle;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.TextView;

import com.imzyyaxis.runtime.AxisRuntimeBridge;

import org.json.JSONObject;

import java.io.File;
import java.util.concurrent.locks.LockSupport;

/** Android EGL diagnostic surface with AXIS multi-touch controls routed into the game-input IPC queue. */
public final class AxisGameSurfaceActivity extends Activity implements SurfaceHolder.Callback {
    public static final String EXTRA_RENDERER_ID = "axis.renderer.id";
    private SurfaceView surfaceView;
    private AxisTouchControlsView touchControlsView;
    private TextView statusView;
    private EditText keyboardProxy;
    private volatile boolean renderRequested;
    private volatile boolean surfaceReady;
    private volatile int width;
    private volatile int height;
    private Thread renderThread;
    private float previousMouseX;
    private float previousMouseY;
    private boolean mousePositionKnown;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(Color.rgb(6, 8, 14));
        getWindow().setNavigationBarColor(Color.rgb(6, 8, 14));
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.rgb(6, 8, 14));
        surfaceView = new SurfaceView(this);
        surfaceView.getHolder().addCallback(this);
        surfaceView.setFocusableInTouchMode(true);
        root.addView(surfaceView, new FrameLayout.LayoutParams(-1, -1));
        touchControlsView = new AxisTouchControlsView(this);
        root.addView(touchControlsView, new FrameLayout.LayoutParams(-1, -1));
        statusView = new TextView(this);
        statusView.setTextColor(Color.WHITE);
        statusView.setTextSize(13f);
        statusView.setGravity(Gravity.CENTER);
        statusView.setPadding(24, 18, 24, 18);
        statusView.setBackgroundColor(0xB0000000);
        statusView.setText("AXIS EGL diagnostic surface. Touch controls below send test events to the AXIS input IPC bridge; this is not the Minecraft game window.");
        FrameLayout.LayoutParams statusParams = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        root.addView(statusView, statusParams);

        keyboardProxy = new EditText(this);
        keyboardProxy.setSingleLine(true);
        keyboardProxy.setTextSize(1f);
        keyboardProxy.setTextColor(Color.TRANSPARENT);
        keyboardProxy.setBackgroundColor(Color.TRANSPARENT);
        keyboardProxy.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        keyboardProxy.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        keyboardProxy.setAlpha(0.01f);
        keyboardProxy.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) {
                if (count <= 0) return;
                int end = Math.min(text.length(), start + count);
                for (int index = start; index < end;) {
                    int codePoint = Character.codePointAt(text, index);
                    dispatchInput("charInput", "", codePoint, 0, 0.0f, 0);
                    index += Character.charCount(codePoint);
                }
                keyboardProxy.post(() -> keyboardProxy.setText(""));
            }
            @Override public void afterTextChanged(Editable editable) { }
        });
        keyboardProxy.setOnEditorActionListener((view, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                InputMethodManager manager = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
                if (manager != null) manager.hideSoftInputFromWindow(keyboardProxy.getWindowToken(), 0);
                return true;
            }
            return false;
        });
        FrameLayout.LayoutParams keyboardProxyParams = new FrameLayout.LayoutParams(1, 1, Gravity.TOP | Gravity.START);
        root.addView(keyboardProxy, keyboardProxyParams);

        TextView keyboardButton = new TextView(this);
        keyboardButton.setText("TEXT INPUT");
        keyboardButton.setTextColor(Color.WHITE);
        keyboardButton.setTextSize(11f);
        keyboardButton.setPadding(18, 12, 18, 12);
        keyboardButton.setBackgroundColor(0xB0202530);
        keyboardButton.setOnClickListener(view -> showVirtualKeyboard());
        FrameLayout.LayoutParams keyboardButtonParams = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
        keyboardButtonParams.setMargins(0, 18, 18, 0);
        root.addView(keyboardButton, keyboardButtonParams);
        setContentView(root);
    }

    private void showVirtualKeyboard() {
        if (keyboardProxy == null) return;
        keyboardProxy.requestFocus();
        InputMethodManager manager = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (manager != null) manager.showSoftInput(keyboardProxy, InputMethodManager.SHOW_IMPLICIT);
    }

    @Override public void surfaceCreated(SurfaceHolder holder) {
        surfaceReady = true;
        startRenderThread(holder);
    }

    @Override public void surfaceChanged(SurfaceHolder holder, int format, int surfaceWidth, int surfaceHeight) {
        width = Math.max(1, surfaceWidth);
        height = Math.max(1, surfaceHeight);
        dispatchInput("windowSize", "", width, height, 0.0f, 0);
    }

    @Override public void surfaceDestroyed(SurfaceHolder holder) {
        surfaceReady = false;
        stopRenderThread();
    }

    @Override protected void onResume() {
        super.onResume();
        if (surfaceReady && surfaceView != null && surfaceView.getHolder().getSurface().isValid()) {
            startRenderThread(surfaceView.getHolder());
        }
    }

    @Override protected void onPause() {
        if (touchControlsView != null) touchControlsView.releaseAllInputs();
        AxisNativeEngine.releaseAllGameInput();
        renderRequested = false;
        stopRenderThread();
        super.onPause();
    }

    @Override protected void onDestroy() {
        if (touchControlsView != null) touchControlsView.releaseAllInputs();
        AxisNativeEngine.releaseAllGameInput();
        stopRenderThread();
        super.onDestroy();
    }

    private synchronized void startRenderThread(SurfaceHolder holder) {
        if (renderThread != null && renderThread.isAlive()) return;
        renderRequested = true;
        renderThread = new Thread(() -> renderLoop(holder), "AXIS-EGL-Render");
        renderThread.setDaemon(true);
        renderThread.start();
    }

    private synchronized void stopRenderThread() {
        renderRequested = false;
        Thread current = renderThread;
        if (current != null && current != Thread.currentThread()) {
            current.interrupt();
            try { current.join(2500L); }
            catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
        }
        if (current == null || !current.isAlive()) renderThread = null;
    }

    @Override protected void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        dispatchInput("windowFocus", "", 0, 0, hasFocus ? 1.0f : 0.0f, 0);
        if (!hasFocus) {
            if (touchControlsView != null) touchControlsView.releaseAllInputs();
            AxisNativeEngine.releaseAllGameInput();
        }
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        String code = glfwKeyName(event.getKeyCode());
        if (code == null) return super.dispatchKeyEvent(event);
        String type = event.getAction() == KeyEvent.ACTION_UP ? "keyUp" : "keyDown";
        if (event.getAction() != KeyEvent.ACTION_DOWN && event.getAction() != KeyEvent.ACTION_UP) {
            return super.dispatchKeyEvent(event);
        }
        dispatchInput(type, code, 0, 0, 0.0f, event.getDeviceId());
        if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
            int character = event.getUnicodeChar();
            if (character > 0 && Character.isValidCodePoint(character)) {
                dispatchInput("charInput", "", character, 0, 0.0f, event.getDeviceId());
            }
        }
        return true;
    }

    @Override public boolean onGenericMotionEvent(MotionEvent event) {
        if ((event.getSource() & InputDevice.SOURCE_MOUSE) != InputDevice.SOURCE_MOUSE) {
            return super.onGenericMotionEvent(event);
        }
        if (event.getAction() == MotionEvent.ACTION_HOVER_MOVE
                || event.getAction() == MotionEvent.ACTION_MOVE) {
            float currentX = event.getX();
            float currentY = event.getY();
            if (mousePositionKnown) {
                dispatchInput("mouseMove", "", Math.round(currentX - previousMouseX),
                        Math.round(currentY - previousMouseY), 0.0f, event.getDeviceId());
            }
            previousMouseX = currentX;
            previousMouseY = currentY;
            mousePositionKnown = true;
            return true;
        }
        if (event.getAction() == MotionEvent.ACTION_BUTTON_PRESS
                || event.getAction() == MotionEvent.ACTION_BUTTON_RELEASE) {
            String button = mouseButtonName(event.getActionButton());
            if (button != null) {
                dispatchInput(event.getAction() == MotionEvent.ACTION_BUTTON_PRESS ? "mouseDown" : "mouseUp",
                        button, 0, 0, 0.0f, event.getDeviceId());
                return true;
            }
        }
        if (event.getAction() == MotionEvent.ACTION_SCROLL) {
            float vertical = event.getAxisValue(MotionEvent.AXIS_VSCROLL);
            float horizontal = event.getAxisValue(MotionEvent.AXIS_HSCROLL);
            if (vertical != 0.0f) dispatchInput("mouseScroll", vertical > 0 ? "UP" : "DOWN",
                    0, 0, vertical, event.getDeviceId());
            if (horizontal != 0.0f) dispatchInput("mouseScroll", horizontal > 0 ? "RIGHT" : "LEFT",
                    0, 0, horizontal, event.getDeviceId());
            return true;
        }
        return super.onGenericMotionEvent(event);
    }

    private void dispatchInput(String type, String code, int x, int y, float value, int pointerId) {
        AxisNativeEngine.dispatchGameInput(type, code, x, y, value, pointerId);
    }

    private static String mouseButtonName(int actionButton) {
        switch (actionButton) {
            case MotionEvent.BUTTON_PRIMARY: return "LEFT";
            case MotionEvent.BUTTON_SECONDARY: return "RIGHT";
            case MotionEvent.BUTTON_TERTIARY: return "MIDDLE";
            case MotionEvent.BUTTON_BACK: return "MOUSE4";
            case MotionEvent.BUTTON_FORWARD: return "MOUSE5";
            default: return null;
        }
    }

    private static String glfwKeyName(int keyCode) {
        String name = KeyEvent.keyCodeToString(keyCode);
        if (name == null || !name.startsWith("KEYCODE_")) return null;
        name = name.substring("KEYCODE_".length());
        switch (name) {
            case "DPAD_UP": return "UP";
            case "DPAD_DOWN": return "DOWN";
            case "DPAD_LEFT": return "LEFT";
            case "DPAD_RIGHT": return "RIGHT";
            case "SHIFT_LEFT": return "LEFT_SHIFT";
            case "SHIFT_RIGHT": return "RIGHT_SHIFT";
            case "CTRL_LEFT": return "LEFT_CONTROL";
            case "CTRL_RIGHT": return "RIGHT_CONTROL";
            case "ALT_LEFT": return "LEFT_ALT";
            case "ALT_RIGHT": return "RIGHT_ALT";
            case "META_LEFT": return "LEFT_SUPER";
            case "META_RIGHT": return "RIGHT_SUPER";
            case "DEL": return "BACKSPACE";
            case "FORWARD_DEL": return "DELETE";
            case "ESCAPE": return "ESC";
            case "BACK": return "ESC";
            case "PAGE_UP": return "PAGE_UP";
            case "PAGE_DOWN": return "PAGE_DOWN";
            case "NUMPAD_ENTER": return "KP_ENTER";
            case "NUMPAD_ADD": return "KP_ADD";
            case "NUMPAD_SUBTRACT": return "KP_SUBTRACT";
            case "NUMPAD_MULTIPLY": return "KP_MULTIPLY";
            case "NUMPAD_DIVIDE": return "KP_DIVIDE";
            case "NUMPAD_DOT": return "KP_DECIMAL";
            default: return name;
        }
    }

    private void renderLoop(SurfaceHolder holder) {
        AxisEglContextHost egl = new AxisEglContextHost();
        AxisNativeRendererEngine renderer = new AxisNativeRendererEngine();
        String rendererId = getIntent().getStringExtra(EXTRA_RENDERER_ID);
        if (rendererId == null || !rendererId.matches("[a-z0-9_-]{1,24}")) rendererId = "mobileglues";
        String status = "";
        boolean audioOpened = false;
        try {
            org.json.JSONObject audio = new org.json.JSONObject(AxisRuntimeBridge.openAudio());
            audioOpened = audio.optBoolean("open", false);
            String audioStatus = audioOpened
                    ? "OpenAL READY · " + audio.optString("device", "Android audio")
                    : "OpenAL unavailable · " + audio.optString("message", audio.optString("error", "device not opened"));
            int requestedGles = 3;
            JSONObject eglResult = egl.open(holder.getSurface(), requestedGles);
            if (!eglResult.optBoolean("ok", false)) {
                status = "EGL initialization failed: " + eglResult.optString("message", "unknown error");
                showStatus(status);
                return;
            }
            boolean swapIntervalApplied = egl.setSwapInterval(1);
            File moduleRoot = new File(new File(getFilesDir(), "axis"), "renderer-modules").getCanonicalFile();
            File module = new File(new File(moduleRoot, rendererId), "libaxis_renderer.so").getCanonicalFile();
            boolean insideModuleRoot = module.getPath().startsWith(moduleRoot.getPath() + File.separator);
            if (insideModuleRoot && module.isFile()) {
                JSONObject rendererResult = renderer.open(module.getAbsolutePath(), rendererId, egl,
                        Math.max(1, width), Math.max(1, height));
                if (!rendererResult.optBoolean("ok", false)) {
                    status = "EGL READY · adapter rejected: " + rendererResult.optString("message", "unknown error");
                } else {
                    status = "EGL READY · " + rendererResult.optString("displayName", rendererId) + " adapter active";
                }
            } else {
                status = "EGL READY · GLES" + egl.glesMajor()
                        + " · no AXIS adapter installed for '" + rendererId
                        + "' (diagnostic surface only; not the Minecraft game window)";
            }
            showStatus(status + "\n" + audioStatus + "\nEGL swap interval 1: " + (swapIntervalApplied ? "applied" : "unsupported by driver"));
            long previous = System.nanoTime();
            while (renderRequested && surfaceReady && holder.getSurface().isValid()) {
                if (!egl.makeCurrent()) throw new IllegalStateException("EGL context could not be made current.");
                int frameWidth = Math.max(1, width);
                int frameHeight = Math.max(1, height);
                if (renderer.isOpen()) {
                    renderer.resize(frameWidth, frameHeight);
                    if (!renderer.renderFrame(System.nanoTime())) {
                        throw new IllegalStateException("Renderer adapter render_frame callback failed.");
                    }
                } else {
                    GLES20.glViewport(0, 0, frameWidth, frameHeight);
                    GLES20.glClearColor(0.025f, 0.035f, 0.065f, 1.0f);
                    GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT | GLES20.GL_DEPTH_BUFFER_BIT);
                }
                if (!egl.swapBuffers()) throw new IllegalStateException("eglSwapBuffers failed.");
                long now = System.nanoTime();
                long spent = now - previous;
                previous = now;
                // eglSwapBuffers may already block for the requested swap interval.
                // Only add the software 60 Hz cap when the driver rejected VSync.
                if (!swapIntervalApplied) {
                    long sleep = 16_666_667L - spent;
                    if (sleep > 0) LockSupport.parkNanos(sleep);
                }
                if (Thread.interrupted()) break;
            }
        } catch (Throwable error) {
            showStatus("Renderer stopped: " + error.getClass().getSimpleName() + ": " + error.getMessage());
        } finally {
            try { renderer.close(); } catch (Throwable ignored) { }
            if (audioOpened) { try { AxisRuntimeBridge.closeAudio(); } catch (Throwable ignored) { } }
            try { egl.close(); } catch (Throwable ignored) { }
            synchronized (this) {
                if (renderThread == Thread.currentThread()) renderThread = null;
            }
        }
    }

    private void showStatus(String value) {
        runOnUiThread(() -> {
            if (statusView != null) statusView.setText(value == null ? "AXIS EGL" : value);
        });
    }
}
