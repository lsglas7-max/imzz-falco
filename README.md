# IMZYY AXIS LAUNCHER LITE — v1.34.0 OpenAL Native Fix + Skin Studio

AXIS tetap menjadi launcher milik Imzyy. Rilis source ini menambahkan bootstrap runtime Java Android/Bionic, host JLI dalam proses game khusus, pengikatan Android Surface/ANativeWindow, persiapan EGL melalui MojoExec, input GLFW Android, dan jalur build native LWJGL 3.3.3 ARM64.

## What's new in v1.34.0

- Android Activity `:axis_game` owns the game `SurfaceView`, native `ANativeWindow` reference, GLFW Android adapter, EGL bootstrap and embedded JLI invocation in one process.
- Runtime validation now requires ARM64 `libjvm.so`, `libjli.so`, and the exported `JLI_Launch` symbol before launch.
- Minecraft arguments are passed to `JLI_Launch`; the former separate `linker64` child JVM launch path is no longer used by the game-launch flow.
- Touch, keyboard, mouse buttons, cursor and scroll events are routed to the Android GLFW adapter from the game process.
- AXIS builds Android/Bionic LWJGL 3.3.3 native modules from an immutable source commit in GitHub Actions, validates ELF64/AArch64 and packages per-file SHA-256 metadata. The app auto-imports this bundle only when Minecraft metadata declares the exact matching LWJGL version.
- MobileGlues/GL4ES renderer selection and OpenAL Soft/OpenSL environment are prepared for the embedded JVM.
- Native stack provenance, CI checks and source-level regression tests are updated to v1.34.0.
- Fixed the pinned LWJGL CI check: the Ant build must produce only `liblwjgl.so` and `liblwjgl_opengl.so`; OpenAL Soft is built separately by app CMake as `libopenal.so`, and Android GLFW is built separately as `libglfw.so`. Neither `liblwjgl_openal.so` nor `liblwjgl_glfw.so` is falsely required.
- Important GLFW boundary: the app's Android `libglfw.so` plus AXIS Surface/input adapter are present, but the replacement `org.lwjgl.glfw` Java/JNI compatibility layer for Mojang's standard LWJGL client is not yet proven end-to-end. Fixing the CI filename check does not by itself make Minecraft's GLFW initialization playable.
- Added a per-instance Automatic FPS & Stutter Optimization toggle. AXIS chooses Low/Balanced/High/Thermal Safe from RAM, CPU, thermal status and display refresh, then writes conservative Minecraft graphics options before client/world load.
- Auto-profile restore now reverts only AXIS-managed option keys, preserving other `options.txt` changes made while playing.
- Added host-runnable profile tests and updated CI to execute them.

## Important verification status

This release contains the source integration, CI repair and adaptive pre-launch graphics profile; it is **not a device-certified playable Minecraft build**. The current environment cannot download the pinned Gradle distribution or provide Android SDK/NDK, so a local APK build could not be completed. The JRE import, Android/Bionic LWJGL cross-build, JLI invocation, LWJGL JNI loading, EGL/GLFW window creation, OpenAL playback and Minecraft 1.21 boot still require successful GitHub Actions APK output and physical-device testing. AXIS keeps gameplay/native execution capabilities fail-closed until those runtime checks pass.

## Build and test

Run the offline source tests with:

```bash
python3 -m unittest tests/test_audit_android_native_stack.py tests/test_gradle_bootstrap.py tests/test_android_lwjgl_bundle_packager.py tests/test_native_stack_claims.py tests/test_engine_component_integration.py tests/test_child_process_lifecycle.py tests/test_runtime_bootstrap.py -v
```

The GitHub Actions workflow checks out the pinned Android/Bionic LWJGL source, builds and validates the ARM64 native bundle manifest, runs source/JNI/native tests, then builds the Android APK with the pinned Android SDK, NDK, CMake and Gradle toolchain. Local test results and limits are recorded in `docs/LOCAL_VALIDATION_V1_34.0.md`. Verify a downloaded source archive with `./scripts/verify_source_checksums.sh`; verify the ZIP itself with its external `.zip.sha256` sidecar.

Use `docs/TERMUX_GITHUB_COMMANDS.md` to push the source to the configured GitHub repository and run the **Build IMZYY AXIS Launcher Lite v1.34.0 APK** workflow. This archive contains source, not a prebuilt APK.

## v1.34.0 fixes

- Correct the Android LWJGL bundle contract: require `liblwjgl.so` and `liblwjgl_opengl.so`; OpenAL Soft is the APK native `libopenal.so`, not a fictional `liblwjgl_openal.so` module.
- Align build script, ZIP packager, Android importer and launch preflight module matching with that contract.
- Load OpenAL Soft and LWJGL core in the reflective audio adapter; avoid duplicate `ALC.create()` and double teardown.
- Skin Studio now loads a normalized local PNG preview and maps its UV regions to a cuboid head/body/arms/legs model, with Classic/Slim and rotation controls. Legacy 64×32 skins duplicate their old right-limb UVs into modern left-limb slots so the preview has no blank arms or legs.
- Local checks still cannot replace GitHub-hosted NDK build and physical-device Minecraft gameplay verification.
