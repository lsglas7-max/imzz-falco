# Feature matrix — v1.30.0

| Area | Status | Evidence and boundary |
|---|---|---|
| Axis Launcher UI | retained | Existing Axis HTML/CSS/JS and Android app shell are retained; no other launcher's UI is copied. |
| ARM64/Bionic child JVM | source implemented; device execution unverified | Current game host uses `/system/bin/linker64` and a separate child process; no in-process JVM migration is included in this release. |
| MojoExec | source-pinned/build-configured | CMake pins upstream Android helper and creates `libmojoexec.so`, `liblinkerhook.so`, and `libfopenhook.so`; the matching JNI declaration class is in the app source. Hosted CI/APK/device validation remains pending. |
| Android GLFW native platform | source-pinned/build-configured | CMake pins MojoLauncher GLFW fork with `GLFW_BUILD_ANDROID=ON`, X11/Wayland off, shared `libglfw.so`, with a matching Java callback declaration class in the app source. It is not yet consumed by Minecraft's child JVM. |
| LWJGL 2 Android/Bionic | **not integrated** | Android-patched Java bindings and `liblwjgl` ARM64/Bionic modules are still missing. |
| LWJGL 3 Android/Bionic | **not integrated** | Android-patched Java bindings and version-matched native modules are still missing. `libglfw.so` alone is not `liblwjgl_glfw.so`. |
| Minecraft window / touch | **not game-integrated** | Axis overlay/IPC exists. Parent Activity Surface is not shared with the separately launched child JVM and there is no verified LWJGL window/event connection. |
| GL4ES | source build definition | Android GLES2 compatibility library; Minecraft consumption unverified. |
| MobileGlues | source build definition | Android GLES3 compatibility library; Minecraft consumption unverified. |
| Zink/Vulkan | **not integrated** | MojoExec supplies custom Vulkan-driver loading helpers; Mesa Gallium Zink and a compatible Vulkan runtime are not built. |
| VirGL | **not integrated** | No QEMU guest/virtio-GPU transport exists. |
| OpenAL Soft | source build definition and AXIS diagnostics | Not equivalent to LWJGL OpenAL JNI. |
| LWJGL OpenAL | **not integrated** | Version-matched Android Java/JNI module remains missing. |
| Mojang Android/Bionic natives | **incomplete** | Desktop native classifiers are not Android libraries; complete per-library Android/Bionic replacements remain absent. |
| FPS/VSync/render scale | saved preference / helper only | Minecraft's actual render loop does not consume these values. |
| Multiplayer | launch handoff only | No successful in-game Android Minecraft server join has been demonstrated. |
| GitHub Actions | workflow configured; hosted result unknown | Workflow will fetch pinned upstream commits, build native modules, audit APK dependency closure and upload provenance. No hosted run was executed here. |
| Android ARM64 Minecraft gameplay | **not verified** | No device-side world render, audio, touch, server join or long-session test was performed. |

Terminology: source-pinned is not the same as built; built is not packaged; packaged is not loaded; loaded is not game-integrated; and game-integrated is not device-tested.

| Foreground process notification | source implemented; Android device test pending | `AxisGameRuntimeService` shows `LAUNCHER BY IMZYY`, tracks child PID, offers stop, and removes the notification after process completion. Android permission/device behavior still requires testing. |
| Child process exec handshake | source implemented; host JNI smoke configured in CI | CLOEXEC pipe reports pre-exec `chdir`/stdio/`execve` failure synchronously. It does not prove JVM initialization or game rendering. |
| Background Activity destruction | source lifecycle fixed; device test pending | `MainActivity.onDestroy()` no longer detaches the native game host during an active service session; backend cleanup is deferred until the process monitor finishes. |
