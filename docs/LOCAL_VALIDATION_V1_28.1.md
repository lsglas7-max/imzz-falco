# Local validation — v1.28.1

This report records checks actually executed in the preparation workspace. It is not a hosted GitHub Actions result, Android APK build, or physical-device test.

## Passed locally

| Check | Result |
|---|---|
| `python3 scripts/clean_format.py --check` | PASS |
| `python3 scripts/verify_workflow_yaml.py .github/workflows/android.yml` | PASS | YAML parses and duplicate mapping keys are rejected. |
| `python3 scripts/verify_gradle_bootstrap.py` | PASS | Gradle 9.9.3 SHA-256 pin and AGP compatibility floor verified; the Gradle distribution itself was not downloaded. |
| `python3 scripts/verify_project.py` | PASS | Project inventory, Android XML, unique UI IDs, source contracts, version metadata and workflow assertions. |
| Python unit tests | PASS | 30 tests across native ELF auditing, Gradle bootstrap, LWJGL bundle packaging and native-stack/capability claims. |
| Python `py_compile` | PASS | Project scripts and tests compiled. |
| Node syntax checks | PASS | Launcher JavaScript, invite relay server and relay test file passed `node --check`. Runtime relay tests were not run. |
| C++17 input-router test | PASS | Compiled with `-Wall -Wextra -Werror` and executed. |
| Java 8 runtime bridge | PASS | Compiled with `javac --release 8 -Xlint:all,-options -Werror`; class-file major version 52 confirmed. |
| Java/JNI host smoke suite | PASS | Child launch specification, event consumer, touch controller, game-loop helper, OpenAL adapter fail-closed behavior and native JNI/input IPC/OpenAL diagnostic boundary. Updated test proves the parent queue alone is not reported as a connected child runtime, accepted child IPC is reported separately, and a disconnected child socket clears the status. Uses host test fixtures, not APK libraries. |
| Bash wrapper syntax | PASS | `bash -n gradlew`. |

## Not run / not proven

- Android SDK/NDK APK assembly, CMake builds of OpenAL Soft, GL4ES and MobileGlues, APK metadata/signature checks and packaged ARM64 ELF audit. No Android SDK/NDK is installed in this preparation workspace, and the Gradle wrapper could not download Gradle 9.9.3 because DNS could not resolve `services.gradle.org`.
- Node invite-relay runtime integration tests; the `ws` package was not installed in this offline environment. GitHub Actions installs the pinned package from `package.json` before running `npm test`.
- Hosted GitHub Actions. No workflow was triggered from this workspace.
- Device-side imported JRE/Bionic JVM execution, Android LWJGL/GLFW initialization, Minecraft world rendering, sound, in-game touch, frame pacing or multiplayer join.
- Zink/Mesa Android integration or VirGL QEMU/virtio-GPU guest-host transport.

The new workflow validates YAML with duplicate-key rejection, captures both the Gradle wrapper/bootstrap log and Gradle build output, then attempts to upload these diagnostics with `if: always()`. The debug APK and provenance artifact are only uploaded after all package, signature and native ABI checks pass.

The release changed source version to `1.28.1-input-ipc-accuracy` / versionCode 30. The native-stack capability audit is `docs/NATIVE_INTEGRATION_AUDIT_V1_28.1.md`.
