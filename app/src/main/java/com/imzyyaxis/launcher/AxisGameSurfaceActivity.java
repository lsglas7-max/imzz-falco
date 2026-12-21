package com.imzyyaxis.launcher;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.opengl.GLES20;
import android.os.Bundle;
import android.os.Build;
import android.os.Looper;
import android.os.Process;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.Surface;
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
import com.imzyyaxis.runtime.AxisLwjglEventConsumer;
import org.lwjgl.glfw.CallbackBridge;
import net.kdt.pojavlaunch.utils.JREUtils;

import org.json.JSONObject;

import java.io.File;
import java.util.LinkedHashSet;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.LockSupport;

/** Android EGL diagnostic surface with AXIS multi-touch controls routed into the game-input IPC queue. */
public final class AxisGameSurfaceActivity extends Activity implements SurfaceHolder.Callback {
    public static final String EXTRA_RENDERER_ID = "axis.renderer.id";
    static final String EXTRA_GAME_MODE = "axis.game.mode";
    static final String EXTRA_LAUNCH_REQUEST = "axis.game.launch.request";
    static final String ACTION_GAME_STOP = "com.imzyyaxis.launcher.action.GAME_SURFACE_STOP";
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
    private float glfwCursorX;
    private float glfwCursorY;
    private boolean mousePositionKnown;
    private boolean gameMode;
    private boolean gameHostStarted;
    private boolean gameRequestValid;
    private JSONObject launchRequest = new JSONObject();
    private File statusFile;
    private String sessionId = "";
    private String inputSocket = "";
    private volatile boolean jliRunning;
    private AxisPojavEngineHost pojavEngineHost;
    private volatile boolean surfaceFrameRateHintApplied;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        gameMode = getIntent() != null && getIntent().getBooleanExtra(EXTRA_GAME_MODE, false);
        pojavEngineHost = new AxisPojavEngineHost(new AndroidPojavPlatform());
        if (gameMode) loadGameRequest(getIntent().getStringExtra(EXTRA_LAUNCH_REQUEST));
        getWindow().setStatusBarColor(Color.rgb(6, 8, 14));
        getWindow().setNavigationBarColor(Color.rgb(6, 8, 14));
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.rgb(6, 8, 14));
        surfaceView = new SurfaceView(this);
        surfaceView.getHolder().addCallback(this);
        surfaceView.setFocusableInTouchMode(true);
        root.addView(surfaceView, new FrameLayout.LayoutParams(-1, -1));
        touchControlsView = new AxisTouchControlsView(this, (type, code, x, y, value, pointerId) -> {
            dispatchInput(type, code, x, y, value, pointerId);
            return gameMode || AxisNativeEngine.getGameInputStatus().optBoolean("gameInputConnected", false);
        });
        root.addView(touchControlsView, new FrameLayout.LayoutParams(-1, -1));
        statusView = new TextView(this);
        statusView.setTextColor(Color.WHITE);
        statusView.setTextSize(13f);
        statusView.setGravity(Gravity.CENTER);
        statusView.setPadding(24, 18, 24, 18);
        statusView.setBackgroundColor(0xB0000000);
        statusView.setText(gameMode
                ? "AXIS Game Engine · menyiapkan Android Surface, GLFW, EGL dan Java 21..."
                : "AXIS EGL diagnostic surface. Touch controls below send test events to the AXIS input IPC bridge; this is not the Minecraft game window.");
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

    private void loadGameRequest(String rawPath) {
        if (rawPath == null || rawPath.trim().isEmpty()) {
            writeFailure(-101, "Request sesi game tidak ditemukan.");
            return;
        }
        File requestFile = new File(rawPath);
        if (!AxisEmbeddedGameHost.isRequestPathAllowed(this, requestFile)) {
            writeFailure(-102, "Lokasi request game tidak valid.");
            return;
        }
        // Once the request is confirmed inside AXIS private storage, establish the
        // sibling status file before parsing so malformed requests fail immediately
        // instead of leaving the launcher waiting for a timeout.
        statusFile = new File(requestFile.getParentFile(), "status.json");
        launchRequest = AxisEmbeddedGameHost.readRequest(requestFile);
        sessionId = launchRequest.optString("sessionId", "");
        if (!"AXIS_EMBEDDED_GAME_V1".equals(launchRequest.optString("requestFormat", ""))
                || !sessionId.matches("[a-f0-9]{32}")) {
            writeFailure(-103, "Format atau ID sesi game tidak valid.");
            return;
        }
        File expectedStatus = statusFile;
        String requestedStatus = launchRequest.optString("statusFile", "");
        if (!expectedStatus.getAbsolutePath().equals(requestedStatus)) {
            writeFailure(-104, "Path status sesi tidak cocok dengan request.");
            return;
        }
        inputSocket = launchRequest.optString("inputSocket", "");
        if (inputSocket.isEmpty() || inputSocket.length() > 100 || !inputSocket.startsWith("/")) {
            writeFailure(-105, "Path input IPC tidak valid.");
            return;
        }
        gameRequestValid = true;
    }

    private void writeFailure(int code, String message) {
        if (statusFile != null) {
            try {
                JSONObject failure = new JSONObject()
                        .put("ok", false).put("stage", "failed").put("exitCode", code).put("message", message);
                String nativeLog = launchRequest.optString("logFile", "");
                if (!nativeLog.isEmpty()) failure.put("logFile", nativeLog);
                AxisEmbeddedGameHost.writeStatus(statusFile, failure);
            } catch (Exception ignored) { }
        }
        showStatus("AXIS Game Engine: " + message);
    }

    private void showVirtualKeyboard() {
        if (keyboardProxy == null) return;
        keyboardProxy.requestFocus();
        InputMethodManager manager = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (manager != null) manager.showSoftInput(keyboardProxy, InputMethodManager.SHOW_IMPLICIT);
    }

    @Override public void surfaceCreated(SurfaceHolder holder) {
        surfaceReady = true;
        if (gameMode) {
            applySurfaceFrameRateHint(holder.getSurface());
            if (gameHostStarted) rebindGameSurface(holder);
            else startGameHost(holder);
        } else startRenderThread(holder);
    }

    @Override public void surfaceChanged(SurfaceHolder holder, int format, int surfaceWidth, int surfaceHeight) {
        width = Math.max(1, surfaceWidth);
        height = Math.max(1, surfaceHeight);
        if (gameMode) applySurfaceFrameRateHint(holder.getSurface());
        dispatchInput("windowSize", "", width, height, 0.0f, 0);
        if (gameMode && pojavEngineHost != null) {
            try { pojavEngineHost.onSurfaceSizeChanged(width, height); } catch (Throwable ignored) { }
        }
    }

    @Override public void surfaceDestroyed(SurfaceHolder holder) {
        surfaceReady = false;
        if (gameMode) {
            if (pojavEngineHost != null) pojavEngineHost.onSurfaceDestroyed();
        } else stopRenderThread();
    }

    @Override protected void onResume() {
        super.onResume();
        if (!gameMode && surfaceReady && surfaceView != null && surfaceView.getHolder().getSurface().isValid()) {
            startRenderThread(surfaceView.getHolder());
        }
    }

    @Override protected void onPause() {
        if (touchControlsView != null) touchControlsView.releaseAllInputs();
        AxisNativeEngine.releaseAllGameInput();
        renderRequested = false;
        if (!gameMode) stopRenderThread();
        super.onPause();
    }

    @Override protected void onDestroy() {
        if (touchControlsView != null) touchControlsView.releaseAllInputs();
        AxisNativeEngine.releaseAllGameInput();
        stopRenderThread();
        if (gameMode && !jliRunning) {
            if (pojavEngineHost != null) pojavEngineHost.close();
            AxisNativeEngine.stopGameInputIpc();
            AxisNativeEngine.detachGameHost();
        }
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

    @Override public void onWindowFocusChanged(boolean hasFocus) {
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
            if (mousePositionKnown && !gameMode) {
                dispatchInput("mouseMove", "", Math.round(currentX - previousMouseX),
                        Math.round(currentY - previousMouseY), 0.0f, event.getDeviceId());
            }
            previousMouseX = currentX;
            previousMouseY = currentY;
            mousePositionKnown = true;
            if (gameMode && pojavEngineHost != null && pojavEngineHost.isBridgeReady()) {
                glfwCursorX = currentX;
                glfwCursorY = currentY;
                try { CallbackBridge.sendCursorPos(currentX, currentY); } catch (Throwable ignored) { }
            }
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
        if (!gameMode) {
            AxisNativeEngine.dispatchGameInput(type, code, x, y, value, pointerId);
            return;
        }
        if (pojavEngineHost == null || !pojavEngineHost.isBridgeReady()) return;
        try {
            if ("keyDown".equals(type) || "keyUp".equals(type)) {
                int key = AxisLwjglEventConsumer.glfwKey(code);
                if (key >= 0) CallbackBridge.sendKey(key, 0, "keyDown".equals(type) ? 1 : 0);
            } else if ("mouseDown".equals(type) || "mouseUp".equals(type)) {
                int button = AxisLwjglEventConsumer.glfwMouseButton(code);
                if (button >= 0) CallbackBridge.sendMouseButton(button, "mouseDown".equals(type) ? 1 : 0);
            } else if ("mouseMove".equals(type)) {
                glfwCursorX = Math.max(0.0f, Math.min(width, glfwCursorX + x));
                glfwCursorY = Math.max(0.0f, Math.min(height, glfwCursorY + y));
                CallbackBridge.sendCursorPos(glfwCursorX, glfwCursorY);
            } else if ("mouseScroll".equals(type)) {
                double delta = value;
                if (delta == 0.0 && "UP".equals(code)) delta = 1.0;
                if (delta == 0.0 && "DOWN".equals(code)) delta = -1.0;
                double horizontal = "LEFT".equals(code) ? -Math.abs(delta)
                        : "RIGHT".equals(code) ? Math.abs(delta) : 0.0;
                double vertical = "UP".equals(code) ? Math.abs(delta)
                        : "DOWN".equals(code) ? -Math.abs(delta) : delta;
                CallbackBridge.sendScroll(horizontal, vertical);
            } else if ("charInput".equals(type) && Character.isValidCodePoint(x)) {
                CallbackBridge.sendTextCodePoint(x);
            } else if ("windowSize".equals(type)) {
                CallbackBridge.sendUpdateWindowSize(x, y);
            }
        } catch (Throwable error) {
            showStatus("Android GLFW input bridge gagal: " + error.getClass().getSimpleName());
        }
    }

    private void releasePojavSurface() {
        if (pojavEngineHost != null) pojavEngineHost.releaseSurface();
    }

    /**
     * Gives SurfaceFlinger a frame-rate preference for the actual Minecraft
     * Surface. This is a display-mode hint, not a replacement for Minecraft's
     * own maxFps/VSync implementation.
     */
    private void applySurfaceFrameRateHint(Surface surface) {
        if (!gameMode || Build.VERSION.SDK_INT < Build.VERSION_CODES.R
                || surface == null || !surface.isValid()) return;
        int fpsCap = launchRequest.optInt("fpsLimit", 60);
        try {
            MinecraftPerformanceOptimizer.validateFpsCap(fpsCap);
            surface.setFrameRate((float) fpsCap, Surface.FRAME_RATE_COMPATIBILITY_DEFAULT);
            surfaceFrameRateHintApplied = true;
        } catch (Throwable ignored) {
            surfaceFrameRateHintApplied = false;
        }
    }

    private void rebindGameSurface(SurfaceHolder holder) {
        try {
            Surface surface = holder.getSurface();
            if (pojavEngineHost == null || !pojavEngineHost.rebindSurface(surface, width, height)) {
                showStatus("AXIS: Surface game gagal dipulihkan.");
                return;
            }
            showStatus("AXIS Game Engine · Surface/GLFW bridge Pojav dipulihkan.");
        } catch (Throwable error) {
            showStatus("AXIS: pemulihan Surface gagal: " + error.getMessage());
        }
    }

    private static String buildNativeLinkerSearchPath(File nativeDirectory, File runtimeRoot) {
        LinkedHashSet<String> paths = new LinkedHashSet<>();
        paths.add(nativeDirectory.getAbsolutePath());
        String[] runtimeDirectories = {
                "lib/server", "lib/jli", "lib", "lib/aarch64/server", "lib/aarch64/jli", "lib/aarch64"
        };
        for (String relative : runtimeDirectories) {
            File candidate = new File(runtimeRoot, relative);
            if (candidate.isDirectory()) paths.add(candidate.getAbsolutePath());
        }
        return String.join(File.pathSeparator, paths);
    }

    /**
     * Pojav's MinecraftGLSurface binds the bridge from the Android Surface callback.
     * Keep that thread contract while the costly JLI/game launch continues on the bootstrap worker.
     */
    private boolean initializePojavEngineOnMainThread(Surface surface, String linkerSearchPath) throws Exception {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            return pojavEngineHost != null
                    && pojavEngineHost.initialize(this, surface, linkerSearchPath, width, height);
        }
        CountDownLatch completed = new CountDownLatch(1);
        AtomicBoolean cancelled = new AtomicBoolean(false);
        AtomicReference<Boolean> initialized = new AtomicReference<>(false);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        runOnUiThread(() -> {
            try {
                if (cancelled.get()) return;
                if (isFinishing() || isDestroyed() || surface == null || !surface.isValid()) {
                    throw new IllegalStateException("Activity atau Android Surface tidak lagi tersedia.");
                }
                initialized.set(pojavEngineHost != null
                        && pojavEngineHost.initialize(this, surface, linkerSearchPath, width, height));
            } catch (Throwable error) {
                failure.set(error);
            } finally {
                completed.countDown();
            }
        });
        if (!completed.await(15, TimeUnit.SECONDS)) {
            cancelled.set(true);
            throw new IllegalStateException("Timeout saat mengikat Surface/GLFW pada Android main thread.");
        }
        Throwable error = failure.get();
        if (error != null) {
            if (error instanceof Exception) throw (Exception) error;
            throw new IllegalStateException("Pojav Surface binding gagal.", error);
        }
        return initialized.get();
    }

    private void startGameHost(SurfaceHolder holder) {
        if (gameHostStarted || !gameMode) return;
        gameHostStarted = true;
        if (!gameRequestValid || statusFile == null || sessionId.isEmpty()) {
            showStatus("AXIS Game Engine: request sesi belum lolos validasi.");
            return;
        }
        Thread bootstrap = new Thread(() -> {
            try {
                if (!AxisNativeEngine.isLoaded()) throw new IllegalStateException("libaxisengine.so tidak termuat.");
                File runtimeRoot = new File(launchRequest.getString("runtimeRoot")).getCanonicalFile();
                File jli = new File(launchRequest.getString("jliPath")).getCanonicalFile();
                File workDir = new File(launchRequest.getString("workDir")).getCanonicalFile();
                File nativeDir = new File(launchRequest.getString("nativeLibraryDir")).getCanonicalFile();
                File logFile = new File(launchRequest.getString("logFile")).getCanonicalFile();
                if (!runtimeRoot.isDirectory() || !jli.isFile() || !workDir.isDirectory()
                        || !nativeDir.isDirectory() || !new File(nativeDir, "libaxisengine.so").isFile()) {
                    throw new IllegalStateException("Root JRE, libjli, folder game atau native engine tidak lengkap.");
                }
                String renderer = launchRequest.optString("renderer", "");
                AxisAmethystBackendInstaller.verifyGameRuntimeLibraries(nativeDir, renderer);
                Surface surface = holder.getSurface();
                // Pojav/Amethyst engine host owns the native-window + GLFW bridge lifecycle.
                // AXIS keeps its launcher UI and touch overlay outside this engine adapter.
                if (!initializePojavEngineOnMainThread(surface,
                        buildNativeLinkerSearchPath(nativeDir, runtimeRoot))) {
                    throw new IllegalStateException("Pojav Android Surface/GLFW engine host gagal diinisialisasi.");
                }
                glfwCursorX = Math.max(1, width) * 0.5f;
                glfwCursorY = Math.max(1, height) * 0.5f;
                if (!AxisNativeEngine.attachGameHost(sessionId)) throw new IllegalStateException("Native input host gagal di-attach.");
                if (!AxisNativeEngine.startGameInputIpc(inputSocket)) throw new IllegalStateException("Socket input IPC native gagal dimulai.");
                String surfaceStatus = AxisNativeEngine.getGameSurfaceStatus().optString("surfaceReady", "false");
                if (!"true".equals(surfaceStatus)) throw new IllegalStateException("ANativeWindow tidak terikat ke SurfaceView.");
                AxisEmbeddedGameHost.writeStatus(statusFile, new JSONObject()
                        .put("ok", true).put("stage", "jvm-starting").put("pid", Process.myPid())
                        .put("sessionId", sessionId).put("renderer", renderer)
                        .put("fpsLimit", launchRequest.optInt("fpsLimit", 60))
                        .put("vsync", launchRequest.optBoolean("vsync", true))
                        .put("surfaceFrameRateHintApplied", surfaceFrameRateHintApplied)
                        .put("worldRenderVerified", false).put("modsVerified", false)
                        .put("shaderCompileVerified", false).put("frameTimeVerified", false)
                        .put("message", "Surface/native preflight selesai; memulai JVM. Ini belum membuktikan menu, world, mod, shader atau frame-time."));
                showStatus("AXIS Game Engine aktif · memulai Minecraft " + launchRequest.optString("version", ""));
                jliRunning = true;
                int exitCode = AxisNativeEngine.launchEmbeddedJvm(jli.getAbsolutePath(), runtimeRoot.getAbsolutePath(),
                        workDir.getAbsolutePath(), nativeDir.getAbsolutePath(), logFile.getAbsolutePath(),
                        inputSocket, renderer, getApplication(), AxisEmbeddedGameHost.readArguments(launchRequest));
                jliRunning = false;
                AxisNativeEngine.stopGameInputIpc();
                AxisNativeEngine.detachGameHost();
                if (pojavEngineHost != null) pojavEngineHost.close();
                JSONObject bootstrapStatus = AxisEmbeddedGameHost.readStatus(statusFile);
                if (!"failed".equals(bootstrapStatus.optString("stage", ""))) {
                    AxisEmbeddedGameHost.writeStatus(statusFile, new JSONObject().put("ok", exitCode == 0)
                            .put("stage", "finished").put("pid", Process.myPid()).put("exitCode", exitCode)
                            .put("renderer", renderer).put("logFile", logFile.getAbsolutePath())
                            .put("message", exitCode == 0 ? "Minecraft JVM selesai." : "JLI Minecraft berhenti dengan kode " + exitCode + ". Periksa file log untuk detail dlopen/JLI."));
                }
                runOnUiThread(() -> {
                    showStatus("Minecraft selesai (exit " + exitCode + ").");
                    finish();
                    new android.os.Handler(getMainLooper()).postDelayed(() -> Process.killProcess(Process.myPid()), 500L);
                });
            } catch (Throwable error) {
                jliRunning = false;
                AxisNativeEngine.stopGameInputIpc();
                AxisNativeEngine.detachGameHost();
                if (pojavEngineHost != null) pojavEngineHost.close();
                writeFailure(-107, error.getClass().getSimpleName() + ": " + String.valueOf(error.getMessage()));
                runOnUiThread(() -> finish());
            }
        }, "axis-android-game-bootstrap");
        bootstrap.setDaemon(true);
        bootstrap.start();
    }

    @Override public void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (intent != null && ACTION_GAME_STOP.equals(intent.getAction())) {
            dispatchInput("keyDown", "ESC", 0, 0, 0.0f, 0);
            dispatchInput("keyUp", "ESC", 0, 0, 0.0f, 0);
        }
    }

    @Override public void onBackPressed() {
        if (gameMode && pojavEngineHost != null && pojavEngineHost.isBridgeReady()) {
            dispatchInput("keyDown", "ESC", 0, 0, 0.0f, 0);
            dispatchInput("keyUp", "ESC", 0, 0, 0.0f, 0);
        } else super.onBackPressed();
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

    /** Concrete ART/JNI adapter for the Pojav/Amethyst engine-only surface host. */
    private static final class AndroidPojavPlatform implements AxisPojavEngineHost.Platform {
        @Override public boolean setNativeSurface(Surface surface) {
            return AxisNativeEngine.setGameSurface(surface);
        }
        @Override public void clearNativeSurface() {
            AxisNativeEngine.clearGameSurface();
        }
        @Override public void setLinkerSearchPath(String path) {
            JREUtils.setLdLibraryPath(path);
        }
        @Override public void bindActivity(Activity activity) {
            CallbackBridge.bindActivity(activity);
        }
        @Override public void ensureBridgeLoaded() {
            CallbackBridge.ensureLoaded();
        }
        @Override public void setupBridgeWindow(Surface surface) {
            JREUtils.setupBridgeWindow(surface);
        }
        @Override public void releaseBridgeWindow() {
            JREUtils.releaseBridgeWindow();
        }
        @Override public void sendWindowSize(int width, int height) {
            CallbackBridge.sendUpdateWindowSize(width, height);
        }
        @Override public void sendCursorPosition(float x, float y) {
            CallbackBridge.sendCursorPos(x, y);
        }
        @Override public void releaseModifiers() {
            CallbackBridge.releaseModifiers();
        }
        @Override public void unbindActivity(Activity activity) {
            CallbackBridge.unbindActivity(activity);
        }
    }

}
