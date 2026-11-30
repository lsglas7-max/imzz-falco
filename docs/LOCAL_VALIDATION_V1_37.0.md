# AXIS v1.37.0 source validation

Release: `1.37.0-amethyst-backend-integration` / Android `versionCode 40`.

## Source integration included

- The launcher UI, navigation, branding, instance manager and existing AXIS features remain AXIS-owned and unchanged.
- GitHub Actions checks out the pinned Amethyst Android source at exact commit `7eea3d49dd1e1e0ac577e5606ab5d95f2e3f42fc`, builds only the `jre_lwjgl3glfw` stub plus the Android native outputs required by the bridge, and packages only the 3.3.3 GLFW stub JAR, required ARM64 native libraries and upstream notices. The Amethyst launcher application UI/account/instance system is not copied.
- AXIS launch preflight verifies the backend manifest, JAR SHA-256/classes and ARM64 native-library manifest before constructing the Minecraft classpath.
- `MinecraftLaunchSpecBuilder` adds the version-matched GLFW compatibility JAR and excludes the desktop `lwjgl-glfw` coordinate from the Android launch classpath.
- `AxisGameSurfaceActivity` initializes the Android-side callback bridge, binds the Android `Surface` to the PojavExec bridge, forwards AXIS touch/keyboard/mouse events, and starts the embedded JLI JVM in that Surface-owning process.
- The Amethyst backend package verifier checks native ELF identity, file sizes, hashes, required bridge files, license notice and source call-chain markers.

## Validation boundary

Source package tests and static checks can be run locally. The actual Amethyst source checkout, `:jre_lwjgl3glfw:build`, ARM64 NDK output, Android Gradle APK build, ELF dependency audit and Android-device Minecraft world launch must be executed by GitHub Actions/device testing. This local source package does not include prebuilt `.so` or `.jar` binaries because those are generated from pinned upstream source during CI. A CI APK build alone is not proof of a playable world; world entry, rendering, audio and touch input must be tested on an ARM64 Android device.

## Local validation run recorded for this source package

- 62 Python source/regression tests passed in the regular test group.
- 6 Android native APK audit tests passed in a separate run (68 passing tests total across the two runs).
- Python bytecode compilation, `node --check` for the AXIS web bridge, shell syntax checks, `clean_format.py --check`, workflow YAML validation, Gradle bootstrap verification, project verification and native engine component verification passed.
- The Amethyst packager/verifier's real-artifact check is executed by the hosted workflow after it has built the pinned upstream JAR and ARM64 `.so` files. Those generated binaries are not fabricated or included in the source ZIP.
- No Android APK build or physical-device Minecraft session was performed locally. Actual `glfwInit`, EGL context creation, world rendering, audio output and gameplay input remain device/hosted-build acceptance checks.
