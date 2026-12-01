# AXIS v1.32.0 local source validation

Date: 2026-11-29

## Validated in the source workspace

- Offline Python regression suite: 53 tests passed.
- `scripts/verify_project.py`: passed with release version `1.32.0-android-game-engine`, versionCode 34.
- `scripts/verify_engine_components.py`: passed; MojoExec and Android GLFW source pins are immutable and present in CMake.
- Strict workflow YAML validation: passed.
- Gradle wrapper/AGP/Gradle checksum consistency: passed.
- Python bytecode checks, launcher JavaScript syntax, shell syntax, and source formatting: passed.
- Native input-router C++ test: passed.
- Java 8 runtime bridge compilation: passed (class-file major version 52).
- Java/JNI/native input, input IPC, touch, game-loop and OpenAL boundary smoke tests: passed.
- Host-side C++ syntax compilation for the embedded JLI and Surface bridge sources: passed.

## Not validated in this environment

- Android NDK/CMake compilation of the full dependency graph (Android SDK/NDK are not installed here).
- GitHub Actions cross-build of Android/Bionic LWJGL 3.3.3 and APK assembly.
- Device `dlopen`/JLI launch of the Android Java 21 runtime.
- Minecraft 1.21 GLFW window creation, EGL renderer output, OpenAL playback, touch/camera control, and entry into a world on a physical Android ARM64 device.

The source configures the complete build path and keeps unverified gameplay capability gates fail-closed. A green source test suite is not proof of playable Minecraft; the CI APK and device test are still required.
