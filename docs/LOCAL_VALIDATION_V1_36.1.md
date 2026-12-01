# AXIS v1.36.1 — local source validation

Release: `1.36.1-axis-jli-runtime-fix` / versionCode `41`.

## Checks completed in this workspace

- Python source/regression suite: 87 tests passed (rerun after the loader bootstrap regression assertions were added).
- `scripts/clean_format.py --check`, `verify_gradle_bootstrap.py`, `verify_project.py`, `verify_engine_components.py`, `verify_release_metadata.py`, `verify_workflow_yaml.py`, and the source-level `verify_axis_game_bridge.py` passed.
- Host native JNI library compiled with `axis_embedded_jvm.cpp` and warnings treated as errors.
- Embedded-JLI host smoke loaded test-only `libjvm.so` and `libjli.so` through the production JNI method and confirmed `JLI_Launch("-version")` returned the expected version banner.
- Java/JNI native input, IPC, OpenAL, and runtime-probe service compilation/smoke checks passed.
- The runtime archive no longer requires `bin/java` to be executable. AXIS tests the embedded Android/Bionic JLI route in a disposable app process. The native host now mirrors Amethyst/Pojav loader setup by updating Bionic’s library search path where the loader export is available, preloading the runtime’s shared modules, then loading the selected renderer and OpenAL library before JLI.
- The generated-artifact verification mode (`verify_axis_game_bridge.py --require-generated`) is a CI-stage check: it requires the pinned upstream Amethyst bridge build and generated license/manifest assets created earlier in the workflow. Those generated outputs are not committed in this source archive.

## Checks not completed here

- `./gradlew --no-daemon :app:assembleDebug` could not start: the wrapper could not resolve `services.gradle.org` (`curl: (6) Could not resolve host`). No Gradle distribution was cached in this workspace. The Android SDK was also not installed here.
- The hosted GitHub Actions workflow has not yet been executed for this patch. Its pinned source checkout, NDK cross-build, generated Android LWJGL 3.3.3 bundle, native ELF audit, APK packaging checks, and artifact upload must be confirmed by the user's Actions run.
- No physical Android device or Android emulator was attached. The host JLI smoke uses test-only Linux shared libraries and proves the JNI -> `dlopen` -> `JLI_Launch` calling path only; it does not prove Android/Bionic JRE compatibility or Minecraft gameplay. ARM64 JRE execution, GLFW/Surface/EGL, native renderer world output, OpenAL, and touch/input still require a device run.

Gameplay readiness flags remain fail-closed. Passing source checks and host test fixtures is not evidence that a Minecraft world has rendered on Android.
