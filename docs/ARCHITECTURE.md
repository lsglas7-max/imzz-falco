# Architecture — v1.30.0

AXIS remains the launcher application and user interface. It selectively adopts two low-level native components from MojoLauncher rather than importing a second launcher application: MojoExec for Android driver/namespace loading, and a GLFW Android platform fork for native window/input/surface handling. The UI, app identity, instance model, metadata/bootstrap, launcher services and process orchestration remain AXIS-owned.

## Native components adopted

`MojoExec` is fetched at the immutable commit `9ec4b836e93900135bad823eaac16ebc81cf6b98`. It builds `libmojoexec.so`, `liblinkerhook.so`, and `libfopenhook.so`, with a matching JNI declaration class in the AXIS app source. Its functionality includes Android linker-namespace helpers and optional custom Vulkan driver loading. It does not contain Mesa Zink or a Vulkan driver.

The `MojoLauncher/glfw` Android fork is fetched at `7a6c6ceb51f20cd0db84dec2914ac1a0237051f6`. CMake explicitly enables Android and disables desktop X11/Wayland/example/test/doc targets. It builds the upstream GLFW C API with Android sources for `ANativeWindow`, Android input queue, EGL and Vulkan window surfaces. AXIS includes the corresponding Java JNI callback contract in its own app source.

Neither dependency imports the MojoLauncher app, UI, account system, instance browser or launcher logic. The `docs/THIRD_PARTY.md` file records source URLs and licences; `native-stack/STACK_LOCK.json` records immutable source pins.

## Runtime and window ownership boundary

AXIS still starts Minecraft through a separate `/system/bin/linker64` child process. A Java `Surface` and its `ANativeWindow` pointer belong to the Android launcher process and cannot be presumed to exist in the child process. Consequently, compiling `libglfw.so` does not automatically hand the game a window. The missing integration step is a compatible process model and version-matched LWJGL 2/3 Android Java/JNI module that lets Minecraft's own GLFW calls use the AXIS-owned Android Surface, poll the real GLFW event queue and share its EGL/Vulkan context. The existing AXIS input socket remains an internal input transport, not proof of GLFW input delivery.

## Renderer and audio boundary

GL4ES and MobileGlues retain their existing source-build definitions. MojoExec can assist with loading custom Vulkan drivers, but the Mesa Gallium Zink runtime is not built here. VirGL requires a QEMU guest and virtio-GPU transport and is not a direct local GLES renderer. OpenAL Soft is compiled separately, but LWJGL's `org.lwjgl.openal` Java/native pair remains absent. Mojang desktop native archives are still excluded from Android; each required Android/Bionic module needs a compatible ARM64 build and JNI export set.

## Build and verification

The GitHub Actions pipeline uses JDK 17, Android NDK 28.2.13676358 and CMake 3.22.1. The workflow pins MojoExec and Android GLFW commits, verifies their source revisions, requires their shared libraries in the APK, audits all packaged ARM64 ELF dependencies and emits SHA-256 provenance. This editing session did not run GitHub Actions or build an APK; the workflow and package are therefore not claimed as hosted-CI verified.

## Game process lifetime and notification

The Android application starts `AxisGameRuntimeService` before the child-JVM launch preflight. The foreground notification is branded `LAUNCHER BY IMZYY`, tracks the launched PID, and offers a stop action. `MainActivity.onDestroy()` no longer detaches the native input host while the session is active; `AxisBackend` defers final executor/input cleanup until `waitpid` returns. The process host uses a close-on-exec status pipe to distinguish a successful `execve` from a child setup/exec failure. See `docs/RUNTIME_PROCESS_LIFECYCLE_V1_30.0.md`.
