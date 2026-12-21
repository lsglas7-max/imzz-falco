# AXIS v1.36.0 source validation

Release: `1.36.0-renderer-bridge-audit`
Android versionCode: `39`
Target ABI: `arm64-v8a`

## Changes

- Aligned app, runtime bridge, desktop backend, native stack lock and GitHub Actions artifact/provenance metadata to v1.36.0.
- Corrected renderer telemetry: Android platform `libglfw.so` is no longer confused with the Minecraft `org.lwjgl.glfw` Java/JNI compatibility backend.
- Kept the Minecraft renderer bridge and in-game GLFW window/touch integration fail-closed.
- Updated the Renderer page to separate `LIBRARY ONLY` from `GAME READY`.
- Added regression tests for capability flags and renderer UI status.

## Remaining integration gates

1. Provide the exact Java/JNI GLFW compatibility layer required by the Minecraft LWJGL version in the game classpath/native path.
2. Connect Minecraft's GL calls and frame lifecycle to the Android Surface/EGL context and selected GL4ES/MobileGlues backend.
3. Verify JNI symbol resolution, `glfwInit`, window creation, framebuffer swaps, input callbacks and audio on an ARM64 Android device.
4. Run the hosted GitHub Actions workflow and verify the APK artifact and APK native dependency audit.

## Validation boundary

This environment does not include Android SDK/NDK and cannot download the pinned Gradle distribution because DNS/network access is unavailable. Therefore no Android APK build or device gameplay test is claimed. Source-level tests and metadata checks are reported separately from Android build/device verification.
