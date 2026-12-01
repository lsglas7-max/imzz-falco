# AXIS v1.36.0 — local source validation

Release: `1.36.0-axis-native-render-integration` / versionCode `40`.

## Checks passed in this workspace

- Full Python suite: `python3 -m unittest discover -s tests -p 'test_*.py'` — 86 tests passed.
- `scripts/verify_project.py` — PASS.
- `scripts/verify_engine_components.py` — PASS.
- `scripts/verify_axis_game_bridge.py` — PASS.
- `scripts/verify_release_metadata.py` — PASS.
- `scripts/verify_workflow_yaml.py .github/workflows/android.yml` — PASS.
- `scripts/verify_gradle_bootstrap.py` — PASS; wrapper pin and distribution SHA-256 agree.
- `scripts/clean_format.py --check` — PASS.
- Native C++ input-router and renderer-selection tests — PASS.
- Runtime bridge compiled with `javac --release 8 -Xlint:all,-options -Werror`; bytecode major version 52 confirmed.
- JNI host smoke sources compiled with JDK 17 release target; Minecraft performance optimizer and child-JVM launch-argument tests — PASS.

## Checks not completed here

- `./gradlew --no-daemon :app:assembleDebug` could not start: the wrapper could not resolve `services.gradle.org` (`curl: (6) Could not resolve host`). No Gradle distribution was cached in this workspace. The Android SDK was also not installed here.
- The hosted GitHub Actions workflow was not executed from this workspace. Its pinned source checkout, NDK cross-build, generated Android LWJGL 3.3.3 bundle, native ELF audit, APK packaging checks and artifact upload must be confirmed by the user's Actions run.
- No physical Android device was attached. The ARM64 libraries, Java runtime execution, Minecraft Surface/EGL context, OpenAL playback, touch/input delivery and in-world rendering are not device-verified.

The launcher keeps gameplay readiness flags fail-closed. A passed source suite proves source contracts and test fixtures, not a playable Minecraft world.
