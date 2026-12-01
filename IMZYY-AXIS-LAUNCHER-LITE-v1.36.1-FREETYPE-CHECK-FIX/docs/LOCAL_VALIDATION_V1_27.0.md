# Local validation — v1.27.0

This report records tests actually executed in the preparation sandbox. It is not a GitHub Actions result, Android APK build, or physical-device test.

## Passed

| Check | Result | Notes |
|---|---|---|
| `python3 scripts/clean_format.py --check` | PASS | Source formatting check. |
| `python3 scripts/verify_gradle_bootstrap.py` | PASS | Gradle 9.9.3 pin/checksum and AGP compatibility checks. |
| `python3 scripts/verify_project.py` | PASS | Static project, metadata, source inventory and workflow verification. |
| Python unit tests | PASS | 27 tests across `test_audit_android_native_stack.py`, `test_gradle_bootstrap.py`, `test_android_lwjgl_bundle_packager.py` and `test_native_stack_claims.py`; all passed in the final local run. |
| Python `py_compile` | PASS | Project scripts and tests compiled. |
| `node --check app/src/main/assets/axis.js` | PASS | Launcher UI JavaScript syntax. |
| `bash -n gradlew` | PASS | Unix bootstrap syntax. `gradlew.bat` was not run through Bash; it is a Windows batch file. |
| C++17 input-router test | PASS | Compiled with `-Wall -Wextra -Werror` and executed. |
| Java 8 runtime bridge | PASS | Compiled with `javac --release 8 -Xlint:all,-options -Werror`; class-file major version 52 confirmed. |
| Java/JNI host smoke suite | PASS | Child launch spec, event consumer, touch controller, AXIS game-loop helper, OpenAL adapter fail-closed test and native JNI smoke were executed against host test fixtures. |
| OpenAL diagnostic JNI host | PASS | Host test fixture build exercised open/status/close. Test fixtures are not APK libraries and do not implement LWJGL OpenAL. |

## Not run / not proven

- Android Gradle APK assembly, Android NDK renderer builds, APK native dependency audit and APK metadata checks: Android SDK/NDK were not installed in this sandbox; Gradle distribution download was blocked by DNS. These must be run by GitHub-hosted Actions.
- Hosted GitHub Actions: not triggered from this workspace. No CI success is claimed.
- Node invite-relay integration test: not run because `ws` was not installed and npm registry lookup failed with `EAI_AGAIN registry.npmjs.org` in this sandbox. The workflow installs the declared dependency, but its result is unknown until hosted Actions runs.
- Android device runtime import, Bionic JVM execution, LWJGL/GLFW initialization, Minecraft world render, sound, in-game touch, frame pacing, LAN join and online join: not run on a device.

## Exact local test commands

```bash
python3 scripts/clean_format.py --check
python3 scripts/verify_gradle_bootstrap.py
python3 scripts/verify_project.py
python3 -m unittest tests/test_audit_android_native_stack.py tests/test_gradle_bootstrap.py tests/test_android_lwjgl_bundle_packager.py tests/test_native_stack_claims.py -v
python3 -m py_compile scripts/clean_format.py scripts/verify_project.py scripts/verify_gradle_bootstrap.py scripts/audit_android_native_stack.py scripts/package_android_lwjgl_bundle.py tests/test_audit_android_native_stack.py tests/test_gradle_bootstrap.py tests/test_android_lwjgl_bundle_packager.py tests/test_native_stack_claims.py
node --check app/src/main/assets/axis.js
bash -n gradlew
g++ -std=c++17 -Wall -Wextra -Werror -pthread -Iapp/src/main/cpp tests/axis_input_router_test.cpp -o /tmp/axis-input-router-test
/tmp/axis-input-router-test
```

The Java/JNI smoke compilation commands are maintained in `.github/workflows/android.yml`; the same host-side steps were executed manually in the preparation sandbox. This report deliberately does not label any of these checks as hosted CI or device verification.
