# IMZYY AXIS LAUNCHER LITE — v1.30.0 Runtime Lifecycle


## v10.1.5: adaptive display, smoother motion and heavy-mod FPS mode

- The IMZYY Hub opens in **portrait orientation**. The embedded Minecraft activity keeps the upstream orientation and renderer ownership.
- Launcher Compose animations use the active display refresh rate as a window preference and quantize tween durations to whole display frames. Android still controls actual presentation timing; this is not a promise of a fixed FPS.
- The Anti drop FPS toggle now detects the number of mod JARs in the selected instance. At 100+ JARs it applies a more conservative frame cap and render/simulation distance based on the device RAM tier, and recounts after pending `.mrpack` files are applied during PLAY. With fewer mods (including vanilla), it uses a less restrictive tier/display-aware cap. Existing lower FPS/distance choices are preserved.
- Texture compression now decodes images at reduced resolution directly, avoiding the extra full-size bitmap plus scaled bitmap allocation. Animated texture files with `.mcmeta` remain excluded.
- GitHub Actions validates Python and shell syntax, checks the committed diff for whitespace errors, and includes the overlay and Gradle wrapper files in the Gradle cache key before the patcher/build steps.

FPS and compatibility still depend on the exact device, thermal limits, GPU driver, Minecraft version, renderer and mod mix. No launcher-side toggle can guarantee zero in-game bugs or stable performance for every 100+ modpack; Safe Boot and the existing recovery tools remain available when a mod conflicts.

IMZYY XL Launcher is a single Android application for **Minecraft: Java Edition**. The project embeds the complete upstream JVM/native launch stack and Minecraft game activity in the same APK. Users install and open **IMZYY XL Launcher only**; there is no second launcher APK to install or hand off to. The game activity runs as an isolated process inside the same Android application for stability, not as another launcher app.
AXIS keeps its own launcher interface and selected native engine components. This release adds an AXIS-branded Android foreground notification and hardens the lifetime of its separate Bionic child-JVM process.

## What's new in v1.30.0

- Adds the persistent Android foreground notification **LAUNCHER BY IMZYY** while a user-started Minecraft runtime is preparing or running.
- Adds a notification action to stop the game, sends a graceful stop signal first, and escalates to a forced stop after five seconds if the child does not exit.
- Prevents `MainActivity.onDestroy()` from detaching the native input host while a child JVM is intentionally kept alive by the foreground service.
- Defers backend resource shutdown until the child process monitor confirms exit and the service reports the runtime finished.
- Adds a close-on-exec pipe handshake to the native process launcher. A child `chdir`, stdio-duplication, linker or `execve` failure is now returned synchronously instead of being reported as a successful PID.
- Requests Android 13+ notification permission when the user starts Minecraft; game launch remains possible if notification permission is denied, subject to Android's foreground-service behavior.
- Bumps Android app version to `1.30.0-runtime-lifecycle` / versionCode 32 and aligns CI, desktop/runtime module metadata and provenance checks.

## Existing selected native components

AXIS still selectively uses MojoExec and the Android GLFW source component pinned in `native-stack/STACK_LOCK.json`. The other launcher's UI, account and instance manager are not imported. The Axis interface and branding remain unchanged.

## Important runtime boundary

This release improves process lifetime and failure reporting; it does **not** complete the Minecraft rendering stack. The child Minecraft JVM still does not share the Activity's `Surface`/`ANativeWindow`, and version-matched LWJGL 2/3 Android JNI, LWJGL OpenAL integration, Mesa Zink, VirGL/QEMU transport and the complete Mojang Android/Bionic native set remain incomplete. A foreground notification is not evidence that Minecraft is playable.

See `docs/RUNTIME_PROCESS_LIFECYCLE_V1_30.0.md`, `docs/LOCAL_VALIDATION_V1_30.0.md`, `docs/NATIVE_INTEGRATION_AUDIT_V1_29.0.md` and `native-stack/STACK_LOCK.json` for boundaries and test results.

## Build

Use `docs/TERMUX_GITHUB_COMMANDS.md` to push the source to the existing `lsglas7-max/imzz-falco` repository, then run **Build IMZYY AXIS Launcher Lite v1.30.0 APK** in GitHub Actions. The ZIP contains source, not a prebuilt APK. The editing environment does not have Android SDK/NDK or network access to download the pinned Gradle distribution, so no hosted Actions result or device test is claimed.
