# IMZYY AXIS LAUNCHER LITE — v1.32.0 Android Game Engine Integration

AXIS tetap menjadi launcher milik Imzyy. Rilis source ini menambahkan bootstrap runtime Java Android/Bionic, host JLI dalam proses game khusus, pengikatan Android Surface/ANativeWindow, persiapan EGL melalui MojoExec, input GLFW Android, dan jalur build native LWJGL 3.3.3 ARM64.

## What's new in v1.32.0

- Android Activity `:axis_game` owns the game `SurfaceView`, native `ANativeWindow` reference, GLFW Android adapter, EGL bootstrap and embedded JLI invocation in one process.
- Runtime validation now requires ARM64 `libjvm.so`, `libjli.so`, and the exported `JLI_Launch` symbol before launch.
- Minecraft arguments are passed to `JLI_Launch`; the former separate `linker64` child JVM launch path is no longer used by the game-launch flow.
- Touch, keyboard, mouse buttons, cursor and scroll events are routed to the Android GLFW adapter from the game process.
- AXIS builds Android/Bionic LWJGL 3.3.3 native modules from an immutable source commit in GitHub Actions, validates ELF64/AArch64 and packages per-file SHA-256 metadata. The app auto-imports this bundle only when Minecraft metadata declares the exact matching LWJGL version.
- MobileGlues/GL4ES renderer selection and OpenAL Soft/OpenSL environment are prepared for the embedded JVM.
- Native stack provenance, CI checks and source-level regression tests are updated to v1.32.0.

## Important verification status

This release contains the source integration and CI build recipe; it is **not a device-certified playable Minecraft build**. The current environment cannot download the pinned Gradle distribution or provide Android SDK/NDK, so a local APK build could not be completed. The JRE import, Android/Bionic LWJGL cross-build, JLI invocation, LWJGL JNI loading, EGL/GLFW window creation, OpenAL playback and Minecraft 1.21 boot still require successful GitHub Actions APK output and physical-device testing. AXIS keeps gameplay/native execution capabilities fail-closed until those runtime checks pass.

## Build and test

Run the offline source tests with:

```bash
python3 -m unittest tests/test_audit_android_native_stack.py tests/test_gradle_bootstrap.py tests/test_android_lwjgl_bundle_packager.py tests/test_native_stack_claims.py tests/test_engine_component_integration.py tests/test_child_process_lifecycle.py tests/test_runtime_bootstrap.py -v
```

The GitHub Actions workflow checks out the pinned Android/Bionic LWJGL source, builds the ARM64 native bundle, runs source/JNI/native tests, then builds the Android APK with the pinned Android SDK, NDK, CMake and Gradle toolchain.

Use `docs/TERMUX_GITHUB_COMMANDS.md` to push the source to the configured GitHub repository and run the **Build IMZYY AXIS Launcher Lite v1.32.0 APK** workflow. This archive contains source, not a prebuilt APK.
