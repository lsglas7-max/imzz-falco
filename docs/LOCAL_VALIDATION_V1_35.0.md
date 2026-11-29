# AXIS v1.35.0 local validation

## Root cause and correction

The failed GitHub Actions run checked out pinned LWJGL source into `third_party/lwjgl3-android` before running `scripts/clean_format.py --check`. The formatter recursively scanned that upstream repository and reported thousands of vendor files as if they were AXIS-owned source files. This did not indicate thousands of defects in AXIS code.

The formatter now excludes `third_party/` and `vendor/` directories. AXIS-owned files remain included in formatting checks. The project also ignores `/third_party/` in Git because the directory is created as a temporary CI checkout and is not part of the AXIS source archive.

## Regression protection

- Added `tests/test_clean_format.py` to verify checked-out upstream files in `third_party/lwjgl3-android` are excluded.
- Added a second test proving project-owned files remain discoverable by the formatter.
- Included the new test in GitHub Actions' unittest command and Python bytecode compilation step.
- Included the test and formatter exclusion contract in `scripts/verify_project.py`.

## Checks completed in this workspace

- Python regression suite: **61 tests passed**.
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

The v1.35.0 change specifically fixes the source-formatting failure shown in the user's Actions screenshot. It does not mask errors from other steps or claim an APK is ready before CI proves it.
