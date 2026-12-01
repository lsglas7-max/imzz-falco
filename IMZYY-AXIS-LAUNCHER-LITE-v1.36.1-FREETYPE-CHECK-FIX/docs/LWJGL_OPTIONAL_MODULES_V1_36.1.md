# LWJGL native module policy and launch diagnostics (v1.36.1 engine fix)

Device report: **Launch Minecraft** failed with "Native bundle Android/Bionic ARM64 untuk LWJGL 3.3.3 tidak tersedia".

- Minecraft 1.21 declares the LWJGL modules `core`, `glfw`, `opengl`, `openal`, `stb`, `jemalloc` and `tinyfd`. AXIS required a JNI library for every module except `glfw` and `openal`, while the pinned Android LWJGL build is only guaranteed to emit `core` and `opengl`. A bundle without `jemalloc` or `tinyfd` was therefore rejected even though neither is needed to start the game.
- `jemalloc` and `tinyfd` are now optional in `AndroidLwjglNativeBundleManager.nativeBundleRequiredModules`. `stb` stays required because Minecraft loads textures through it.
- LWJGL 3 launches now pass `-Dorg.lwjgl.system.allocator=system`, so the optional jemalloc allocator is never loaded.
- The launch error now states which JNI modules the installed bundle provides and which are missing (or that the file checksum failed, or that the APK carries no bundled archive).
- `scripts/build_android_lwjgl_bundle.sh` prints every `liblwjgl*.so` emitted by the pinned build and raises a non-failing GitHub warning when `stb`, `jemalloc` or `tinyfd` is absent. The CI job result is not changed by these warnings.
- UI, menus, features and the pinned native stack are unchanged.

Not claimed: this change was validated with the Python test suite and a Java syntax parse only. A real Minecraft world render, JVM start and audio still need an on-device run.

## FreeType source check in the pinned LWJGL build (CI failure)

- GitHub Actions step "Build and package pinned LWJGL 3.3.3 Android/Bionic ARM64 natives" failed with `sha256sum: 'freetype-$BUILD_FREETYPE_VERSION.tar.gz': No such file or directory` followed by `FreeType 2.13.2 source SHA-256 mismatch.` The tarball downloaded correctly; the pinned upstream `ci_build_android.bash` passed the file name to `sha256sum` with the variable unexpanded.
- `scripts/build_android_lwjgl_bundle.sh` now puts a `sha256sum` wrapper first on `PATH` for that one script. It only expands `$BUILD_FREETYPE_VERSION` (default 2.13.2) in arguments and checksum lists and then calls the real `sha256sum`, so the upstream hash comparison still runs and a wrong hash still fails (`tests/test_lwjgl_build_wrapper.py`).
- The full output of the LWJGL build is now saved as `axis-lwjgl-build.log` and uploaded in the build-diagnostics artifact, so a later failure can be read without copying it from the phone.
- Not claimed: the upstream script itself could not be read in this workspace, so this targets the failure shown in the log. A later step of that script could still fail; the saved log would show which one.
