# Third-party components and licenses — v1.39.2

## Current integration status

- **Pojav/Amethyst engine-only Surface host (v1.40.0):** `AxisPojavEngineHost` centralizes the Android `Surface`/ANativeWindow and Amethyst PojavExec GLFW bridge lifecycle. It is an AXIS adapter based on the upstream `MinecraftGLSurface` lifecycle; it does not import Zalith Compose UI or the full Amethyst launcher. The AXIS launcher UI remains unchanged. This does not yet import the complete Pojav `Tools.launchMinecraft()` orchestration or prove EGL/world rendering on a device. See `docs/ZALITH_ENGINE_ONLY_ADOPTION.md`.

- **AngelAuraMC/Amethyst-Android** remains pinned to `7eea3d49dd1e1e0ac577e5606ab5d95f2e3f42fc` (LGPL-3.0). AXIS builds only the GLFW compatibility/runtime bridge assets and required helper libraries; it does not import Amethyst's launcher UI, account manager or instance manager.
- The AXIS game Activity invokes the pinned `JREUtils.setLdLibraryPath`, `JREUtils.setupBridgeWindow`, and `CallbackBridge` contracts. The native launcher passes ART `Application` and `JavaVM` handles using the upstream `DALVIK_APPLICATION` / `DALVIK_JAVAVM` contract.
- LWJGL Android/Bionic 3.3.3 core/OpenGL libraries, OpenAL Soft, MobileGlues and GL4ES remain separate native components. MobileGlues is the GLES3/EGL provider; GL4ES is the GLES2 GL translation library, not an EGL provider.
- The source checks verify that the selected runtime and platform bridge are present and wired. Device-side EGL initialization, actual world rendering, audio playback and in-game input are runtime tests, not claims inferred from dependency presence.

# Third-party components and licenses — v1.38.0

AXIS remains the only launcher/runtime integration project in this repository. The entries below are low-level libraries, not another launcher engine. A build definition does not imply that a successful Android binary or playable game session has been verified.

| Component | Upstream / pinned reference | License | v1.38.0 status |
|---|---|---|---|
| OpenAL Soft | `https://github.com/kcat/openal-soft`, version `1.24.3`, commit `dc7d7054a5b4f3bec1dc23a42fd616a0847af948` | LGPL-2.0-or-later | CMake source-builds `libopenal.so` for Android/OpenSL. The pinned LWJGL Android/Bionic 3.3.3 bundle contains `liblwjgl.so` and `liblwjgl_opengl.so`; LWJGL ALC loads the APK-built OpenAL Soft `libopenal.so` directly. JLI exports `ALSOFT_DRIVERS=opensl`. Device playback/teardown remains unverified. |
| GL4ES | `https://github.com/ptitSeb/gl4es`, tag `v1.1.6` | MIT | Added as a CMake FetchContent Android build. Configures `ANDROID`, `NOX11`, `GBM=OFF`, `USE_ANDROID_LOG` and `DEFAULT_ES=2`; exports `libng_gl4es.so`. This is legacy OpenGL 2.1/1.5 to GLES2 compatibility, not modern GL3.2. Android build and Minecraft consumption remain unverified. |
| MobileGlues | `https://github.com/MobileGL-Dev/MobileGlues`, commit `18b34b07966bf25d62135549f5fd272ad21b8680` | LGPL-2.1 | Pinned source build added to CMake as `libmobileglues.so`; required glslang, SPIRV-Cross, xxhash and flat_hash_map submodules are fetched. Embedded JLI VM receives the Android renderer environment, including `LIBGL_GLES` absolute library path, `MG_COUNT_LAUNCH=1` and `MG_DIR_PATH` when selected. LWJGL/GLFW source wiring is now connected to the embedded JLI path; NDK/device verification remains open. |
| AXIS multi-touch controller | AXIS Java source `AxisTouchController` + Android `AxisTouchControlsView` | project | Multi-pointer controller/overlay source is built with the app. In v1.32 the game Activity forwards these events to the Android GLFW adapter; Minecraft camera/movement behavior is awaiting on-device verification. |
| GLFW Android fork | `https://github.com/MojoLauncher/glfw`, commit `7a6c6ceb51f20cd0db84dec2914ac1a0237051f6` | Zlib | CMake builds the Android shared `libglfw.so`; the dedicated game Activity passes its `Surface` to the Java/JNI adapter and forwards input. The exact LWJGL window ABI and in-game render still need device proof. |
| Amethyst Android GLFW/JNI bridge | `https://github.com/AngelAuraMC/Amethyst-Android`, full commit `7eea3d49dd1e1e0ac577e5606ab5d95f2e3f42fc`; only `jre_lwjgl3glfw` and required ARM64 native bridge outputs | LGPL-3.0-only | Built by GitHub Actions and copied selectively as the LWJGL 3.3.3 Android GLFW stub JAR plus PojavExec JNI/EGL helper libraries; no Amethyst launcher UI is included. Runtime classpath and Surface handoff are wired in AXIS source; physical-device world rendering remains a required test. |
| LWJGL upstream reference | `https://github.com/LWJGL/lwjgl3`, tag `3.3.3` | BSD-3-Clause | The desktop upstream release defines the matching Java/JNI API version; AXIS uses a pinned Android/Bionic source fork for version 3.3.3 native modules. LWJGL 2 Android/Bionic is not yet covered by the new source build. |
| LWJGL Android/Bionic build source | `https://github.com/AngelAuraMC/lwjgl3`, commit `6a564a8b4b1438699e9d7ccb42548e4ba454fd30`, version `3.3.3` | BSD-3-Clause | CI checks out the immutable source and cross-builds ARM64 Android/Bionic LWJGL core/OpenGL plus every additional JNI module emitted by the fork (for example stb, tinyfd, nanovg or vma). It packages per-file SHA-256 values and auto-imports only for an exact Mojang metadata version/module match. Android GLFW (`libglfw.so`) is a separate platform bridge, while OpenAL Soft (`libopenal.so`) is built by APK CMake. The Android build does not ship jemalloc; AXIS sets `-Dorg.lwjgl.system.allocator=system`. Runtime loading and gameplay remain unverified. |
| Mesa Zink reference | `https://gitlab.freedesktop.org/mesa/mesa` | MIT (review component-level notices during packaging) | A preliminary Android Vulkan physical-device probe is implemented, but Mesa Gallium/Zink is not built or packaged. AXIS blocks selection unless the full runtime and device feature requirements are verified. |
| VirGL renderer reference | `https://gitlab.freedesktop.org/virgl/virglrenderer` | MIT | Not built or packaged. VirGL is a virtual GPU for a guest/host transport; AXIS currently has no QEMU/virtio host stack. |

## Runtime distribution used by v1.38.0

- **AngelAuraMC Android OpenJDK 21 ARM64 JRE** — <https://github.com/AngelAuraMC/angelauramc-openjdk-build>, release asset `jre21-android-arm64.tar.xz`, download URL `https://github.com/AngelAuraMC/angelauramc-openjdk-build/releases/download/download_jre21/jre21-android-arm64.tar.xz`, pinned SHA-256 `8d41ec401ee59f7722df60ed991f81ad146e130452804bfdd8a05d3436f7bbfe`. AXIS downloads this archive only after user action and verifies the digest before extraction. This is a separately distributed JRE package associated with Amethyst's Android runtime manager; it is not the Amethyst launcher application or engine. The runtime's own license and legal notices remain part of the downloaded archive and must be retained with the installed runtime. Device execution and Minecraft integration remain unverified.
- **Apache Commons Compress** — `org.apache.commons:commons-compress:1.28.0`, Apache-2.0. Used to parse TAR archives during runtime import.
- **XZ for Java** — `org.tukaani:xz:1.10`, public-domain/0BSD licensing as published by its upstream project. Used to decode XZ-compressed runtime archives.

## Binary and provenance policy

- No placeholder `.so` or `.jar` is generated to imitate an upstream runtime component.
- No desktop Mojang native archive is renamed to `arm64-v8a` and treated as Android/Bionic.
- `native-stack/STACK_LOCK.json` is the machine-readable inventory. CI-enabled native dependencies must use a pinned upstream tag or commit and be compiled from source by CMake/Gradle.
- OpenAL Soft is packaged as `libopenal.so` by APK CMake and is loaded directly by LWJGL ALC; the pinned Android/Bionic bundle does not include a separate `liblwjgl_openal.so` module. The exact OpenAL class/native loading path and playback still require device proof.
- GL4ES source build is not a complete Minecraft renderer path by itself: the game still needs a compatible LWJGL/GLFW implementation to load and call `libng_gl4es.so` with a current EGL context.
- When a component is added to the APK, include its upstream license/notice files and record generated artifact SHA-256 in release evidence. GitHub Actions is configured to hash `libng_gl4es.so`, `libmobileglues.so`, OpenAL, GLFW, MojoExec, the version-matched LWJGL bundle, AXIS native libraries, the runtime bridge JAR and APK after a successful build.
- Zink/VirGL selection is gated on the actual native libraries and platform features. A Vulkan feature flag alone does not mean the device satisfies Zink's Vulkan feature requirements, and a `virglrenderer` library alone does not provide the required guest/host transport.

## Selective Amethyst backend adoption in v1.38.0

AXIS checks out `AngelAuraMC/Amethyst-Android` at full commit `7eea3d49dd1e1e0ac577e5606ab5d95f2e3f42fc` in GitHub Actions and builds only the `:jre_lwjgl3glfw:build` GLFW compatibility JAR plus the ARM64 native bridge outputs needed by the PojavExec Surface/JNI path. The packaging script copies only the merged LWJGL 3.3.3 GLFW stub JAR, `libpojavexec.so` and its required helper libraries, the generated manifest and upstream license notice. It does not copy or ship the Amethyst launcher APK, launcher Activities, UI, account manager, instance manager or settings screens. The Amethyst repository is licensed GNU LGPL v3; the upstream license is packaged in the AXIS APK assets. Other dependency-specific notices remain separately recorded above. The exact game-render lifecycle still requires a successful Android build and physical-device test.

## Excluded project type

AXIS does not embed or rebrand the full PojavLauncher/Amethyst launcher application. AXIS owns the launcher UI, menu, account/instance flows, launch orchestration and application identity. Only selected runtime bridge components are built from upstream source under their respective licenses.

## Selectively integrated native components carried into v1.38.0

- **MojoExec** — <https://github.com/MojoLauncher/mojoexec>, pinned commit `9ec4b836e93900135bad823eaac16ebc81cf6b98`, MIT license. AXIS builds only the native helper targets `mojoexec`, `linkerhook` and `fopenhook`. It does not include the MojoLauncher application or Zink/Mesa itself.
- **MojoLauncher Android GLFW fork** — <https://github.com/MojoLauncher/glfw>, pinned commit `7a6c6ceb51f20cd0db84dec2914ac1a0237051f6`, GLFW zlib license for the GLFW code. AXIS builds the GLFW Android platform as `libglfw.so`; it does not import the launcher UI. The source is kept as a CMake-fetched dependency and the license/attribution remains upstream.

These source pins and launch adapters do not imply that hosted CI has completed, that the exact LWJGL ABI has initialized successfully, or that Minecraft has rendered a world on a device. See `docs/LOCAL_VALIDATION_V1_32.0.md` for the tested and untested boundaries.

The corresponding MIT and zlib/libpng notices are also packaged as Android assets under `app/src/main/assets/third_party_licenses/` so the native dependency acknowledgements travel with the APK.

## v1.38.0 Android GLFW/JNI integration

The Android GLFW platform fork, its JNI callback class and the pinned LWJGL 3.3.3 core/OpenGL native bundle are separate components. The app does not yet ship a proven `org.lwjgl.glfw` compatibility implementation matching the Minecraft client. Therefore no renderer entry is reported as Minecraft-game-ready merely because `libglfw.so`, `libng_gl4es.so` or `libmobileglues.so` is present.
