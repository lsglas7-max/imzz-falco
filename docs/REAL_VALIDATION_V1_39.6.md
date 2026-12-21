# AXIS v1.39.6 — LWJGL native binding correction

## Concrete defect fixed

The previous embedded child-JVM launch configured:

- `org.lwjgl.opengl.libname` = `libng_gl4es.so` or `libmobileglues.so`.

That is the wrong library role. LWJGL's `OPENGL_LIBRARY_NAME` setting chooses the native library loaded by LWJGL's OpenGL binding (`GL`), and LWJGL supports an absolute path. It is not the Android GLES renderer selector. The GLES renderer is independently selected by the Amethyst/Pojav EGL bridge environment (`AMETHYST_RENDERER`, `POJAVEXEC_EGL`, `SDL_OPENGL_LIBRARY`, `LIBGL_GLES`).

The prior launch also did not explicitly direct LWJGL ALC to the packaged OpenAL Soft library.

## Changes

- `AxisJvmHost.buildEmbeddedGameArguments` now validates `liblwjgl_opengl.so` and `libopenal.so` in the merged ARM64 native directory.
- It passes absolute paths for `-Dorg.lwjgl.opengl.libname` -> `liblwjgl_opengl.so` and `-Dorg.lwjgl.openal.libname` -> `libopenal.so`.
- `org.lwjgl.librarypath` is pinned to the same canonical native directory by the child-JVM host.
- The Minecraft metadata/JVM argument filter rejects attempts to override those AXIS-managed library properties.
- `AxisGameBootstrap` repeats the configuration using verified canonical files before initializing LWJGL classes, then explicitly preloads LWJGL core/OpenGL JNI and OpenAL Soft.
- GL4ES/MobileGlues remain selected through the Amethyst renderer environment, never as LWJGL's JNI binding library.
- Added host regression tests for both generated JVM arguments and bootstrap system properties; added these tests to GitHub Actions.

## Validation performed in this workspace

- Java 8 compilation of the complete runtime bridge source subset with `-Xlint:all,-options -Werror`: passed.
- `AxisJvmHostLaunchSpecTest`: passed, including rejection of caller overrides and exact absolute native paths.
- `AxisGameBootstrapLibraryConfigTest`: passed, verifying `org.lwjgl.opengl.libname`, `org.lwjgl.openal.libname` and `org.lwjgl.librarypath`.
- Java input event, touch-controller, game-loop/frame-pacing and OpenAL adapter tests: passed.
- Host C++ build of the AXIS JNI/input IPC/OpenAL test library with test-only OpenAL stubs: passed.
- `AxisNativeEngineJniSmokeTest`: passed end-to-end on the host, including child JVM IPC and the test-only OpenAL JNI contract.

The host JNI test library uses test stubs; it is not the Android APK's OpenAL implementation and does not prove Android device audio.

## What is NOT proven

This is a source correction to a likely fatal LWJGL native-library selection error. It does not prove `dlopen()` success on Android ARM64, Amethyst EGL context creation, Minecraft menu/world rendering, sound output, in-world controls, mod initialization, Iris/Oculus shader compilation, or stable gameplay frame-time.

The real gameplay path in this source is the Amethyst/PojavExec GLFW Android bridge attached to the Activity's game `Surface`. The AXIS diagnostic EGL renderer/game loop is not substituted for that bridge. Physical-device validation remains mandatory.

The following gaps remain outside this fix:

- Android SDK/NDK APK assembly and installation must pass in hosted CI.
- The pinned Amethyst GLFW backend supports LWJGL 3.3.3 only; non-matching LWJGL profiles remain blocked pending version-matched Android artifacts.
- LWJGL 2 Android support is not included.
- Mod loaders must still be tested by launching actual matching instances and checking loader/mod logs.
- CurseForge dependency retrieval is not complete.
- Iris/Oculus and shader rendering are not yet device-verified.
- Render-scale framebuffer integration and measured 1% low/frame-time/thermal stability remain pending.

## Acceptance criteria for a playable build

1. APK builds and installs on ARM64 Android.
2. Child JLI loads all required native libraries without `dlopen`/JNI errors.
3. Minecraft reaches its main menu and renders a world with visible moving frames.
4. Touch, physical keyboard and mouse callbacks control the game.
5. Minecraft audio is audible and survives pause/resume/exit.
6. Fabric, Quilt, Forge and NeoForge each install a matching profile, launch, and load a known compatible test mod.
7. A supported Iris/Oculus shader compiles and renders; unsupported combinations fail with a clear compatibility reason.
8. A repeatable 15-minute gameplay capture reports average FPS, 1% low FPS, frame-time percentiles, thermal state and memory without crashes.

Do not call this release fully playable until all criteria above have device evidence.

## Upstream API references

- LWJGL `Configuration.OPENGL_LIBRARY_NAME` and `OPENAL_LIBRARY_NAME` settings: https://javadoc.lwjgl.org/org/lwjgl/system/Configuration.html
- LWJGL `GL` loads the OpenGL native library and supports an explicit native library name: https://javadoc.lwjgl.org/org/lwjgl/opengl/GL.html
- LWJGL `ALC` loads the OpenAL native library and supports an explicit native library name: https://javadoc.lwjgl.org/org/lwjgl/openal/ALC.html
- Amethyst Android EGL bridge uses `AMETHYST_RENDERER` to select the GLES backend and routes swap/context calls via its render bridge: https://github.com/AngelAuraMC/Amethyst-Android/blob/v3_openjdk/app/src/main/jni/egl_bridge.c
