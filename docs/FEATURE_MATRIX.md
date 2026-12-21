# Feature matrix — v1.40.0

## v1.40.0 Pojav/Amethyst engine-only Surface host

- `AxisPojavEngineHost` owns Android `Surface`/ANativeWindow, Bionic linker search path, Activity/GLFW bridge binding, dimensions/cursor handoff, Surface rebind and teardown. First binding is marshalled to Android main thread; JLI remains on a worker thread.
- The adapter follows the upstream Pojav/Amethyst `MinecraftGLSurface` lifecycle without importing Zalith Compose UI or Amethyst launcher screens. It does not transplant `Tools.launchMinecraft()` or the full Pojav support graph.
- Eight host lifecycle tests cover ordering, resize, destroy/rebind, invalid/rejected Surface, partial Activity/bridge setup rollback and idempotent close. These tests do not create a device EGL context or prove Minecraft gameplay.

## v1.40.0 Mojang installer preflight and quota protection

- The Vanilla install flow fetches the Mojang manifest and version metadata first, validates the local execution-tested Bionic Java runtime and packaged ARM64 native/LWJGL/renderer candidates, then fetches the asset index under a 24 MiB combined metadata cap. No client JAR, library JAR or asset object is downloaded during preflight.
- A second, explicit confirmation shows already-consumed metadata bytes, remaining client/library/asset payload, SHA-1 verified cache, resumable partial bytes from earlier attempts, and additional free-storage requirement. The estimate is a payload estimate and excludes HTTP/TLS/redirect overhead.
- The game payload has a 3 GiB cap, each artifact a 512 MiB cap, asset index an object-count cap, and 128 MiB free-storage reserve. If free space cannot be queried, installation fails closed.
- Mojang downloads use SHA-1/size validation and HTTPS host allowlisting. Interrupted downloads resume with HTTP Range when supported. A server that ignores Range is rejected before its second response body is read; the unusable partial is deleted and a fresh estimate counts the full artifact. Integrity failures are not retried.
- Verified cache is kept separate from untrusted `.axis-part` bytes. The estimate subtracts resumable bytes from remaining transfer and identifies them separately; cache is counted only after size/SHA-1 verification.
- Preflight still does not prove EGL, a child-JVM GLFW window, renderer `dlopen`, audio, gameplay input, Minecraft world rendering, mod initialization, shader compilation or stable frame pacing. The release must not be described as fully playable.

## v1.39.6 launch native binding correction

- `org.lwjgl.opengl.libname` points to the Android LWJGL OpenGL JNI module `liblwjgl_opengl.so`; GL4ES/MobileGlues remain separate Amethyst renderer/EGL choices.
- `org.lwjgl.openal.libname` points to the packaged OpenAL Soft `libopenal.so`.
- Child-JVM argument construction and bootstrap revalidate absolute paths; metadata cannot override these managed binding properties.
- Host regression/JNI tests pass, but the Android device loading and gameplay path remains unverified.

## Loader and mod pipeline

The current Android client runtime is pinned to LWJGL 3.3.3 + the matching Amethyst GLFW bridge. LWJGL 2 and non-matching LWJGL 3 versions are rejected before launch; they are not supported by this build.

| Loader / asset | Source integration | Runtime proof required |
|---|---|---|
| Fabric | Official profile download, Maven dependency installation, inherited metadata resolution and preflight selection | Install APK, launch game, verify Fabric Loader log and in-world mod loading |
| Quilt | Official profile download, Maven dependency installation, inherited metadata resolution and preflight selection | Install APK, launch game, verify Quilt Loader log and in-world mod loading |
| Forge | Official client installer is run headless through the verified Android/Bionic child-JVM host; version/profile/base JAR/dependency JAR checks gate READY | Actual installer completion on Android and in-game Forge mod loading remain unverified |
| NeoForge | Official client installer is run headless through the verified Android/Bionic child-JVM host; version/profile/base JAR/dependency JAR checks gate READY | Actual installer completion on Android and in-game NeoForge mod loading remain unverified |
| Modrinth mods | Dependency download/hash validation and staged copy, gated on a ready loader profile | Verify actual loader logs and mod initialization in game |
| CurseForge packs | Manifest/overrides import only | Full remote dependency resolution and runnable pack install remain incomplete |

## Android Minecraft native launch path

| Subsystem | Source integration | Runtime proof required |
|---|---|---|
| Surface / ANativeWindow | Surface-owning `:axis_game` Activity, Amethyst bridge JNI | Device EGL surface creation |
| Bionic linker | `JREUtils.setLdLibraryPath` with app + JRE directories | Native dependency resolution on device |
| ART ↔ embedded OpenJDK | `DALVIK_APPLICATION` global Application ref + `DALVIK_JAVAVM` pointer | Device native callback interoperability |
| GLFW / input | Amethyst `CallbackBridge` connected to Activity input events | In-world keyboard/touch/mouse test |
| MobileGlues | GLES3 renderer and EGL provider selected before JLI | Minecraft world frames on device |
| GL4ES | `libng_gl4es.so` GLES2 renderer; Android retains EGL | Minecraft world frames on device |
| OpenAL Soft | `libopenal.so` loaded in the embedded JLI runtime | In-game audio playback |
| Bootstrap / status | JLI wrapper verifies native files, classes and Minecraft main entry | Full launch/stop/relaunch test on device |

| Area | Status | Evidence and boundary |
|---|---|---|
| Axis Launcher UI | retained | Existing Axis HTML/CSS/JS and Android app shell are retained; no other launcher's UI is copied. |
| Android Java 21 ARM64 JRE bootstrap | source implemented; device download/execution unverified | Built-in download pins the Amethyst Android OpenJDK 21 ARM64 archive and SHA-256; ZIP/TAR.XZ imports are size/path/ELF checked. Import is not a successful Test JVM or game launch. |
| ARM64/Bionic embedded JLI JVM | source implemented; device execution unverified | A dedicated Android `:axis_game` process loads `libjvm.so` and `libjli.so`, then calls `JLI_Launch` in the same process that owns the game Surface. A physical-device JVM boot is still required. |
| MojoExec | pinned source and CMake build path; game bootstrap wired | `AxisGameSurfaceActivity` loads the native helper, supplies native library/display information, and prepares the selected EGL renderer path. Android NDK build and device EGL validation are pending. |
| Android GLFW native platform | pinned source and CMake build path; Surface/input adapter wired | The dedicated game Activity passes its Android `Surface` to the GLFW Android adapter and forwards touch, keys, mouse, scroll and text while JLI runs in that same process. The LWJGL JNI window ABI and physical rendering still need verification. |
| LWJGL 2 Android/Bionic | **not integrated** | Android-patched Java bindings and `liblwjgl` ARM64/Bionic modules are still missing. |
| LWJGL 3 Android/Bionic | pinned CI cross-build and auto-import path implemented; device load unverified | CI builds ARM64 modules from immutable AngelAuraMC LWJGL 3.3.3 source, packages per-file SHA-256, embeds the bundle into the APK and auto-imports only when Mojang metadata reports exact version 3.3.3. |
| Minecraft window / touch | source integration wired; device gameplay unverified | A dedicated `:axis_game` Activity owns the Surface, native ANativeWindow and embedded JLI VM; touch/keyboard/mouse events go to the Android GLFW adapter. The actual Minecraft world window and camera controls must be tested on device. |
| GL4ES | source build definition | Android GLES2 compatibility library; Minecraft consumption unverified. |
| MobileGlues | source build definition | Android GLES3 compatibility library; Minecraft consumption unverified. |
| Zink/Vulkan | **not integrated and not selectable as a Minecraft renderer** | MojoExec supplies custom Vulkan-driver loading helpers; Mesa Gallium Zink and a compatible Vulkan runtime are not built. |
| VirGL | **not integrated and not selectable as a Minecraft renderer** | No QEMU guest/virtio-GPU transport exists. |
| OpenAL Soft | source build definition and JLI audio environment wired | `libopenal.so` is built for Android/OpenSL and loaded beside the matching LWJGL OpenAL JNI module. Actual Minecraft playback/shutdown remains a device test. |
| LWJGL OpenAL | LWJGL ALC is configured to load APK-built OpenAL Soft `libopenal.so`; device audio unverified | Child JVM sets absolute `org.lwjgl.openal.libname` before LWJGL class initialization; no `liblwjgl_openal.so` is expected. |
| Mojang Android/Bionic natives | **incomplete** | Desktop native classifiers are not Android libraries; complete per-library Android/Bionic replacements remain absent. |
| Automatic FPS / stutter profile | pre-launch settings applied; device effect unverified | The per-instance toggle selects Low/Balanced/High/Thermal Safe from RAM, CPU core count, Android thermal status and display refresh. It writes render/simulation distance, graphics quality, particles, entity distance and mipmaps to `options.txt` before launch. The user's explicit FPS cap and VSync preferences are merged into the selected tier. Restore changes only AXIS-managed keys and preserves unrelated player settings. This is not a live render-loop controller. |
| FPS cap / VSync | pre-launch options plus Android 11+ Surface frame-rate hint; live FPS telemetry/device cadence not verified | Minecraft reads `maxFps` and `enableVsync` from `options.txt` in both automatic and manual quality modes; the same FPS target is passed to `Surface.setFrameRate()` on Android 11+. The API call is a display-mode hint, not a hard real-time cap. Device measurement is still required. |
| Resource packs | local import/list/delete with root metadata and assets ZIP validation; game selection is manual | Select pack in Minecraft Options → Resource Packs; version compatibility remains game-validated. |
| Shader packs | local ZIP import + Modrinth checksum and shader-tree validation | Requires a supported Iris/OptiFine installation and renderer; shader compilation is unverified. |
| Mods / loaders | Loader profile preparation is gated for Fabric/Quilt and installer-generated Forge/NeoForge profile readiness; mod JAR staging is separate from runtime-loaded status | Actual loader startup, mod initialization and crash-free world session must be verified in-game on Android. |
| Manual render scale | saved preference only; not connected to Minecraft framebuffer | The renderer has not yet connected the render-scale value to Minecraft's framebuffer. |
| Multiplayer | launch handoff only | No successful in-game Android Minecraft server join has been demonstrated. |
| GitHub Actions | workflow configured; hosted result unknown | Workflow will fetch pinned upstream commits, build native modules, audit APK dependency closure and upload provenance. The hosted run is configured but has not been executed from this local workspace. |
| Android ARM64 Minecraft gameplay | **not verified** | No device-side world render, audio, touch, server join or long-session test was performed. |

Terminology: source-pinned is not the same as built; built is not packaged; packaged is not loaded; loaded is not game-integrated; and game-integrated is not device-tested.

| Foreground process notification | source implemented; Android device test pending | `AxisGameRuntimeService` shows `LAUNCHER BY IMZYY`, tracks child PID, offers stop, and removes the notification after process completion. Android permission/device behavior still requires testing. |
| Child process exec handshake | source implemented; host JNI smoke configured in CI | CLOEXEC pipe reports pre-exec `chdir`/stdio/`execve` failure synchronously. It does not prove JVM initialization or game rendering. |
| Background Activity destruction | source lifecycle fixed; device test pending | `MainActivity.onDestroy()` no longer detaches the native game host during an active service session; backend cleanup is deferred until the process monitor finishes. |

| Minecraft `org.lwjgl.glfw` Java/JNI bridge | not ready | Android platform `libglfw.so` and AXIS Surface/input adapter are not interchangeable with the LWJGL Java/JNI binding. | Supply the matching Android LWJGL GLFW Java/JNI compatibility module and prove `glfwInit`/window creation on device. |
| Minecraft renderer frame path | not ready | EGL host and GL4ES/MobileGlues libraries can be built/diagnosed, but Minecraft client rendering is not connected to an AXIS renderer plugin or verified game context. | Connect the client's GL calls to a compatible backend and render an actual world on device. |

## v1.40.0 Pojav/Amethyst engine-host adoption

- [x] Add an engine-only `AxisPojavEngineHost` around the PojavExec/GLFW JNI Surface lifecycle.
- [x] Route game Activity initialization, Surface recreation, size updates, and teardown through that host.
- [x] Add eight host-JVM Pojav engine lifecycle tests and wire them into Android CI source validation.
- [x] Keep AXIS launcher UI/touch overlay and account/instance workflows outside upstream engine classes.
- [ ] Verify Android `ANativeWindow`/GLFW/EGL context creation on an ARM64 device.
- [ ] Boot Vanilla to the title screen and enter a single-player world.
- [ ] Verify in-game touch/keyboard/mouse, OpenAL audio, loader mods, shader rendering and sustained frame-time on device.
