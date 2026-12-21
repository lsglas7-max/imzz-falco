# Engine-only adoption decision: Zalith Launcher 2 → Pojav/Amethyst

## Summary

AXIS keeps its own application identity, launcher UI, menu/navigation, instance management and launcher workflows. No Zalith Launcher 2 Compose screens, menu resources, account UI, settings UI, or proprietary User Agreement/Privacy Policy are imported.

The upstream Zalith Launcher 2 README says that Zalith Launcher 2 uses **PojavLauncher as its core launching engine** and uses Jetpack Compose/Material 3 for its UI. Therefore, there is no independent Zalith game engine module to copy while leaving the rest of Zalith untouched. The relevant reusable engine lineage is PojavLauncher; the actively developed Android source selected by AXIS is AngelAuraMC/Amethyst-Android, a PojavLauncher fork.

Sources:
- https://github.com/ZalithLauncher/ZalithLauncher2/blob/main/README_EN_US.md
- https://github.com/AngelAuraMC/Amethyst-Android
- https://github.com/AngelAuraMC/Amethyst-Android/blob/v3_openjdk/app_pojavlauncher/src/main/java/net/kdt/pojavlaunch/MinecraftGLSurface.java

## What v1.40.0 adopts

The new `AxisPojavEngineHost` is an engine-only adapter around the Android `Surface` + PojavExec/GLFW JNI lifecycle represented by upstream `MinecraftGLSurface`:

1. Retains the Android `Surface` in AXIS native code as the native-window input.
2. Applies the Bionic linker search path before the game bridge is used.
3. Binds the current Android Activity to the Pojav callback bridge and verifies the JNI bridge is initialized.
4. Calls the Pojav/Amethyst `JREUtils.setupBridgeWindow(Surface)` contract.
5. Sends initial window dimensions and cursor position into the GLFW callback bridge.
6. Forwards window resizes while the engine surface is bound.
7. Rebinds a replacement Android `Surface` after Surface recreation and releases the prior bridge/native-window references safely.
8. Marshals first Surface binding onto the Android main thread (matching the upstream callback-thread contract) while keeping JLI/game launch on the worker thread.
9. Rolls back a partially failed bridge-window setup, and releases modifiers, bridge window, native Surface and Activity reference on close.

The AXIS `AxisGameSurfaceActivity` still owns the visual Activity, status overlay and AXIS touch-controls overlay. Its Pojav engine operations now route through `AxisPojavEngineHost`; the new class itself has no launcher menu, Compose, account manager, instance manager or preference screen dependencies.

## What is deliberately not claimed

This is a selective Pojav/Amethyst **Surface/GLFW engine-host adoption**, not the full Pojav game launch engine. The AXIS launch-spec builder and embedded JLI process launcher remain in use. `Tools.launchMinecraft()` and the entire upstream Pojav Java support graph have not been transplanted.

That distinction matters: upstream `MinecraftGLSurface` is not a standalone View. It imports Pojav's `MainActivity`, `Tools`, launcher preferences, MCOptionUtils, ControlLayout, touch/gamepad/mouse processors and SDL. Upstream game launching also routes through Pojav's `Tools.launchMinecraft()` and runtime/version/profile classes. Copying just the source file would leave unresolved dependencies or require importing much of Pojav's launcher implementation. AXIS therefore adopts the narrow native-window/bridge lifecycle first, while keeping the AXIS UI untouched.

The following remain unverified on an Android device and must not be represented as complete:

- Real GLFW native window and EGL context creation by the embedded Minecraft JVM.
- Vanilla reaching the Minecraft title screen and loading a single-player world.
- Actual keyboard/mouse/touch behavior inside Minecraft (host lifecycle tests only verify bridge calls/order).
- OpenAL playback and teardown with the embedded JVM.
- Fabric, Quilt, Forge and NeoForge mod loading in gameplay.
- Iris/Oculus shader compilation and rendering.
- FPS and frame-time under a sustained gameplay session.

## Licensing and attribution

Zalith Launcher 2 is GPL-3.0 and its README contains additional Section 7 terms for distributed modified versions. AXIS does not copy Zalith Launcher 2 source or UI, so those Zalith-specific additional terms are not being invoked by this selective Amethyst integration.

Amethyst-Android is a PojavLauncher fork and publishes its source under GNU LGPL version 3 (SPDX: LGPL-3.0-only). AXIS continues to pin the upstream Amethyst commit in `native-stack/STACK_LOCK.json`, package the Amethyst LICENSE notice and retain the source provenance/commit. Any further source adoption must preserve the upstream license and notices and identify modifications. This document is a project engineering record, not legal advice.

## Validation added in v1.40.0

`AxisPojavEngineHostTest` covers eight host-side lifecycle cases:

- native Surface → linker path → Activity → JNI bridge → GLFW window initialization order;
- no JNI resize callback before a bridge is bound;
- resize callback after binding;
- Surface destruction and replacement-surface rebind;
- fail-closed behavior when native Surface retention fails;
- invalid Surface rejection before native mutation;
- rollback after partially failed GLFW bridge-window setup;
- rollback after partial Android Activity binding;
- idempotent teardown.

These tests run on the host JVM with a narrow Android `Surface`/`Activity` test stub. They validate lifecycle ordering and state management only. They do not create an Android EGL context, launch Minecraft, or prove a rendered world.
