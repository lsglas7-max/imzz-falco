# Architecture — v1.39.2

AXIS remains the launcher application and user interface. It selectively adopts two low-level native components from MojoLauncher rather than importing a second launcher application: MojoExec for Android driver/namespace loading, and a GLFW Android platform fork for native window/input/surface handling. The UI, app identity, instance model, metadata/bootstrap, launcher services and process orchestration remain AXIS-owned.

## Native components adopted

`MojoExec` is fetched at the immutable commit `9ec4b836e93900135bad823eaac16ebc81cf6b98`. It builds `libmojoexec.so`, `liblinkerhook.so`, and `libfopenhook.so`, with a matching JNI declaration class in the AXIS app source. Its functionality includes Android linker-namespace helpers and optional custom Vulkan driver loading. It does not contain Mesa Zink or a Vulkan driver.

The `MojoLauncher/glfw` Android fork is fetched at `7a6c6ceb51f20cd0db84dec2914ac1a0237051f6`. CMake explicitly enables Android and disables desktop X11/Wayland/example/test/doc targets. It builds the upstream GLFW C API with Android sources for `ANativeWindow`, Android input queue, EGL and Vulkan window surfaces. AXIS includes the corresponding Java JNI callback contract in its own app source.

Neither dependency imports the MojoLauncher app, UI, account system, instance browser or launcher logic. v1.36.0 separately allows the user to download a pinned Android/Bionic Java 21 ARM64 JRE archive from the distribution referenced by Amethyst; no Amethyst application or launcher engine code is imported. The `docs/THIRD_PARTY.md` file records source URLs and licences; `native-stack/STACK_LOCK.json` records immutable source pins and the runtime archive SHA-256.

## Runtime and window ownership

Minecraft now launches through an embedded `JLI_Launch` call inside the dedicated Android `:axis_game` process. `AxisGameSurfaceActivity` owns the visible `SurfaceView`, obtains a retained `ANativeWindow` reference through AXIS JNI, and passes that exact Android `Surface` to the pinned GLFW Android adapter before starting the JLI VM. This avoids trying to transfer an Activity-owned Surface pointer into an unrelated `/system/bin/linker64` child process. The native launcher enforces one embedded JVM launch per process because the VM cannot safely be recreated after shutdown.

`AxisEmbeddedGameHost` uses private, bounded, atomically-written request/status files to hand the launch specification from the main launcher process into the dedicated game Activity. The game process validates the session, prepares native library paths and renderer variables, attaches the input host, and calls `JLI_Launch`. The Surface, GLFW Android adapter and JVM therefore share the same process lifetime. Touch, keyboard, mouse, scroll and text events are forwarded to the GLFW Android adapter while the game Activity is in the foreground. The direct Minecraft `glfwInit`/window creation path and real world rendering still require the matching native build and a physical-device test.

## Renderer and audio

MojoExec is loaded in the game process, and the selected MobileGlues or GL4ES path is prepared before JLI starts. The GLFW Android fork owns its Android native window/EGL lifecycle. Mesa Gallium Zink is not built here; VirGL still requires a QEMU guest and virtio-GPU transport and is not a direct local GLES renderer. OpenAL Soft is built separately for Android/OpenSL as `libopenal.so`; the pinned LWJGL 3.3.3 Android/Bionic bundle provides `liblwjgl.so` and `liblwjgl_opengl.so`, while LWJGL ALC loads OpenAL Soft directly. Minecraft audio playback, renderer frame output and game-loop stability remain device verification gates. Mojang desktop native archives are still excluded from Android; any additional native needs a compatible ARM64/Bionic build and JNI exports.

## Build and verification

The GitHub Actions pipeline uses JDK 17, Android NDK 28.2.13676358 and CMake 3.22.1. The workflow pins MojoExec and Android GLFW commits, verifies their source revisions, requires their shared libraries in the APK, audits all packaged ARM64 ELF dependencies and emits SHA-256 provenance. This editing session did not run GitHub Actions or build an APK; the workflow and package are therefore not claimed as hosted-CI verified.

## Adaptive FPS and stutter profile

Each instance has an `Automatic FPS & stutter optimization` switch. During launch preflight, AXIS detects total device RAM, available CPU cores, Android thermal severity and display refresh rate. It chooses a Low, Balanced, High or Thermal Safe profile and writes a conservative set of native Minecraft `options.txt` settings before the game client initializes and the player opens a world. The profile adjusts FPS cap, render distance, simulation distance, graphics quality, particles, entity distance, mipmaps, biome blend, VSync, ambient occlusion and entity shadows. The profile is not a live frame-time controller; it cannot promise to eliminate every stutter. When automatic mode is disabled, AXIS restores only the settings keys it owns and leaves unrelated player settings intact.

## Game process lifetime and notification

The Android application starts `AxisGameRuntimeService` before the embedded JLI launch preflight. The foreground notification remains branded `LAUNCHER BY IMZYY` and tracks the dedicated `:axis_game` process PID. Stop requests are delivered to `AxisGameSurfaceActivity`, which first sends Escape through GLFW and then follows a bounded process-termination fallback if the VM does not exit. The launcher process monitors the game session status file and closes the notification after completion. See `docs/LOCAL_VALIDATION_V1_32.0.md` for the local test/device-test boundary.

## v1.36.0 capability-reporting correction

`libglfw.so` is the Android GLFW platform library and the AXIS `git.artdeell.dnbootstrap.glfw` Java class is an AXIS platform/input adapter. Neither alone satisfies the Minecraft LWJGL `org.lwjgl.glfw` Java/JNI contract. The app therefore reports the platform adapter separately and keeps `lwjglGlfwAndroidBackend`, `upstreamLwjglGlfwAndroidNativeAbi`, `minecraftGlfwWindowTouchIntegrated` and `minecraftRendererGameBridgeReady` fail-closed. The Renderer page labels packaged libraries as `LIBRARY ONLY` until the actual Minecraft client bridge is connected.

## v1.38.0 native bundle correction

For LWJGL 3.3.3 Android/Bionic, Mojang metadata may still declare the logical `jemalloc` Java artifact. The pinned Android native fork does not emit `liblwjgl_jemalloc.so`; launch args therefore set `-Dorg.lwjgl.system.allocator=system`, and `nativeBundleRequiredModules` excludes only the `jemalloc`, `glfw` and `openal` native roles. `core`, `opengl` and every other metadata-declared JNI module remain exact-version required. The Java Core badge and launch preflight share this same filter, and the APK CI gate reopens the finished APK to validate the embedded bundle.

AXIS retains its existing UI and launcher services. The build selectively uses the upstream Amethyst `jre_lwjgl3glfw` stub and PojavExec ARM64 native bridge through a pinned CI build. The GLFW stub JAR is inserted into the Minecraft JLI classpath for LWJGL 3.3.3, while the game Activity attaches its `Surface` to the Android-side native bridge. This integration is source-wired and checksum-verified; physical device gameplay remains the final validation gate.

## v1.39.2 frame pacing, ART/JLI bridge and Bionic linker namespace

The launch preflight applies the instance FPS limit and VSync preference to Minecraft's `options.txt` before the client starts. If automatic performance is enabled, those explicit frame-pacing options are merged into the resource/thermal profile; if it is disabled, AXIS restores the previous automatic-profile keys and then writes only `maxFps` and `enableVsync`. On Android 11+, the Surface-owning game Activity also calls `Surface.setFrameRate()` with the selected cap as a display refresh hint. Neither path reports live frame telemetry or guarantees a fixed FPS; the physical device and Minecraft client still determine actual pacing.

Render scale remains a stored setting until an actual Minecraft framebuffer/render hook exists. The standalone AXIS EGL diagnostic renderer is not used as a substitute for Minecraft's renderer and must not compete for the game Surface/EGL context.

Before starting the embedded JLI VM, `AxisGameSurfaceActivity` calls the pinned Amethyst `JREUtils.setLdLibraryPath` JNI method with the canonical app-native directory and existing JRE library directories (`lib/server`, `lib/jli`, `lib`, and ARM64 variants). This invokes Amethyst's Android linker helper rather than relying only on a late `setenv("LD_LIBRARY_PATH", ...)`.

The JNI launch boundary passes `getApplication()` to native code. The native host creates one process-lifetime ART global reference and obtains the ART `JavaVM*` from the current `JNIEnv`; the resulting handles are exported as `DALVIK_APPLICATION` and `DALVIK_JAVAVM` before `JLI_Launch`. This follows the upstream Amethyst `Tools.jObjectToString` and `Tools.getJavaVMPointer` contract used by PojavExec native callbacks.

The selected renderer is loaded before JLI with `RTLD_GLOBAL`. MobileGlues is exposed as the EGL/GLES3 provider. GL4ES is exposed as `libng_gl4es.so` for GLES2 while Android/Amethyst retains EGL window ownership. The embedded bootstrap then loads LWJGL core/OpenGL, OpenAL Soft and the renderer, validates the GLFW compatibility classes and Minecraft main entry point, and writes a running status only after those checks.

`AxisGameSurfaceActivity` continues to own the Surface for the entire game session and dispatches key, touch, pointer, scroll and character input to `CallbackBridge`. The process lifetime keeps the ART application global reference and embedded OpenJDK VM alive together.

## v1.40.0 Pojav/Amethyst engine-only Surface lifecycle

The game Activity delegates native-window and PojavExec/GLFW bridge ownership to `AxisPojavEngineHost`. The host serializes the native Surface retain, Bionic linker path update, ART Activity bind, JNI bridge check, `JREUtils.setupBridgeWindow`, window-size/cursor initialization, resize callback, Surface recreation/rebind, and teardown. This follows the engine Surface lifecycle used by Amethyst's `MinecraftGLSurface` while leaving AXIS launcher menus and touch overlay intact. It is a Surface-host integration only; the upstream `Tools.launchMinecraft()` orchestration has not been transplanted, and Android EGL/GLFW/world rendering remain device-validation gates.
