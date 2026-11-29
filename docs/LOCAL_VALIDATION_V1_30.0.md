# Local validation — v1.30.0

This report records only checks executed in the source-editing workspace. It does not claim a hosted GitHub Actions result, an Android APK build, or physical-device gameplay.

## Implemented in source

- Added `AxisGameRuntimeService` with an AXIS-branded `LAUNCHER BY IMZYY` foreground notification, notification-channel creation, content action, and stop action.
- Added Android foreground-service permissions and the Android 14+ `specialUse` declaration/subtype.
- Added Android 13+ notification-permission request on user-initiated launch.
- Added process PID/version handoff, stop-request persistence, graceful SIGTERM, five-second SIGKILL escalation, finish notification removal, and stale state detection using the owning app PID.
- Updated `AxisBackend` launch/stop/finish flows to start/update/finish the service and defer resource cleanup while a child process is active.
- Removed unconditional input-host detach from `MainActivity.onDestroy`; backend lifecycle now owns cleanup after process completion.
- Added a close-on-exec native pipe handshake so fork/chdir/dup2/execve errors are returned before a PID is accepted as launched.
- Added a JNI smoke case requiring a missing executable to return `-ENOENT`.

## Local checks to run

- `python scripts/clean_format.py --check`
- `python scripts/verify_workflow_yaml.py .github/workflows/android.yml`
- `python scripts/verify_gradle_bootstrap.py`
- `python scripts/verify_project.py`
- `python scripts/verify_engine_components.py`
- `python -m unittest tests/test_audit_android_native_stack.py tests/test_gradle_bootstrap.py tests/test_android_lwjgl_bundle_packager.py tests/test_native_stack_claims.py tests/test_engine_component_integration.py tests/test_child_process_lifecycle.py -v`
- `g++` JNI host smoke build and Java `AxisNativeEngineJniSmokeTest` run as defined in `.github/workflows/android.yml`.

## Results recorded in this workspace

- 43 Python unit tests passed across the native audit, Gradle bootstrap, LWJGL bundle packager, native-stack claims, engine component integration and child-process lifecycle suites.
- Strict workflow YAML validation passed with duplicate-key rejection.
- Project structure/version checks and native engine component checks passed.
- Java 8 runtime bridge compilation passed.
- C++17 JNI host library compilation passed with `-Wall -Wextra -Wformat=2 -Wshadow -Werror`.
- Java/JNI smoke checks passed, including the negative `execve` test that requires a missing binary to return `-ENOENT` and the input IPC/OpenAL smoke.
- `AxisGameRuntimeService`, `AxisJvmHost` and their JNI dependencies compiled with temporary Android API stubs. This is a syntax/API-shape check, not an Android SDK build.
- JavaScript syntax, Python bytecode compilation, shell syntax, and source formatting checks passed.

## Not verified in this workspace

- Android Gradle/AGP build and NDK compilation, because Android SDK/NDK are not installed in the editing environment and network access is unavailable for the Gradle distribution/upstream dependencies.
- Hosted GitHub Actions and APK artifact packaging.
- Real notification visibility on Android 13/14/15/16, permission-denial behavior, foreground-service survival, and notification stop action on the Galaxy A07.
- Real Bionic JVM and Minecraft process start, successful Minecraft rendering, GLFW input delivery, OpenAL, Zink, VirGL or multiplayer gameplay.

The local source checks are not substitutes for hosted APK assembly and device testing.
