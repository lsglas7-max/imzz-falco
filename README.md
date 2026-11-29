# IMZYY AXIS LAUNCHER LITE — v1.35.1 Native Module Fix

AXIS is Imzyy’s Minecraft launcher project. This source release carries forward the Java runtime management, Minecraft instance/file installation, Android/Bionic native build pipeline, Skin Studio and per-instance automatic graphics profile work from v1.34.0.

## What's new in v1.35.1

- Fixed the Android LWJGL module-resolution regression found in the hosted Gradle diagnostic: Mojang's `org.lwjgl:lwjgl-glfw` coordinate remains in the logical module set instead of being dropped.
- The native bundle manager still removes `glfw` and `openal` from the required LWJGL JNI bundle roles because AXIS provides Android `libglfw.so` and OpenAL Soft `libopenal.so` as separate platform libraries. No desktop `liblwjgl_glfw.so` or nonexistent `liblwjgl_openal.so` is made mandatory.
- Added an Android unit regression test proving that logical GLFW/OpenAL modules are preserved while they are excluded from the JNI bundle's mandatory module set.

- Fixed the GitHub Actions formatting check that scanned thousands of upstream LWJGL files after the pinned source repository was checked out into `third_party/lwjgl3-android`.
- `scripts/clean_format.py` now excludes `third_party/` and `vendor/` from first-party formatting checks. AXIS-owned source files remain checked; vendored sources are not rewritten by the formatter.
- Added `tests/test_clean_format.py` to prove that checked-out third-party files are excluded while project-owned files are still included. The test is part of GitHub Actions unit tests and Python compilation checks.
- Added the new formatting regression test and exclusion contract to `scripts/verify_project.py`.
- Added `/third_party/` to `.gitignore` because the CI-only LWJGL checkout is external build input, not part of the AXIS source archive.

## Existing AXIS capabilities carried forward

- Minecraft release files, instances, Java runtime import and Android ARM64 JRE bootstrap.
- Android/Bionic LWJGL 3.3.3 native bundle build and validation, OpenAL Soft packaging and Android GLFW platform build.
- Compatibility boundary: the standard Minecraft client calls Java `org.lwjgl.glfw`. AXIS carries the Android `libglfw.so` platform library and input bridge, but the replacement Java/JNI LWJGL GLFW adapter is not yet proven end-to-end; fixing the source-format check does not by itself make Minecraft's GLFW initialization playable.
- Skin Studio model preview and skin import path from v1.34.0.
- Per-instance automatic graphics profile applied before Minecraft client launch.

## Verification status

This release fixes the source-formatting exclusion and the exact LWJGL metadata-module assertion failure found in the uploaded GitHub Actions diagnostics. Local source checks and regression tests can verify the formatter's exclusion policy. A green hosted GitHub Actions run and a successfully built APK are **not** claimed until this source is pushed and the actual workflow completes. Minecraft's native window/render/audio/input behavior still requires testing on the target Android device.

## Verify source checksums

After extracting the archive, run:

```bash
./scripts/verify_source_checksums.sh
```

The complete ZIP's own SHA-256 is supplied in the sibling `.zip.sha256` file.
