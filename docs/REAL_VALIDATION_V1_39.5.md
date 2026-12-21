# AXIS v1.39.5 — gameplay gate hardening validation

Date: 2026-12-19

## Scope of this release

This is a strictness and launch-status correction release. It does not convert the current source into a verified fully playable Minecraft launcher. It prevents unsupported runtime combinations from progressing and stops the app from claiming a Minecraft world is running merely because the game main entry point was called.

## Source changes

- The Minecraft renderer selector now exposes only `auto`, `mobileglues`, and `gl4es`.
- The Java launch builder and backend reject renderer values without an implemented Android Minecraft launch path. Zink, VirGL, ANGLE and native Vulkan are not selectable as game backends.
- The current Amethyst Android GLFW/native integration is pinned to LWJGL 3.3.3. Preflight now explicitly rejects LWJGL 2 and any non-3.3.3 LWJGL metadata before creating the child JVM.
- The child bootstrap reports `minecraft-main-invoked`, not `running`. This stage only means the Minecraft main entry point is being invoked; it is not proof of main menu, world rendering, mod initialization, shader compilation or frame pacing.
- The launch result carries explicit false flags for world, mods, shader and frame-time verification.
- Render scale is labelled as a saved preference only because no Minecraft framebuffer scaling hook exists.
- Release metadata is `1.39.5-gameplay-gate-hardening`, versionCode `47`.

## Host/source validation actually run

Passed:

- `python3 scripts/verify_project.py`
- `python3 scripts/verify_workflow_yaml.py .github/workflows/android.yml`
- `python3 scripts/clean_format.py --check`
- `python3 scripts/verify_gradle_bootstrap.py`
- `python3 scripts/verify_engine_components.py`
- `python3 scripts/verify_amethyst_backend.py --source-only`
- 81 Python unit tests across release hardening, loader installer pipeline, native-stack claims, child-process lifecycle, runtime bootstrap, engine integration, formatter, Gradle bootstrap, Android LWJGL packaging and Amethyst packaging.
- Java 8 `AxisLoaderInstallerRunnerSmokeTest`: 5/5 passed (installer command contract, unsupported installer rejection, exit code and timeout paths).
- Java 8 compilation of `AxisGameBootstrap.java` with warnings treated as errors.
- C++17 native input-router test.
- `node --check app/src/main/assets/axis.js`.

These are host/source checks; they do not test Android/Bionic graphics or prove that Minecraft reached a world.

## Build environment limitation

An APK build was not completed. This workspace has no configured `ANDROID_HOME`, `ANDROID_SDK_ROOT`, `ANDROID_NDK_HOME`, system Gradle, or `adb`. The Gradle wrapper tried to fetch the pinned Gradle distribution, but the runner could not resolve `services.gradle.org` (network/DNS unavailable). Therefore this release contains source, not a newly built APK.

## Remaining blockers to the requested playable target

- No Android ARM64 device proof that the embedded JRE/JLI, Bionic linker, Amethyst GLFW, LWJGL 3.3.3 and MobileGlues/GL4ES work together through the Minecraft main menu and an actual world.
- LWJGL 2 Android support is not integrated. Versions requiring it are intentionally blocked.
- Minecraft releases requiring a LWJGL version other than 3.3.3 are intentionally blocked until the exact matching Android GLFW/JNI/native backend exists.
- CurseForge imports manifests and overrides only; remote dependency resolution is not complete.
- OptiFine is imported as an installer file, not installed as a verified runtime profile. Iris/Oculus setup and shader compilation are not proven.
- Resource-pack ZIP structure is validated, but in-game selection and visual activation have not been device-tested.
- Render scale does not change the Minecraft framebuffer.
- FPS settings and `Surface.setFrameRate` are configuration/hints, not proof of stable p95/p99 frame-time or 1% lows.

## Device acceptance required before calling AXIS fully playable

1. Build the APK in the pinned Android SDK/NDK CI environment and archive its hash and build diagnostics.
2. Install on a physical ARM64 Android device; verify JRE execution, `dlopen` of every required native library and a clean cold start.
3. Launch a pinned supported Vanilla profile, confirm the main menu, create/load a world and verify touch, keyboard, camera, audio and shutdown.
4. Test Fabric, Quilt, Forge and NeoForge separately on an explicit Minecraft-version matrix. For each, verify loader logs, install a compatible test mod, confirm its initialization and visible in-game behavior.
5. Test resource-pack activation in the game UI.
6. Install Iris on supported Fabric/Quilt versions or Oculus on supported Forge/NeoForge versions; compile and run a known-compatible shader pack.
7. Measure 15 minutes of gameplay: FPS 1% lows, frame-time p50/p95/p99, thermal status, memory pressure, audio and input latency. Repeat after background/foreground and cold relaunch.

Until these checks have device evidence, v1.39.5 is a better-gated source build, not a verified full-playable release.
