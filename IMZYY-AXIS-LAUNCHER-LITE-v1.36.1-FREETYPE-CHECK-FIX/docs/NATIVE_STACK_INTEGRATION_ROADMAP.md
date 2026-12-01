# AXIS Android native integration gates — v1.33.0

## Current release verdict

v1.33.0 adds an embedded JLI game process, a dedicated Android Surface Activity, the pinned Android GLFW/MojoExec source builds, and an ARM64 Android/Bionic LWJGL 3.3.3 bundle build path. It is not yet a device-certified Minecraft game stack. AXIS source-pins MojoExec and the MojoLauncher Android GLFW fork, and adds a hash-pinned Android/Bionic Java 21 ARM64 JRE download plus secure ZIP/TAR.XZ runtime import. It also carries forward the `LAUNCHER BY IMZYY` foreground notification, PID/session tracking, managed stop/reap behavior and exec-failure handshake. Only low-level components and the separately distributed JRE package are used; AXIS retains its own interface, profiles and launcher services and does not import another launcher's app. The new JRE bootstrap does not add the missing Minecraft-owned Surface/GLFW runtime handoff or prove the game can render.

The new source builds target `libmojoexec.so`, `liblinkerhook.so`, `libfopenhook.so` and `libglfw.so`. MojoExec provides Android linker namespace and EGL/Vulkan driver-loading helpers; the GLFW fork provides the Android GLFW C API backend, including `ANativeWindow`, Android input queue, EGL and Vulkan surface support. The Java declarations in AXIS match the native JNI contract. The upstream project itself identifies GLFW as zlib-licensed and MojoExec as MIT-licensed.

This is not yet a playable Minecraft runtime. AXIS still starts Minecraft in a separate Bionic child process, so the Activity's `Surface`/`ANativeWindow` and JNI callback class are not yet owned by the game JVM. Version-matched Android LWJGL 2/3 JNI modules, the Mojang native dependency set, LWJGL OpenAL, Mesa Zink, VirGL QEMU/virtio transport, game-window input dispatch, frame-loop controls and end-to-end multiplayer remain open. The authoritative audit is `docs/NATIVE_INTEGRATION_AUDIT_V1_29.0.md`.

The AXIS UI remains unchanged. No Amethyst or FlameLauncher application or engine is used. Source pins and build wiring are not equivalent to a successful NDK build, APK package, loaded library or device-tested gameplay.

## Current in-tree paths

- Mojang metadata installation downloads the official client JAR, permitted Maven artifacts, asset index and asset objects, checking the published SHA-1 values.
- The recommended Java 21 ARM64 package is downloaded only after user action and SHA-256 verified before extraction. Runtime import validates an ARM64 `bin/java` executable with the Android/Bionic interpreter `/system/bin/linker64` and a `libjvm.so` exporting `JNI_CreateJavaVM`. The runtime is supplied to AXIS as an archive; the import check does not itself prove that the JVM executes on a phone.
- MojoExec and Android GLFW are pinned and configured as source builds in `app/src/main/cpp/CMakeLists.txt`; see `native-stack/STACK_LOCK.json` for the immutable commit pins.
- OpenAL Soft, GL4ES and MobileGlues retain pinned source-build definitions. The current OpenAL JNI methods are AXIS diagnostics, not the LWJGL OpenAL Java/JNI implementation.
- The Android overlay maps multitouch joystick/action/camera gestures into AXIS native IPC. The child-JVM event consumer translates the queue into GLFW-shaped callback records, but the separate Minecraft process does not yet own the new Android GLFW Surface or poll its event queue. See `TOUCH_INPUT_IMPLEMENTATION.md`.

## Zink: requirements for a real Android build

Zink is a Mesa Gallium driver that issues Vulkan calls. Its usable OpenGL feature level depends on both the Zink implementation and the actual Vulkan driver's extensions, features and limits. A Vulkan physical-device probe or a library named `libgallium_dri.so` is not proof of a working Zink stack.

A production AXIS Zink integration must:

1. Build Mesa's Zink/Gallium Android targets from a pinned Mesa commit using the Android NDK and Meson cross-file configuration.
2. Select and package a compatible Android Vulkan driver and its full Bionic dependency closure.
3. Run Mesa's Zink requirement checks against supported target-device profiles and record the resulting OpenGL level.
4. Connect Mesa EGL/GL dispatch to the exact LWJGL/GLFW window and current Android EGL surface used by Minecraft.
5. Package all required license notices and hash every resulting native library in CI.

Mesa documents Android out-of-tree builds through Meson and the NDK, and Zink explicitly ties its feature level to Vulkan-driver capabilities. See <https://docs.mesa3d.org/android> and <https://docs.mesa3d.org/drivers/zink.html>.

## VirGL: transport is part of the renderer

VirGL is a virtual-GPU path, not a drop-in Android OpenGL driver. Packaging `virglrenderer` alone does not give a normal Android child process a usable GPU. AXIS would also need an actual guest/host virtio-gpu transport and a compatible virtual-device/runtime arrangement, plus a guest-side GL client path. Without that transport, a `libvirglrenderer.so` file would be an inert library rather than a Minecraft renderer.

## Mojang native files and Android/Bionic

The current Mojang installer handles Mojang's client JAR, Java library artifacts, and game assets. The Mojang Java Edition metadata handled by this project does not provide an Android/Bionic native classifier that can be used as the game's Android ABI. Desktop `natives-linux`, Windows or macOS archives must not be renamed to `arm64-v8a`: their ABI and libc requirements differ.

The Android Java runtime is a separate requirement. AXIS can validate a user-provided Android/Bionic ARM64 JRE archive, but that does not turn desktop Mojang native libraries into Android libraries. The game still needs Android-compatible LWJGL Java classes and matching native modules, built for the selected Minecraft/LWJGL generation.

## Minecraft touch: overlay implemented, game-window hook required

The v1.26.0 touch controller and Canvas overlay are implemented on the diagnostic `AxisGameSurfaceActivity`; controller tests cover multi-touch movement/action concurrency, camera drag and release behavior. This diagnostic Activity is not the Minecraft-owned window. To make those controls operate Minecraft itself, an Android GLFW backend with the ABI expected by the matching LWJGL version must own the Minecraft window, surface and EGL context, and call the AXIS event bridge from the same game/window thread that polls GLFW events. The bridge must also implement resize, focus, key/text, mouse-button, pointer and lifecycle behavior.

A low-level Android window/driver helper such as MojoExec demonstrates why Android Surface/EGL ownership and custom driver loading belong in the native porting layer; it is not a replacement launcher engine. See <https://github.com/MojoLauncher/mojoexec>. A separate current launcher release also documents replacing a GLFW stub with a real GLFW backend, showing that this boundary is not solved by a Java callback interface alone: <https://github.com/TeamPojavLauncher/PojavLauncher/releases>.

## CI evidence policy

The workflow builds the APK and audits packaged ARM64 ELF dependencies only after a hosted run succeeds. Offline source checks and desktop JVM smoke tests cannot certify an Android APK build or gameplay. A feature is only considered device-integrated after testing the full Minecraft path on an ARM64 Android device: launch, world rendering, touch movement/camera, keyboard/IME, audio, resize/lifecycle, and shutdown.

## v1.26.0 bundle and launch-path changes (historical baseline)

AXIS now accepts a manifest-driven Android/Bionic ARM64 LWJGL native bundle. The importer verifies the bundle's ABI, ELF shared-object type, file sizes and SHA-256 values, then merges the imported libraries with the APK's AXIS native libraries for the child JVM. A matching LWJGL major bundle is required before AXIS will spawn the Minecraft JVM.

This does not convert Mojang's Linux/Windows native classifiers. A bundle is only accepted when its binaries were already built for Android/Bionic ARM64. A matching Android GLFW implementation still needs to own and drive the Minecraft window/surface and connect the AXIS touch IPC on the GLFW game thread. Zink remains a Mesa Gallium/Vulkan backend build task. VirGL remains a QEMU/virtio guest-host subsystem, not a direct GLES replacement on a physical Android device.
