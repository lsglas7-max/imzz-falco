# IMZYY AXIS LAUNCHER LITE — v1.30.0 Runtime Lifecycle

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
