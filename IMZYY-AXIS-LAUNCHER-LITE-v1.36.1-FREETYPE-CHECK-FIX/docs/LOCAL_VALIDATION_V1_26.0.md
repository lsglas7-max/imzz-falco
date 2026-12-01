# AXIS v1.26.0 — Local Validation Record

Date: 2026-11-29

This record separates checks that were executed in the preparation environment from checks that require GitHub-hosted Android tooling or a physical device.

## Executed successfully

- `python3 scripts/clean_format.py --check`
- `python3 scripts/verify_gradle_bootstrap.py`
- `python3 scripts/verify_project.py`
- 20 Python unit tests across the Android native-stack audit, Gradle bootstrap verifier, and Android LWJGL bundle packager.
- Python bytecode compilation for scripts and tests.
- Java 8 compilation of the child-JVM runtime bridge; bytecode major version verified as 52.
- C++17 native input-router test.
- Host JNI shared-library compile using `-Wall -Wextra -Wformat=2 -Wshadow -Werror`.
- JNI input queue, child-JVM IPC, touch event consumer, Android game-loop callback, and OpenAL JNI open/status/close smoke tests.
- Verification that the native host smoke library exports the OpenAL JNI entry points.
- Java compilation of Minecraft launch-spec and Android LWJGL bundle-manager sources against temporary Android/JSON compile stubs.
- JavaScript syntax checks for the launcher asset and invite relay sources.
- GitHub Actions YAML parse and wiring checks for the Android/JNI/OpenAL smoke build.
- `bash -n gradlew`.

The OpenAL stubs under `tests/jni-stubs/AL/` are used only by the host-JVM smoke test. The Android APK CMake build uses the pinned OpenAL Soft source dependency instead; the test stubs are not added to the APK.

## Not executed in this environment

- Full Gradle `assembleDebug`, Android lint, APK signing/zipalign verification, and packaged ARM64 ELF audit. The preparation environment has no Android SDK (`ANDROID_HOME`/`sdkmanager` unavailable) and could not complete the Gradle distribution download.
- Invite-relay `npm test`. JavaScript syntax checks passed, but `ws@8.23.1` was not installed in the sandbox; the `npm install` attempt timed out. GitHub Actions installs this pinned package before running the relay tests.
- Runtime tests on an Android ARM64 device, including Bionic JVM execution, EGL/GLFW surface ownership, real Minecraft world input/audio, Vulkan Zink rendering, and QEMU/virtio VirGL transport.

A successful GitHub Actions run and a physical-device gameplay test remain separate release checks. This local report does not claim an APK was built.
