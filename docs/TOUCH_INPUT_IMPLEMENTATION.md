# Touch input implementation — current status v1.30.0

The Android overlay and AXIS IPC/event mapping remain a diagnostic implementation in v1.30.0. Process lifetime and notification handling are now managed by the AXIS foreground runtime service, but that does not attach input to Minecraft rendering. The native status now distinguishes the launcher queue from an accepted child-JVM IPC connection, but an accepted socket still does not prove that Minecraft GLFW consumes the events. They are not attached to the Minecraft-owned GLFW window. v1.29.0 deliberately reports `minecraftGameLifecycleIntegrated=false` and does not describe in-game touch as complete. See `docs/NATIVE_INTEGRATION_AUDIT_V1_29.0.md` for the remaining GLFW/Surface/EGL/render-thread requirements.

# AXIS multi-touch input implementation — v1.26.0

## Input layout

`AxisTouchControlsView` draws an Android overlay on `AxisGameSurfaceActivity`. It forwards pointer events to `AxisTouchController`, whose `InputSink` sends normalized records through `AxisNativeEngine.dispatchGameInput`.

| Area | Event |
|---|---|
| Left virtual joystick | WASD key-down/key-up with a dead zone |
| Jump | Space |
| Attack | Mouse left button |
| Use/place | Mouse right button |
| Sprint | Left Control |
| Sneak | Left Shift |
| Inventory | E |
| Drop item | Q |
| Perspective | F5 |
| Right-side drag | Relative mouse movement for camera-look adapters |

Multiple pointers are tracked independently so movement can continue while a second pointer presses an action button. Pointer cancel, overlay release, Activity pause, window-focus loss and surface-size changes release active keys/buttons.

## Verification

`AxisTouchControllerTest` checks joystick direction changes, jump/attack press and release, right-side relative motion, simultaneous movement and attack, release on cancellation/resize, and that every configured button maps to a GLFW key or mouse button. The same test is run through `AxisRuntimeBridgeTestSuite`, the GitHub Actions Java smoke step and the Gradle bridge test task.

The bridge JAR package check also verifies `AxisTouchController.class` is included in the APK assets.

## Integration boundary

The current Activity is deliberately an EGL diagnostic host. v1.29.0 now source-builds the real Android GLFW C library from the pinned MojoLauncher GLFW fork and includes the matching Java JNI surface/callback declarations. However, the game is still launched in a separate child process, so the Activity's `Surface` and `ANativeWindow` are not yet handed to the Minecraft JVM. The controller and IPC are implemented and testable, but a game/window integration must still:

1. Create the actual Android Minecraft Surface and EGL context from the matching Android GLFW/LWJGL backend.
2. Attach the AXIS IPC consumer after the game window is ready.
3. Call its event poll method on the same thread that owns/polls the Minecraft window.
4. Forward key, mouse, character, pointer, focus and resize callbacks into the exact LWJGL/GLFW ABI used by that Minecraft version.
5. Verify movement, camera, action buttons, IME, resize, pause/resume and process shutdown in a real Android ARM64 world.

The diagnostic overlay must not be described as proven in-game touch until that window hook and device test pass.
