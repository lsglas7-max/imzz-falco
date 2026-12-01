# Feature matrix — v1.36.0

| Area | Status | Evidence and boundary |
|---|---|---|
| Axis Launcher UI | retained | Existing Axis HTML/CSS/JS and Android app shell are retained; no other launcher's UI is copied. |
| Android Java 21 ARM64 JRE bootstrap | source implemented; device download/execution unverified | Built-in download pins the Amethyst Android OpenJDK 21 ARM64 archive and SHA-256; ZIP/TAR.XZ imports are size/path/ELF checked. Import is not a successful Test JVM or game launch. |
| ARM64/Bionic embedded JLI JVM | source implemented; device execution unverified | A dedicated Android `:axis_game` process loads `libjvm.so` and `libjli.so`, then calls `JLI_Launch` in the same process that owns the game Surface. A physical-device JVM boot is still required. |
| MojoExec | pinned source and CMake build path; game bootstrap wired | `AxisGameSurfaceActivity` loads the native helper, supplies native library/display information, and prepares the selected EGL renderer path. Android NDK build and device EGL validation are pending. |
| Android GLFW native platform | pinned source and CMake build path; Surface/input adapter wired | The dedicated game Activity passes its Android `Surface` to the GLFW Android adapter and forwards touch, keys, mouse, scroll and text while JLI runs in that same process. The LWJGL JNI window ABI and physical rendering still need verification. |
| LWJGL 2 Android/Bionic | **not integrated** | Android-patched Java bindings and `liblwjgl` ARM64/Bionic modules are still missing. |
| LWJGL 3 Android/Bionic | pinned 3.3.3 CI cross-build, APK bundle and startup auto-import wired; device load unverified | CI builds ARM64 modules from immutable AngelAuraMC LWJGL 3.3.3 source, packages per-file SHA-256, embeds the bundle into the APK and imports it when AXIS starts. Launch still matches the exact Mojang metadata version; 3.4.1 does not reuse the 3.3.3 native files. |
| Minecraft window / touch | source integration wired; device gameplay unverified | A dedicated `:axis_game` Activity owns the Surface, native ANativeWindow and embedded JLI VM; touch/keyboard/mouse events go to the Android GLFW adapter. The app provisions the built-in LWJGL 3.3.3 bundle at backend startup and refreshes the Java & Files view; the actual Minecraft world window and camera controls must still be tested on device. |
| GL4ES | pinned Android native build and APK packaging configured; host renderer path wired; device consumption unverified | The AXIS child-JVM environment selects GL4ES for the GLES2 path when the library and Surface host are present. Minecraft EGL context and world render still need device testing. |
| MobileGlues | pinned Android native build and APK packaging configured; host renderer path wired; device consumption unverified | The AXIS child-JVM environment selects MobileGlues for the GLES3 path when the library and Surface host are present. Minecraft EGL context and world render still need device testing. |
| Zink/Vulkan | **not integrated** | MojoExec supplies custom Vulkan-driver loading helpers; Mesa Gallium Zink and a compatible Vulkan runtime are not built. |
| VirGL | **not integrated** | No QEMU guest/virtio-GPU transport exists. |
| OpenAL Soft | source build definition and JLI audio environment wired | `libopenal.so` is built for Android/OpenSL and loaded beside the matching LWJGL OpenAL JNI module. Actual Minecraft playback/shutdown remains a device test. |
| LWJGL OpenAL | LWJGL Java binding uses `liblwjgl.so` plus APK-built OpenAL Soft `libopenal.so`; device audio unverified | CI checks OpenAL Soft in the APK and exports `ALSOFT_DRIVERS=opensl`; no `liblwjgl_openal.so` is expected. |
| Mojang Android/Bionic natives | **incomplete** | Desktop native classifiers are not Android libraries; complete per-library Android/Bionic replacements remain absent. |
| Automatic FPS / stutter profile | source implemented; device effect unverified | The per-instance toggle selects Low/Balanced/High/Thermal Safe from RAM, CPU core count, Android thermal status and display refresh. It writes render/simulation distance, graphics quality, particles, entity distance, mipmaps, VSync and FPS cap to `options.txt` immediately before launch, so Minecraft reads the profile before a world loads. This is not a live render-loop controller. Restore changes only AXIS-managed keys and preserves unrelated player settings. |
| Manual render scale | preference only | The renderer has not yet connected the render-scale value to Minecraft's framebuffer. |
| Multiplayer | launch handoff only | No successful in-game Android Minecraft server join has been demonstrated. |
| GitHub Actions | workflow configured; hosted result unknown | Workflow will fetch pinned upstream commits, build native modules, audit APK dependency closure and upload provenance. The hosted run is configured but has not been executed from this local workspace. |
| Android ARM64 Minecraft gameplay | **not verified** | No device-side world render, audio, touch, server join or long-session test was performed. |

Terminology: source-pinned is not the same as built; built is not packaged; packaged is not loaded; loaded is not game-integrated; and game-integrated is not device-tested.

| Foreground process notification | source implemented; Android device test pending | `AxisGameRuntimeService` shows `LAUNCHER BY IMZYY`, tracks child PID, offers stop, and removes the notification after process completion. Android permission/device behavior still requires testing. |
| Child process exec handshake | source implemented; host JNI smoke configured in CI | CLOEXEC pipe reports pre-exec `chdir`/stdio/`execve` failure synchronously. It does not prove JVM initialization or game rendering. |
| Background Activity destruction | source lifecycle fixed; device test pending | `MainActivity.onDestroy()` no longer detaches the native game host during an active service session; backend cleanup is deferred until the process monitor finishes. |
