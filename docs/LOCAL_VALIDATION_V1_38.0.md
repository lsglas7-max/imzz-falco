# AXIS v1.38.0 source validation

Release: `1.38.0-native-bundle-fix` / Android `versionCode 41`.

## Source basis and provenance

This release was prepared from the complete `IMZYY-AXIS-LAUNCHER-LITE-v1.37.0-AMETHYST-ANDROID-BACKEND-SOURCE.zip` archive and its supplied SHA-256 sidecar, which verified successfully (`6fb08b6f7f1cfe65d3666623c29809c489120e96b09c4e723c0003e5c00e73cd`). The conversation included only the `.sha256` sidecar for the older v1.35.2 JVM/JLI package, not that ZIP itself; this v1.38.0 archive therefore does not claim to be a direct edit of the missing v1.35.2 archive.

## Changes in this release

- Android LWJGL 3 launch arguments set `-Dorg.lwjgl.system.allocator=system`. The pinned Android/Bionic LWJGL runtime used by Amethyst also selects the system allocator because the Android build does not ship jemalloc.
- `jemalloc` remains a Mojang logical artifact but is excluded from the required Android JNI bundle module set. All other metadata-required Android LWJGL modules remain version-matched and fail-closed.
- Launch preflight and Java Core status now use the exact same native-module filter.
- The embedded LWJGL bundle is checked against the selected instance's full required module set before it is considered unnecessary. An incomplete manually imported bundle no longer prevents the APK's built-in bundle from being imported.
- Missing embedded APK bundle produces a direct packaging diagnostic; missing native modules are listed in the launch failure.
- The GitHub Actions APK verifier extracts `assets/runtime/axis-lwjgl-android-3.3.3-arm64.zip` from the completed APK and verifies manifest metadata, native file paths, ELF64/AArch64 identity, sizes and SHA-256 values.
- AXIS launcher UI, navigation, design, menu and unrelated feature source files are retained.

## Local checks

The following commands are expected to run from the extracted source root and are included in the Termux recipe:

```bash
bash scripts/verify_source_checksums.sh
python3 -m unittest tests/test_amethyst_backend_packager.py tests/test_clean_format.py tests/test_audit_android_native_stack.py tests/test_gradle_bootstrap.py tests/test_android_lwjgl_bundle_packager.py tests/test_native_stack_claims.py tests/test_engine_component_integration.py tests/test_child_process_lifecycle.py tests/test_runtime_bootstrap.py -v
python3 scripts/clean_format.py --check
python3 scripts/verify_workflow_yaml.py .github/workflows/android.yml
python3 scripts/verify_gradle_bootstrap.py
python3 scripts/verify_project.py
python3 scripts/verify_engine_components.py
python3 scripts/verify_amethyst_backend.py --source-only  # generated upstream JAR/.so files are created only in CI
```

## Verification boundary

The local validation only covers source-level logic and test fixtures. The Android/Bionic `.so` files and embedded ZIP are built from pinned upstream source in GitHub Actions, not fabricated or committed into this source archive. This workspace has not run the hosted Android SDK/NDK APK build or installed the APK on a physical device. A green APK build proves the native bundle is packaged and structurally valid; it does not prove device `dlopen`, Minecraft GLFW initialization, EGL ownership, renderer frames, audio output, or gameplay input. Those require testing on an ARM64 Android device.
