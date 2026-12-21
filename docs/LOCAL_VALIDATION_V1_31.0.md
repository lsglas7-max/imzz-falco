# Local validation — v1.31.0 Android JRE bootstrap

Validation date: 2026-11-29 (sandbox source workspace)

## Passed in this workspace

- `python3 scripts/clean_format.py --check`
- `python3 scripts/verify_workflow_yaml.py .github/workflows/android.yml` (duplicate YAML keys rejected)
- `python3 scripts/verify_gradle_bootstrap.py` (Gradle 9.9.3 / AGP 9.5.0 pin and official distribution SHA-256)
- `python3 scripts/verify_project.py` (source structure, Android manifest/XML, HTML IDs, JavaScript bridge, runtime resolver, CI metadata and native inventory)
- `python3 scripts/verify_engine_components.py` (pinned MojoExec and Android GLFW source wiring)
- Python regression suite: **52 tests passed**, including the new `tests/test_runtime_bootstrap.py` checks for the fixed Java 21 download URL/hash, redirect and size policy, ZIP/TAR.XZ parser configuration, extraction path restrictions, AArch64/Bionic/JNI validation, background execution and Java Core progress UI
- `node --check app/src/main/assets/axis.js`
- `python3 -m py_compile` for project scripts and tests
- `bash -n gradlew`
- Native C++ input-router regression executable built with `g++ -std=c++17 -Wall -Wextra -Werror -pthread` and passed
- `RuntimeArchiveManager.java` compiled with host `javac --release 17` against temporary API-shaped Android/JSON/Commons-Compress stubs. This checks Java syntax and the locally declared method contract; it is not a substitute for compiling against the actual Android and Maven dependencies.

## Not run / not proven

- Android APK build: not run successfully. `ANDROID_SDK_ROOT`, `ANDROID_HOME` and `ANDROID_NDK_HOME` are unset in this workspace. The Gradle 9.9.3 wrapper attempted to fetch its official distribution but DNS resolution for `services.gradle.org` failed.
- GitHub Actions build and artifact verification: not run from this workspace.
- Downloading the 27 MB JRE archive inside the Android app: not performed here. The fixed URL and digest are pinned in source; AXIS verifies the downloaded bytes against that digest on-device before extraction.
- Android-device `Test JVM` / `java -version`, native library loading, memory pressure and Android 14–17 behavior: not run.
- Minecraft 1.21 world rendering, real LWJGL Android/GLFW/JNI binding, `Surface`/`ANativeWindow`/EGL handoff, touch controls, OpenAL audio, multiplayer and sustained gameplay: **not verified**.

A successful JRE import is only one runtime prerequisite. The runtime metadata deliberately remains `executionVerified=false` and `launchReady=false`; the existing separate child-JVM process still lacks a proven Minecraft-owned Android GLFW/Surface/EGL integration. The Play gate must remain closed until device tests prove those components together.
