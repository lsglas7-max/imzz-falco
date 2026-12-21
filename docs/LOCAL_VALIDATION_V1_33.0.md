# AXIS v1.33.0 local source validation

Date: 2026-11-29

## Validated in the source workspace

- Python offline regression suite includes tests for the Android LWJGL GLFW module rule, automatic FPS toggle wiring, and the existing runtime/native/asset safeguards.
- Java host-runnable `MinecraftPerformanceOptimizerTest` checks Low, Balanced, High, and Thermal Safe selection plus high-refresh FPS caps and managed option keys.
- `scripts/build_android_lwjgl_bundle.sh` no longer treats `liblwjgl_glfw.so` as a required output. The app CMake separately builds an Android `libglfw.so`, while the replacement `org.lwjgl.glfw` Java/JNI compatibility layer and actual Minecraft GLFW initialization remain unverified. The LWJGL bundle still requires core, OpenGL and OpenAL JNI modules.
- `scripts/verify_project.py`, `scripts/verify_engine_components.py`, strict workflow YAML validation, JavaScript syntax, source formatting, and native input-router tests are run before packaging. `scripts/verify_source_checksums.sh` verifies the archive's source manifest after extraction.
- Automatic graphics profile is applied to Minecraft `options.txt` during launch preflight. Profile restore is key-scoped, preserving options unrelated to AXIS's managed settings.

## Not validated in this environment

- Android NDK/CMake compilation of the full dependency graph and the pinned Android/Bionic LWJGL build in hosted GitHub Actions.
- APK assembly, installation, and Android package/device validation.
- Device `dlopen`/JLI launch of Android Java 21, Minecraft GLFW window creation, EGL renderer output, OpenAL playback, touch/camera control, and entry into a world on physical ARM64 hardware.
- Actual frame-time/FPS improvement on the target phone. The automatic profile modifies Minecraft settings before client/world load; it does not currently change the Minecraft render loop dynamically.

A passing source test suite or green APK build does not by itself certify playable Minecraft or prove that all stutter is gone. The exact Android device and Minecraft version must be tested.
