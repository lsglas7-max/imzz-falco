# Native integration audit — v1.28.1

Release label: `1.28.1-input-ipc-accuracy`
Android versionCode: `30`
Scope: child input-IPC status correction and fail-closed capability reporting. This release does **not** claim that the eight requested gameplay integrations are complete.

## Summary

The project contains a launcher, a Bionic child-process host, Mojang metadata/install logic, a version-aware LWJGL native-bundle importer, an AXIS input IPC/event-consumer contract, diagnostic EGL/audio paths, selected native source-build definitions, and LAN/online invite transport code. These components do not yet form a complete playable Minecraft Java runtime on Android.

The key missing boundary is the Android-native game window/runtime stack. Without compatible Android/Bionic LWJGL Java classes and JNI libraries, a real Android GLFW implementation that owns the Minecraft `Surface`/EGL context, and the correct native dependencies for each Minecraft version, the child JVM cannot initialize the actual game window and render loop. As a result, renderer, audio, touch, frame pacing, and multiplayer source paths must not be described as end-to-end gameplay integrations.

## Requested integration checklist

| # | Requested component | v1.28.1 status | What exists | What remains before claiming completion |
|---:|---|---|---|---|
| 1 | LWJGL 2 and LWJGL 3 Android ARM64/Bionic, Java + native, built from source in Actions | **Not integrated** | Minecraft metadata resolver chooses LWJGL major and exact version; ARM64 bundle importer validates externally built JAR/native manifests, ELF class/machine, size and SHA-256. | A maintained Android-compatible source tree/patch set for both LWJGL 2 and 3; matching Java bindings and every metadata-required JNI module; deterministic source pins, license notices, build recipes, artifact audits and runtime tests. The importer is not a source builder and this repository does not contain the required Android LWJGL source patches. |
| 2 | Real Android `libglfw.so` owning Surface/EGL and dispatching AXIS events on Minecraft render thread | **Not integrated** | `AxisGlfwAndroidBackend` and `AxisLwjglEventConsumer` define an internal Java/IPC event contract; a platform dependency manifest can import a genuine ARM64 `libglfw.so`. | A real upstream-compatible native GLFW Android backend exporting the ABI expected by the selected LWJGL build; `ANativeWindow`/Surface lifecycle, EGL context/swap, window/input callbacks and render-thread queue polling; exact JNI/ABI and device proof. The Java contract is not `libglfw.so`. |
| 3a | GL4ES | **Source build definition only; game use not integrated** | CMake pins upstream GL4ES v1.1.6 for Android/GLES2. | A successful Android NDK build and APK audit, compatibility mapping for the targeted legacy Minecraft versions, connection to the Minecraft GLFW/EGL context, and in-game render proof. GL4ES is not a general modern GL 3.2 replacement. |
| 3b | MobileGlues | **Source build definition only; game use not integrated** | CMake pins a MobileGlues source commit and has child-process environment plumbing. | Successful NDK build/package evidence, compatible LWJGL/GLFW/EGL consumption by Minecraft, target-device validation and a working frame. Environment variables alone do not integrate a renderer. |
| 3c | Zink/Vulkan | **Not integrated** | AXIS has a preliminary Vulkan physical-device diagnostic and fail-closed renderer reporting. | A pinned Mesa Android cross-build including Zink/Gallium/EGL and all dependencies; compatible device Vulkan driver/profile validation; Android loader/EGL integration; Minecraft GLFW use; licensing and APK dependency audit. A Vulkan feature probe is not Zink. |
| 3d | VirGL | **Not integrated** | The UI/backend has a VirGL capability slot that is deliberately unavailable. | A real QEMU guest, virtio-GPU transport, guest-side GL protocol/client and host renderer integration. `virglrenderer` alone cannot provide a virtual GPU to a normal Android child process. |
| 4 | LWJGL OpenAL binding to `libopenal.so` | **Not integrated** | OpenAL Soft 1.24.3 has a pinned Android source-build definition; AXIS diagnostic JNI opens/statuses/closes an audio context; a reflective LWJGL adapter source exists. | Matching LWJGL OpenAL Java classes, `liblwjgl.so` and APK-built OpenAL Soft `libopenal.so`, loaded in the game process; AL/ALC device, buffers, sources and playback verified from Minecraft. AXIS diagnostic JNI is not LWJGL's JNI binding. |
| 5 | Replace Mojang desktop natives with real Android/Bionic libraries | **Not integrated** | Desktop native classifiers are excluded on Android; the bundle importer accepts ARM64/Bionic ELF libraries supplied separately. | Build or obtain each required native dependency for Android/Bionic, with compatible JNI exports, dependencies, ABI and licenses for each supported Minecraft/LWJGL version. Renaming or copying Linux/Windows/macOS natives is invalid. |
| 6 | Attach touch overlay to Minecraft's real window | **Diagnostic only** | Android multi-touch overlay, joystick/action buttons, camera drag, event queue and child-side callback consumer are locally testable on the AXIS diagnostic Activity. | Host the controls above the actual Minecraft-owned GLFW/Surface view and dispatch them from the same native/game window thread; validate movement, look, inventory and release paths in a loaded world. Current diagnostic EGL Activity is not Minecraft's window. |
| 7 | FPS pacing, VSync and render scale in Minecraft frame loop | **Saved preferences / diagnostic only** | Per-instance values are validated and saved; launch properties and an AXIS-owned frame pacing helper exist; the diagnostic EGL host can request a swap interval. | Hook the values into the actual Minecraft/LWJGL render loop and framebuffer allocation/resolution; apply swap interval on the Minecraft EGL surface; measure frame pacing and rendered dimensions in-game. JVM properties and an AXIS test loop do not change Minecraft's loop by themselves. |
| 8 | Join LAN and online multiplayer through Minecraft | **Transport and launch handoff only** | Launch-spec `--server`/`--port` and Quick Play handoff, LAN UDP discovery, WSS invite relay and guest TCP forwarding source exist. | Boot a playable Minecraft runtime, pass supported authentication/session state, complete the TCP route and enter a real LAN and online server; verify disconnect/reconnect and network errors on two devices/hosts. Source-level transport and launch arguments are not an end-to-end join test. |

## Fail-closed behavior in this release

- MobileGlues and GL4ES may be detected as installed libraries, but are reported unavailable for Minecraft gameplay until the Minecraft GLFW/LWJGL bridge is ready.
- Zink and VirGL are reported unavailable; renderer selection returns an explicit error rather than saving a misleading active preference.
- Minecraft game lifecycle capability is false. Child-process start/stop primitives are not presented as a functioning in-game lifecycle.
- The parent queue attachment, IPC server listening state and child-JVM IPC socket connection are reported independently. `childIpcConnected=true` proves that the bridge client socket connected, not that a real Minecraft GLFW callback backend is installed or consuming events.
- FPS, VSync and render-scale preferences are stored with status `SAVED_ONLY;MINECRAFT_FRAME_LOOP_AND_FRAMEBUFFER_NOT_CONNECTED`.
- Multiplayer transport capability remains distinct from `multiplayerJoin`; a working invite route is not presented as proof that a Minecraft server was joined.

## Release validation boundary

See `LOCAL_VALIDATION_V1_28.1.md` for exact commands and outcomes. Local Python, C++ and Java/JNI smoke tests are not an Android APK build. The sandbox did not have Android SDK/NDK installed and could not resolve the Gradle distribution host; npm registry DNS also failed, so the relay Node test could not install its `ws` dependency. No hosted GitHub Actions run or physical-device gameplay test was executed for v1.28.1.

A feature can be upgraded to **built** only after its source build completes; to **packaged** only after the exact APK contains and audits its expected artifacts; to **game-integrated** only after the running Minecraft process uses it; and to **device-tested** only after a real ARM64 Android gameplay session proves it.
