# AXIS v1.40.0 — Pojav/Amethyst engine-only Surface host validation

## Scope

This release keeps the AXIS launcher screens, menus, navigation, instance manager and touch overlay. It does not copy Zalith Launcher 2 UI or import the full Zalith/Amethyst launcher application.

Zalith Launcher 2 documents PojavLauncher as its core launching engine and Jetpack Compose/Material 3 as its UI. The selected public Android engine lineage used here is Amethyst-Android, a PojavLauncher fork. AXIS adapts the Surface/GLFW lifecycle into `AxisPojavEngineHost`; it does not transplant `Tools.launchMinecraft()` or the full upstream Java launch/support graph.

Upstream references:
- Zalith Launcher 2 README: https://github.com/ZalithLauncher/ZalithLauncher2/blob/main/README_EN_US.md
- Amethyst-Android (PojavLauncher fork): https://github.com/AngelAuraMC/Amethyst-Android
- Amethyst `MinecraftGLSurface` lifecycle: https://github.com/AngelAuraMC/Amethyst-Android/blob/v3_openjdk/app_pojavlauncher/src/main/java/net/kdt/pojavlaunch/MinecraftGLSurface.java
- Amethyst license: https://github.com/AngelAuraMC/Amethyst-Android/blob/v3_openjdk/LICENSE

## Source changes

- Added `AxisPojavEngineHost` to own Android `Surface` retention, Bionic linker path setup, Activity binding, PojavExec/GLFW bridge initialization, initial/updated dimensions, cursor handoff, Surface rebind and teardown.
- The first bridge bind is marshalled to Android's main thread to follow the upstream Surface callback-thread pattern. The embedded JLI/Minecraft process remains on AXIS's bootstrap worker thread.
- `AxisGameSurfaceActivity` delegates Surface/GLFW setup and release to the host; the AXIS visual activity, in-game input overlay and app navigation remain AXIS-owned.
- Partial native-window setup and partial Activity-binding failures now attempt rollback. The host has an explicit state for a bridge-window setup that may have partially allocated before throwing.
- Android app, runtime bridge, desktop backend and CI desktop JAR paths are aligned to `1.40.0` / versionCode `50`.
- Amethyst license metadata is recorded as GNU LGPL version 3 (LGPL-3.0-only) and the existing build keeps the upstream license notice. Zalith Launcher 2 is GPL-3.0 with additional Section 7 terms; no Zalith source/UI is copied into this release.

## Tests run

- `AxisPojavEngineHostTest`: 8/8 host-JVM lifecycle cases passed (ordering, resize, destroy/rebind, Surface rejection, partial GLFW setup rollback, partial Activity bind rollback, idempotent close).
- 53 targeted Python tests passed for Amethyst packaging, engine wiring, release gates, native-stack claims and child-process lifecycle.
- 45 targeted Python tests passed for LWJGL packaging, formatting, preflight/quota safety, Gradle bootstrap, loader installer and runtime archive handling.
- 6 native ELF audit unit tests passed when run independently.
- `verify_project.py`, workflow YAML validation, native component verification, Amethyst source-only verification, Gradle bootstrap verification and format check passed.

These are source/host tests. They do not create Android EGL, load Bionic libraries on a device, launch Minecraft or render a world.

## Explicitly not verified

- Android APK build/signing/install; `ANDROID_HOME` and `ANDROID_SDK_ROOT` are unset in the workspace, and `adb`/`sdkmanager` are unavailable.
- Real ARM64 `dlopen` of PojavExec/GLFW/JLI and EGL context creation.
- Minecraft Vanilla main menu or single-player world rendering.
- Actual in-game touch, keyboard, mouse and audio playback.
- Fabric, Quilt, Forge or NeoForge mod initialization in a world.
- Iris/Oculus shader compilation/rendering.
- Sustained gameplay FPS, 1% low, frame-time or thermal stability.

This source package is an engine-host integration step, not a device-proven playable APK. Do not download a large Minecraft instance on the assumption that this release has already passed gameplay acceptance.
