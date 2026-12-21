# AXIS v1.39.1 frame-pacing integration validation

Release: `1.39.1-frame-pacing-integration` / Android `versionCode 43`.

## Frame-pacing changes

- The selected per-instance FPS cap and VSync state are merged into the automatic resource/thermal profile, rather than being overwritten by the profile defaults.
- When automatic performance is disabled, AXIS restores the prior managed quality options and writes only `maxFps` and `enableVsync` to the Minecraft `options.txt` file. Unrelated options remain untouched.
- The FPS target is included in the private game launch request and passed to `Surface.setFrameRate()` on Android 11+ for display-mode selection. This is a hint to SurfaceFlinger, not a hard FPS cap or proof of smooth frame delivery.
- `renderScale` remains a saved preference. A Minecraft framebuffer/render hook is not part of this release.

## Local checks

- 74 Python unit tests passed across the Amethyst packager, clean-format rules, Android ELF audit, Gradle bootstrap, LWJGL native bundle packager, native stack claims, engine integration, child-process lifecycle and runtime bootstrap.
- `scripts/clean_format.py --check` passed.
- `scripts/verify_workflow_yaml.py .github/workflows/android.yml` passed.
- `scripts/verify_gradle_bootstrap.py` passed.
- `scripts/verify_project.py` passed for release `1.39.1-frame-pacing-integration`, versionCode `43`.
- `scripts/verify_engine_components.py` passed.
- `scripts/verify_amethyst_backend.py --source-only` passed.
- Runtime bridge Java sources compiled with `--release 8`; `AxisRuntimeBridge` and `AxisGameBootstrap` reported class-file major version 52.
- Java 17 host smoke tests passed for frame-profile settings, JLI launch arguments, GLFW event consumption, touch controls, Android game-loop pacing, OpenAL adapter behavior and Java/JNI/native input IPC.
- C++17 strict-warning syntax check passed for `axis_embedded_jvm.cpp`; native engine/process/input/OpenAL smoke library compiled and passed its host JNI smoke test.

## Not verified in this workspace

- Android SDK/NDK APK assembly and hosted GitHub Actions.
- Compilation against the Android platform SDK for `Surface.setFrameRate()`.
- Device-side Java 21 JLI launch, EGL context, LWJGL GLFW window creation, MobileGlues/GL4ES world rendering, audio, touch/mouse gameplay and long-session frame pacing.
- Zink/Mesa and VirGL/QEMU are not integrated. Render scale is not connected to Minecraft's framebuffer. LWJGL 2 Android and a complete Mojang Android/Bionic native replacement set remain incomplete.

The source checks are not a substitute for device gameplay validation. No FPS number or device-level smoothness claim is made by this report.
