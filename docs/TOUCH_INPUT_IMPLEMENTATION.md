# Touch input implementation — current status v1.32.0

v1.32.0 adds an Android `AxisGameSurfaceActivity` in the dedicated `:axis_game` process. It owns the visible `SurfaceView`, passes the same Android `Surface` into the pinned GLFW Android adapter, and dispatches touch, key, mouse, scroll and text events to that adapter while the embedded JLI JVM runs in the same process. AXIS still reports in-game controls as unverified until the exact LWJGL JNI bundle builds in CI, Minecraft creates its GLFW window, and a physical device confirms movement/camera/audio. The previous diagnostic Surface mode remains available separately.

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
