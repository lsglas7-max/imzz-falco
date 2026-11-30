# IMZYY AXIS LAUNCHER LITE — v1.39.0 game-native integration

AXIS remains Imzyy's launcher: the existing AXIS design, menu, navigation, launcher features and instance flows are retained. This release connects the actual Minecraft launch path to the pinned Amethyst Android GLFW/JNI bridge, Android linker namespace, embedded OpenJDK/JLI, LWJGL 3.3.3, MobileGlues/GL4ES and OpenAL Soft without importing or replacing the AXIS launcher application.

## v1.39.0 game-native integration

- `AxisGameSurfaceActivity` owns the Android `SurfaceView` and passes its `Surface` to the Amethyst `JREUtils` bridge before JLI starts.
- The Android-side Amethyst bridge receives a stable ART `Application` global reference and ART `JavaVM` pointer through `DALVIK_APPLICATION` and `DALVIK_JAVAVM`, using the same pointer format as upstream Amethyst.
- The upstream `JREUtils` wrapper loads `libexithook.so` before PojavExec/GLFW, then `setLdLibraryPath` updates Android Bionic's runtime linker namespace with the app native directory and the JRE `lib/server`, `lib/jli`, `lib`, and ARM64 subdirectories. Setting only the environment string is not treated as sufficient.
- MobileGlues is configured as the GLES 3 renderer and EGL provider; GL4ES is loaded as `libng_gl4es.so` with GLES 2 and leaves EGL ownership to Android/Amethyst.
- The embedded JLI bootstrap verifies LWJGL core/OpenGL, OpenAL Soft, the selected renderer, Amethyst GLFW classes, ART bridge handles and the Minecraft main entry point before reporting the bootstrap stage as running.
- AXIS input remains routed from the Surface-owning Activity through Amethyst `CallbackBridge`; keyboard, touch, mouse, wheel and text callbacks are not redirected to a diagnostic renderer.
- Renderer and GLFW readiness now requires both the packaged Amethyst bridge and the loaded AXIS native host, rather than counting a present JAR/library alone.
- Android app release metadata is `1.39.0-game-native-integration` / versionCode `42`; the runtime bridge and desktop module are versioned `1.39.0`.

## v1.38.0 changes (carried forward)

- Keeps AXIS UI, menus, design, instance manager and launcher features unchanged.
- Uses LWJGL's system allocator on Android/Bionic (`-Dorg.lwjgl.system.allocator=system`) because the pinned Android build does not ship a `jemalloc` JNI library. This matches the Android runtime policy used by Amethyst when jemalloc is unavailable.
- Removes `jemalloc` from required Android JNI bundle roles while retaining other Mojang-declared LWJGL modules and exact version matching.
- Uses one shared module-requirement policy for launch preflight and the Java Core status screen, preventing a verified bundle from being reported differently by the two paths.
- Checks the existing bundle against every module required by the selected Minecraft instance before deciding that the embedded APK bundle is unnecessary. An incomplete imported bundle can no longer block importing the complete built-in bundle.
- Reports missing required modules and fails with a specific diagnostic instead of a generic "bundle tidak tersedia" message.
- GitHub Actions extracts the native bundle back out of the finished APK and verifies its manifest, exact LWJGL version, ELF64/AArch64 identity, file sizes and SHA-256 values.
- Release metadata is aligned to Android `versionCode 41`, runtime bridge `1.38.0`, desktop module `1.38.0`, native stack lock and GitHub Actions artifacts.

## Runtime/build model

The source ZIP intentionally contains no fabricated `.so` or `.jar` binaries. GitHub Actions checks out pinned upstream sources, cross-builds the Android/Bionic ARM64 LWJGL natives and Amethyst bridge assets, embeds them into the APK, and verifies their manifests and ELF identities. The game path is wired in source through the Surface-owning Activity, Amethyst GLFW/JNI, Bionic linker namespace, embedded JLI, LWJGL and the selected GLES renderer. Device-side EGL initialization, world frames, input and audio remain runtime validation steps.

## Verification boundary

Source-level tests verify the JNI launch boundary, ART handle export, linker namespace path update, module filtering, bootstrap ordering, workflow structure and source checksums. This workspace cannot run the hosted Android SDK/NDK pipeline or a physical-device Minecraft session. The source wiring is in place; the final execution proof is an ARM64 device launch through EGL, actual world frames, audio and touch/keyboard/mouse gameplay.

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

See `docs/LOCAL_VALIDATION_V1_39.0.md`, `docs/THIRD_PARTY.md` and `native-stack/STACK_LOCK.json` for upstream pins, test scope and integration boundaries.

The matching Java/JNI, linker, renderer and input paths are now connected in source. A device-side world-render/audio/input test remains the final runtime acceptance check.

## CI checkout hotfix

- Amethyst is pinned to the exact upstream commit `7eea3d49dd1e1e0ac577e5606ab5d95f2e3f42fc` instead of the abbreviated `9423d60` reference.
- Amethyst submodules are fetched in a separate retryable step with diagnostics.
- Runtime/library integration, AXIS UI and launcher features are otherwise unchanged.
- See `docs/CI_AMETHYST_CHECKOUT_FIX.md` for the incident note and remaining CI/device verification gates.

Packaging the `org.lwjgl.glfw` bridge does not by itself make Minecraft's GLFW initialization playable; the game launch path must also establish the Android Surface, ART handles, Amethyst callbacks, Bionic linker namespace and renderer before invoking the Minecraft main class.
