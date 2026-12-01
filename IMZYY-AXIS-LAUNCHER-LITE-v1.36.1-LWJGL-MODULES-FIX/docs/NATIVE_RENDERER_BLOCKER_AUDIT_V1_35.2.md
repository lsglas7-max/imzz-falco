# Native renderer integration audit — AXIS v1.35.2

## Scope and conclusion

This is a static source audit of the AXIS v1.35.1 project carried forward into the v1.35.2 build-hardening update. No new renderer runtime was declared integrated in v1.35.2. The launcher UI, application shell, instance manager, and AXIS-owned runtime coordinator remain the project owners.

**Conclusion: Minecraft Java rendering is not yet proven playable.** The archive contains source-build definitions and Android adapters, but the standard Minecraft LWJGL window contract is not demonstrated end-to-end on a device. A successful source check or APK build alone does not prove a world can render.

## What the source currently contains

| Layer | Source evidence | What this does not prove |
|---|---|---|
| AXIS UI and launcher | `app/src/main/assets/index.html`, `axis.css`, `axis-premium.css`, `axis.js`, `MainActivity.java` | Does not prove game renderer readiness. These files remain AXIS-owned and were not replaced. |
| Game Surface / Activity | `AxisGameSurfaceActivity` owns a `SurfaceView`, validates the launch request, attaches the native surface, and starts the embedded JLI host. | Does not prove Minecraft's LWJGL classes use the same window/context correctly. |
| Android GLFW platform | Pinned Mojo Android GLFW source builds `libglfw.so`; host Java bindings are under `git.artdeell.dnbootstrap.glfw`. | A platform GLFW library and AXIS host callback class are not by themselves proof of the exact Java `org.lwjgl.glfw` JNI ABI Minecraft loads. |
| LWJGL 3 | CI cross-builds the pinned Android/Bionic LWJGL fork. The required packaged JNI roles are `core` and `opengl`; the build script treats `liblwjgl_glfw.so` as optional if upstream emits it. | The source does not show an always-present, version-matched `org.lwjgl.glfw` Android Java/JNI implementation proven against a Minecraft client. |
| MobileGlues | Pinned source is fetched and configured to build `libmobileglues.so`; the game bootstrap selects it and calls the MojoExec EGL preparation path. | Packaging and selecting a DSO do not prove that the Minecraft GL loader resolved every symbol, that the correct context is current, or that a frame reached the Android Surface. |
| GL4ES | Pinned v1.1.6 source is built as `libGL.so` for the legacy GLES2 path. | This is a compatibility layer for legacy OpenGL calls, not a replacement for a missing LWJGL/GLFW window bridge. |
| OpenAL Soft | Pinned source is built as `libopenal.so`; the runtime bridge contains an LWJGL/OpenAL adapter. | Device audio initialization and shutdown from an actual Minecraft world are not verified. |
| Input | AXIS has native input IPC, a Java event consumer, and an Android overlay/keyboard/mouse input path. | A connected IPC queue does not prove events are reaching Minecraft's actual GLFW window callbacks. |
| Vulkan | AXIS has a capability probe and MojoExec driver-loading helpers. | Mesa Zink is not included as a complete Android runtime in this release. The probe is not a Zink renderer. |
| VirGL | No QEMU guest/virtio-GPU transport is included. | VirGL is not available. |

## Fail-closed status

`AxisBackend` deliberately reports `minecraftExecution=false`, `minecraftGameLifecycleIntegrated=false`, `lwjglCompatibilityLayer=false`, `rendererAdapters=false`, `multiplayerJoin=false`, and `inGameControls=false` where end-to-end support is not demonstrated. These flags must not be flipped merely to remove a warning from the dashboard.

The v1.35.2 dashboard wording is clearer but keeps the same AXIS UI layout. It states that the AXIS Android runtime host is available while the Minecraft LWJGL window bridge remains unverified.

## Required acceptance gates before calling the launcher playable

1. Provide the exact Android `org.lwjgl.glfw` Java/JNI contract for each supported LWJGL major/version, including callbacks, EGL context creation, resize, focus, close, and Surface recreation.
2. Prove that Minecraft's own `org.lwjgl.glfw.GLFW` initialization resolves to the intended Android implementation; do not infer this from the presence of `libglfw.so` alone.
3. Load the selected MobileGlues or GL4ES path within the game-owned context and verify symbol resolution, context-current behavior, buffer swap, resize, pause/resume, and renderer shutdown.
4. On an ARM64 Android device, launch an instance, reach the title screen, create/open a world, render continuously, move/look/jump, use keyboard and mouse, hear audio, background/resume, stop, and relaunch.
5. Test at least one legacy LWJGL 2 client and one modern LWJGL 3 client before claiming broad version compatibility. Unsupported versions must fail with a precise diagnostic before the game process is started.
6. Run sustained sessions and inspect logcat/JVM/native logs for native crashes, ANRs, memory growth, EGL context loss, and audio leaks.

## Selective integration policy

AXIS remains the engine and launcher. A small upstream component may be adopted only when its API contract solves one of the gates above. Do not import another launcher's UI, account manager, instance manager, or full runtime by default. Record the upstream commit, license, patch set, and ABI tests for every adopted component.
