# Native integration audit — v1.29.0

Release label: `1.29.0-mojo-native-components`
Target: Android ARM64 / Bionic (`arm64-v8a`)

## What was brought into AXIS

AXIS now builds two small upstream native components as dependencies. The launcher application, account manager, instance management, and UI from MojoLauncher are not copied. The existing AXIS screen and application identity remain the product shell.

| Component | Source/pin | Release state | Remaining limit |
|---|---|---|---|
| MojoExec Android helper + matching Java JNI declaration class | `MojoLauncher/mojoexec` commit `9ec4b836e93900135bad823eaac16ebc81cf6b98` | Pinned in CMake; builds `libmojoexec.so`, `liblinkerhook.so`, `libfopenhook.so` for Android ARM64 when hosted CI runs | No Zink/Mesa driver is included. Custom Vulkan-driver support is a loader mechanism only. APK packaging must be proven by the hosted workflow. |
| Real Android `libglfw.so` + Java JNI callback contract | `MojoLauncher/glfw` commit `7a6c6ceb51f20cd0db84dec2914ac1a0237051f6` | Pinned in CMake; compiles the Android platform source into `libglfw.so` | Not connected to the separately `fork/exec`-launched Minecraft JVM. LWJGL's matching Android Java/JNI bindings and a same-process Surface/runtime architecture are still needed. |
| GL4ES | `ptitSeb/gl4es` tag `v1.1.6` | Existing source build definition | Minecraft window/runtime consumption not verified. |
| MobileGlues | commit `18b34b07966bf25d62135549f5fd272ad21b8680` | Existing source build definition | Minecraft window/runtime consumption not verified. |
| OpenAL Soft | commit `dc7d7054a5b4f3bec1dc23a42fd616a0847af948` | Existing source build definition and AXIS diagnostic host | LWJGL OpenAL Java/JNI pair still absent. |

## Requirement-by-requirement tracking

- **LWJGL 2 and LWJGL 3 Android ARM64/Bionic:** Android Java and matching native JNI distributions are not yet integrated.
- **Real Android `libglfw.so`:** the native backend is now source-pinned and configured to build; child-JVM window use is not yet integrated.
- **Zink/Vulkan:** MojoExec driver-loader helpers exist in the source build; Mesa Zink remains absent.
- **VirGL:** QEMU and virtio-GPU guest/host transport remain absent.
- **LWJGL OpenAL binding:** OpenAL Soft alone does not provide the LWJGL binding.
- **Replace Mojang desktop natives:** a complete Android/Bionic replacement set is still required.
- **Attach touch overlay:** overlay and IPC remain separate from Minecraft's actual GLFW window.
- **FPS pacing, VSync and render scale:** Minecraft's render loop and framebuffer do not yet consume the saved settings.
- **Join LAN and online multiplayer:** launch-address handoff exists, but no running Android game join was verified.

The APK Java source now includes the corresponding `git.artdeell.mojoexec.MojoExec` and `git.artdeell.dnbootstrap.glfw.GLFW` JNI declaration/callback classes. They are deliberately not auto-loaded on launcher startup, and are not yet hosted by the child Minecraft JVM.

## Requested components that are still not complete

- **LWJGL 2/3 Android/Bionic:** no complete version-matched Android Java classes and native JNI modules are built into this release. A native GLFW library alone is not the LWJGL GLFW module.
- **Minecraft-owned GLFW window and touch:** the current game launcher still starts a separate Bionic JVM process. The `ANativeWindow` and Java `Surface` held by the launcher process cannot be assumed to appear in that child process. The existing IPC queue is not a substitute for a real LWJGL window callback path.
- **Zink/Vulkan:** MojoExec can load a custom Vulkan driver and isolate namespaces. It does not build Mesa, Gallium, Zink or a device-compatible Vulkan driver.
- **VirGL:** no QEMU guest, virtio-GPU transport, or guest/host renderer path is included. This is not a direct mobile GLES fallback.
- **Native Mojang Android/Bionic:** desktop Mojang native classifiers remain excluded. Required libraries must be rebuilt or supplied as verified Android/Bionic ARM64 modules with compatible JNI exports.
- **LWJGL OpenAL:** OpenAL Soft is not `liblwjgl_openal.so` and is not a replacement for the matching LWJGL Java/JNI layer.
- **FPS/VSync/render scale and multiplayer:** preferences and launch handoff exist, but Minecraft's real render loop and live game process have not consumed or verified them.

## Build evidence policy

The GitHub Actions workflow checks the exact source revisions, requires the five AXIS/renderer libraries plus the new GLFW/MojoExec libraries in the APK, audits every packaged ARM64 ELF dependency, and records SHA-256 hashes. This repository-edit session did not execute the hosted workflow or build an APK. Therefore these dependencies are **source-pinned and build-configured**, not yet reported as hosted-CI-built, APK-packaged, device-loaded, or gameplay-tested.

See `native-stack/STACK_LOCK.json` and `docs/FEATURE_MATRIX.md` for the detailed module inventory.
