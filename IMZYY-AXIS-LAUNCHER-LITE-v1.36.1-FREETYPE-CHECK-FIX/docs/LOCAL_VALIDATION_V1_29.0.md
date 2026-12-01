# Local validation — v1.29.0

This report records only checks executed in the source-editing workspace. It does not report a hosted GitHub Actions result, Android APK build, or physical-device gameplay test.

## Passed locally

| Check | Result |
|---|---|
| `python scripts/clean_format.py --check` | PASS |
| `python scripts/verify_workflow_yaml.py .github/workflows/android.yml` | PASS; duplicate YAML keys are rejected. |
| `python scripts/verify_gradle_bootstrap.py` | PASS; Gradle 9.9.3 checksum pin and AGP compatibility metadata verified. The distribution itself was not downloaded. |
| `python scripts/verify_engine_components.py` | PASS; immutable MojoExec/Android GLFW pins, CMake targets and JNI declaration files checked. |
| `python scripts/verify_project.py` | PASS; project inventory, XML, UI IDs, source contracts, release metadata and workflow assertions. |
| Python unit tests | PASS; 36 tests covering native ELF auditing, Gradle bootstrap, LWJGL bundle packaging, engine capability claims and the new native component integration. |
| Python `py_compile` | PASS for the project scripts and tests. |
| `node --check app/src/main/assets/axis.js` | PASS. |
| `bash -n gradlew` | PASS. |
| C++17 input-router test | PASS; compiled with `-Wall -Wextra -Werror` and executed. |
| New MojoExec/GLFW Java JNI declarations | PASS; compiled with host `javac --release 17` using a compile-only `android.view.Surface` stub; `javap -s` descriptors inspected. |

## Not run / not proven

- Android Gradle APK assembly and NDK CMake compilation of the fetched MojoExec and GLFW repositories. The editing environment did not have the Android SDK/NDK toolchain and could not fetch Gradle/upstream sources over its network.
- The full combined Java/JNI child-host smoke command; the aggregate host command exceeded the local execution time limit. The focused JNI binding compilation above did complete.
- Hosted GitHub Actions. No run was triggered from this workspace.
- APK contents, signed APK provenance, actual `dlopen` of the newly built libraries, and Android device runtime behavior. The workflow is configured to check these after a hosted build.
- Minecraft world rendering, in-game joystick/camera/actions, LWJGL OpenAL, Zink/Mesa, VirGL/QEMU transport, frame pacing or LAN/online multiplayer.

A source pin is not a successful build; a successful build is not proof of APK packaging; a packaged library is not proof that the child Minecraft JVM loaded it; and loading a library is not proof of playable gameplay.
