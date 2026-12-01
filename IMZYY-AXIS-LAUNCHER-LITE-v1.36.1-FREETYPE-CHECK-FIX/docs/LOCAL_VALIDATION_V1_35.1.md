# AXIS v1.35.1 local validation

## Root cause and correction

The failed GitHub Actions run checked out pinned LWJGL source into `third_party/lwjgl3-android` before running `scripts/clean_format.py --check`. The formatter recursively scanned that upstream repository and reported thousands of vendor files as if they were AXIS-owned source files. This did not indicate thousands of defects in AXIS code.

The formatter now excludes `third_party/` and `vendor/` directories. AXIS-owned files remain included in formatting checks. The project also ignores `/third_party/` in Git because the directory is created as a temporary CI checkout and is not part of the AXIS source archive.

## Regression protection

- Added `tests/test_clean_format.py` to verify checked-out upstream files in `third_party/lwjgl3-android` are excluded.
- Added a second test proving project-owned files remain discoverable by the formatter.
- Included the new test in GitHub Actions' unittest command and Python bytecode compilation step.
- Included the test and formatter exclusion contract in `scripts/verify_project.py`.

## Follow-up Gradle diagnostic (v1.35.1)

The uploaded Gradle diagnostic ZIP showed that Android Java compilation completed and 24 of 25 app unit tests passed. The sole failing assertion was `MinecraftLaunchSpecBuilderTest.resolvesNativeModulesFromMojangLibraryCoordinates`, at line 122, which expected the Mojang-declared logical module `glfw` to remain in the resolved module set.

The implementation had incorrectly dropped `glfw` before returning that logical set. The downstream `AndroidLwjglNativeBundleManager.nativeBundleRequiredModules()` already owns the correct platform split: it removes `glfw` and `openal` from the mandatory LWJGL JNI bundle roles because `libglfw.so` and `libopenal.so` are supplied separately by AXIS. The v1.35.1 fix therefore restores `glfw` to the logical metadata set and adds `AndroidLwjglNativeBundleManagerTest` to lock down the separate-platform-library rule. It does not add or require `liblwjgl_glfw.so`.

## Checks completed in this workspace

- Python regression suite: **62 tests passed** after the module-resolution correction.
- Project and workflow structural validators: passed.
- Source checksum verification: passed.

- Python regression suite: **62 tests passed**.
- `scripts/clean_format.py --check`: passed.
- GitHub Actions YAML duplicate-key validation: passed.
- Gradle wrapper/AGP version and distribution SHA-256 pin validation: passed.
- Project structure, release metadata, XML/HTML IDs, engine component and workflow contract validation: passed.
- Python compilation for validation scripts/tests: passed.
- `node --check app/src/main/assets/axis.js`: passed.
- `bash -n gradlew` and `bash -n scripts/build_android_lwjgl_bundle.sh`: passed.

## Not verified here

- The complete hosted GitHub Actions run has not yet been executed against the repository after this fix.
- No APK build is claimed from this workspace; a green hosted Gradle/Android build is still required.
- Minecraft 1.21 world rendering, GLFW initialization, touch delivery, OpenAL playback and real-device performance still require installation and testing on the target Android device.

The v1.35.1 change fixes both the source-formatting failure and the exact native-module unit-test failure identified in the uploaded Actions diagnostic. It does not mask errors from other steps or claim an APK is ready before CI proves it.
