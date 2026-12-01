# AXIS renderer selection hardening — v1.35.2 source patch

## Scope

This patch preserves the AXIS dashboard, menus, renderer page layout, instance flow, and all existing launcher feature screens. It only aligns the renderer-selection behavior with the native game-host path already present in AXIS.

## Changes

- Added a shared native renderer resolver used by embedded JLI and the child-process host.
- `auto` now resolves deterministically: MobileGlues first, then GL4ES.
- An explicit MobileGlues/GL4ES request is accepted only when that exact `.so` is readable.
- Unknown renderers (Zink, VirGL, ANGLE, direct Vulkan) or missing explicit libraries now fail closed instead of silently falling back to another renderer.
- AXIS renderer preferences can now be stored for MobileGlues/GL4ES only when the corresponding GLES requirement and the core ARM64 game host libraries (`libaxisengine.so`, `libpojavexec.so`, `libopenal.so`) are present.
- Renderer status explicitly separates a configured/selectable native path from verified Minecraft world rendering.
- The game Activity rejects unresolved renderer identifiers before the JVM is launched.
- Child-process preflight checks the requested executable before renderer selection so a missing Java path retains its precise `-ENOENT` result.
- The host-only JNI process smoke test creates a temporary readable renderer sentinel; it does not package or claim a real renderer binary.
- The renderer selection resolver has a native C++ regression test and runs in CI.

## Zalith engine reuse decision

ZalithLauncher2 uses PojavLauncher as its launch core and is distributed under GPL-3.0 with project-specific additional terms. AXIS already carries a selectively imported Amethyst/Pojav Android GLFW bridge and its own AXIS process, Surface, UI, instance, and input orchestration. Importing Zalith's launcher module wholesale would be redundant and would create branding/license obligations that conflict with the requirement to preserve AXIS identity and UI.

The mature renderer components relevant to this path are independent libraries rather than Zalith's UI: MobileGlues (LGPL-2.1) and SimpleFPEWrapper (LGPL-3.0). MobileGlues is already built by AXIS. SimpleFPEWrapper remains intentionally outside this patch because it is a separate compatibility layer, has a substantial native/dependency build, and should only be shipped after a pinned build and device-level EGL/GL validation. No unverified wrapper or placeholder binary is added.

## Validation boundary

This patch can verify resolver behavior and source contracts. It does not prove that a specific Android GPU/driver can create the Minecraft EGL context, show the title screen, enter a world, play audio, or route every touch/mouse/key event. Those require the packaged ARM64 APK and a physical-device test session. `minecraftReady` and device-verified flags must remain false until that evidence exists.
