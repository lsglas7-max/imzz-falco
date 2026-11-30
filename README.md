# IMZYY AXIS LAUNCHER LITE — v1.38.0 Android native bundle fix

AXIS remains Imzyy's launcher: the existing AXIS design, menu, navigation, launcher features and instance flows are retained. This release corrects Android/Bionic LWJGL 3.3.3 native-module selection and verifies that the generated native bundle is embedded in the final APK. It does not replace AXIS with another launcher application.

## v1.38.0 changes

- Keeps AXIS UI, menus, design, instance manager and launcher features unchanged.
- Uses LWJGL's system allocator on Android/Bionic (`-Dorg.lwjgl.system.allocator=system`) because the pinned Android build does not ship a `jemalloc` JNI library. This matches the Android runtime policy used by Amethyst when jemalloc is unavailable.
- Removes `jemalloc` from required Android JNI bundle roles while retaining other Mojang-declared LWJGL modules and exact version matching.
- Uses one shared module-requirement policy for launch preflight and the Java Core status screen, preventing a verified bundle from being reported differently by the two paths.
- Checks the existing bundle against every module required by the selected Minecraft instance before deciding that the embedded APK bundle is unnecessary. An incomplete imported bundle can no longer block importing the complete built-in bundle.
- Reports missing required modules and fails with a specific diagnostic instead of a generic "bundle tidak tersedia" message.
- GitHub Actions extracts the native bundle back out of the finished APK and verifies its manifest, exact LWJGL version, ELF64/AArch64 identity, file sizes and SHA-256 values.
- Release metadata is aligned to Android `versionCode 41`, runtime bridge `1.38.0`, desktop module `1.38.0`, native stack lock and GitHub Actions artifacts.

## Runtime/build model

The source ZIP intentionally contains no fabricated `.so` or `.jar` binaries. GitHub Actions checks out pinned upstream sources, cross-builds the Android/Bionic ARM64 LWJGL natives, embeds the resulting ZIP under `assets/runtime/`, and verifies that the final APK actually contains it. The Minecraft `org.lwjgl.glfw` Java compatibility layer and Android platform `libglfw.so` remain separate interfaces; a packaged library is not presented as a proven game-render path. The existing AXIS renderer libraries and selective Android bridge components remain separate dependencies.

## Verification boundary

Source-level tests verify module filtering, launch arguments, archive integrity, workflow structure and source checksums. This workspace cannot run the hosted GitHub Actions Android SDK/NDK pipeline or a physical-device Minecraft session. A green CI APK build proves packaging, not a playable world: real `dlopen`, GLFW initialization, EGL context ownership, renderer frames, audio and touch/keyboard gameplay still require an ARM64 Android device test. AXIS must not display those runtime stages as proven until they pass.

## Validate

```bash
./scripts/verify_source_checksums.sh
python3 -m unittest tests/test_amethyst_backend_packager.py tests/test_clean_format.py tests/test_audit_android_native_stack.py tests/test_gradle_bootstrap.py tests/test_android_lwjgl_bundle_packager.py tests/test_native_stack_claims.py tests/test_engine_component_integration.py tests/test_child_process_lifecycle.py tests/test_runtime_bootstrap.py -v
python3 scripts/clean_format.py --check
python3 scripts/verify_workflow_yaml.py .github/workflows/android.yml
python3 scripts/verify_gradle_bootstrap.py
python3 scripts/verify_project.py
python3 scripts/verify_engine_components.py
python3 scripts/verify_amethyst_backend.py --source-only
```

See `docs/LOCAL_VALIDATION_V1_38.0.md`, `docs/THIRD_PARTY.md` and `native-stack/STACK_LOCK.json` for upstream pins, test scope and integration boundaries.

The verified native bundle does not by itself make Minecraft's GLFW initialization playable; the matching Java/JNI window contract, EGL lifecycle and an actual device-side world-render test remain separate requirements.
