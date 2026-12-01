# AXIS v1.36.3 — local source validation

Release: `1.36.3-pinned-build-libffi-fix` / versionCode `43`.

## Checks completed in this workspace

- Python source/regression suite: 98 tests passed (rerun after the loader bootstrap regression assertions were added).
- `scripts/clean_format.py --check`, `verify_gradle_bootstrap.py`, `verify_project.py`, `verify_engine_components.py`, `verify_release_metadata.py`, `verify_workflow_yaml.py`, and the source-level `verify_axis_game_bridge.py` passed.
- Host native JNI library compiled with `axis_embedded_jvm.cpp` and warnings treated as errors.
- Embedded-JLI host smoke loaded test-only `libjvm.so` and `libjli.so` through the production JNI method and confirmed `JLI_Launch("-version")` returned the expected version banner.
- Java/JNI native input, IPC, OpenAL, and runtime-probe service compilation/smoke checks passed.
- The runtime archive no longer requires `bin/java` to be executable. AXIS tests the embedded Android/Bionic JLI route in a disposable app process. The native host now mirrors Amethyst/Pojav loader setup by updating Bionic’s library search path where the loader export is available, preloading the runtime’s shared modules, then loading the selected renderer and OpenAL library before JLI.
- The generated-artifact verification mode (`verify_axis_game_bridge.py --require-generated`) is a CI-stage check: it requires the pinned upstream Amethyst bridge build and generated license/manifest assets created earlier in the workflow. Those generated outputs are not committed in this source archive.

## Checks not completed here

- `./gradlew --no-daemon :app:assembleDebug` could not start: the wrapper could not resolve `services.gradle.org` (`curl: (6) Could not resolve host`). No Gradle distribution was cached in this workspace. The Android SDK was also not installed here.
- The hosted GitHub Actions workflow has not yet been executed for this patch. Its pinned source checkout, NDK cross-build, generated Android LWJGL 3.3.3 bundle, native ELF audit, APK packaging checks, and artifact upload must be confirmed by the user's Actions run.
- No physical Android device or Android emulator was attached. The host JLI smoke uses test-only Linux shared libraries and proves the JNI -> `dlopen` -> `JLI_Launch` calling path only; it does not prove Android/Bionic JRE compatibility or Minecraft gameplay. ARM64 JRE execution, GLFW/Surface/EGL, native renderer world output, OpenAL, and touch/input still require a device run.

Gameplay readiness flags remain fail-closed. Passing source checks and host test fixtures is not evidence that a Minecraft world has rendered on Android.

## v1.36.3 pinned Android LWJGL build correction

- The upstream pinned `ci_build_android.bash` configures libffi in its source directory but copied the archive from an assumed triplet-specific path. AXIS patches this one copy step in the disposable CI checkout to locate the actual `.libs/libffi.a` output and fails with a focused diagnostic if it is absent.
- Added a regression test that executes the same archive lookup against a fixture matching the libtool output layout.

## v1.36.3 LWJGL APK bundling regression fix

- The application no longer treats the built-in LWJGL 3.3.3 archive as an optional asset during launch. If the APK is missing the asset, the launch diagnostic now identifies an APK packaging defect instead of asking the user to import a bundle manually.
- The Gradle `preBuild` task fails when the generated Android/Bionic ARM64 LWJGL 3.3.3 archive or its required core/OpenGL + FreeType/Shaderc manifest entries are missing. The build wrapper rewrites the pinned source checkout’s mutable Shaderc `latest` URL to release `0.0.2` and verifies its archive SHA-256; it also verifies the FreeType 2.13.2 source archive SHA-256 before compiling it.
- GitHub Actions verifies the finished APK contains `assets/runtime/axis-lwjgl-android-3.3.3-arm64.zip`, then validates the nested ZIP, exact Android/Bionic ARM64 manifest, required modules, ELF64/ET_DYN/AArch64 headers, file sizes and SHA-256 values. The asset is included in release provenance.
- Added regression tests for absent APK assets, version mismatches, missing OpenGL, missing platform dependencies, tampered native-library bytes, and pinned Shaderc source provenance.

The APK/package verifier is source- and fixture-tested in this workspace. The real Android/Bionic libraries are generated only by the pinned GitHub Actions cross-build; this sandbox did not run the Android SDK/NDK build or install the APK on a physical device. Therefore it does not claim the native bundle loaded on the user's phone or that Minecraft rendered a world.
