# Third-party components and licenses — v1.36.3

AXIS remains the only launcher/runtime integration project in this repository. The entries below are low-level libraries, not another launcher engine. A build definition does not imply that a successful Android binary or playable game session has been verified.

| Component | Upstream / pinned reference | License | v1.36.3 status |
|---|---|---|---|
| OpenAL Soft | `https://github.com/kcat/openal-soft`, version `1.24.3`, commit `dc7d7054a5b4f3bec1dc23a42fd616a0847af948` | LGPL-2.0-or-later | CMake source-builds `libopenal.so` for Android/OpenSL. The CI-built LWJGL Android/Bionic 3.3.3 bundle contains the emitted `liblwjgl*.so` JNI modules plus separate `libfreetype.so` and `libshaderc.so` platform dependencies; the bundle manifest carries SHA-256 values. LWJGL ALC loads the APK-built OpenAL Soft `libopenal.so` directly. JLI exports `ALSOFT_DRIVERS=opensl`. Device playback/teardown remains unverified. |
| GL4ES | `https://github.com/ptitSeb/gl4es`, tag `v1.1.6` | MIT | Added as a CMake FetchContent Android build. Configures `ANDROID`, `NOX11`, `GBM=OFF`, `USE_ANDROID_LOG` and `DEFAULT_ES=2`; exports `libGL.so`. This is legacy OpenGL 2.1/1.5 to GLES2 compatibility, not modern GL3.2. Android build and Minecraft consumption remain unverified. |
| MobileGlues | `https://github.com/MobileGL-Dev/MobileGlues`, commit `18b34b07966bf25d62135549f5fd272ad21b8680` | LGPL-2.1 | Pinned source build added to CMake as `libmobileglues.so`; required glslang, SPIRV-Cross, xxhash and flat_hash_map submodules are fetched. Embedded JLI VM receives the Android renderer environment, including `LIBGL_GLES` absolute library path, `MG_COUNT_LAUNCH=1` and `MG_DIR_PATH` when selected. This is only the renderer-library selection path; the exact `org.lwjgl.glfw` Java/JNI window contract and device frame output remain unverified. |
| AXIS multi-touch controller | AXIS Java source `AxisTouchController` + Android `AxisTouchControlsView` | project | Multi-pointer controller/overlay source is built with the app. In v1.32 the game Activity forwards these events to the Android GLFW adapter; Minecraft camera/movement behavior is awaiting on-device verification. |
| GLFW Android fork | `https://github.com/MojoLauncher/glfw`, commit `7a6c6ceb51f20cd0db84dec2914ac1a0237051f6` | Zlib | CMake builds the Android shared `libglfw.so`; the dedicated game Activity passes its `Surface` to the Java/JNI adapter and forwards input. The exact LWJGL window ABI and in-game render still need device proof. |
| LWJGL upstream reference | `https://github.com/LWJGL/lwjgl3`, tag `3.3.3` | BSD-3-Clause | The desktop upstream release defines the matching Java/JNI API version; AXIS uses a pinned Android/Bionic source fork for version 3.3.3 native modules. LWJGL 2 Android/Bionic is not yet covered by the new source build. |
| LWJGL Android/Bionic build source | `https://github.com/AngelAuraMC/lwjgl3`, commit `6a564a8b4b1438699e9d7ccb42548e4ba454fd30`, version `3.3.3` | BSD-3-Clause | CI checks out the immutable source and cross-builds every emitted ARM64 Android/Bionic JNI module, requiring `core` and `opengl`. The fork disables jemalloc; AXIS selects the system allocator. FreeType 2.13.2 is built from a SHA-256-verified source archive, and Shaderc 0.0.2 is a pinned release asset verified by SHA-256. Both are included as required platform dependencies. `liblwjgl_glfw.so` is optional and is packaged only if the pinned build actually emits it; the separate Android platform `libglfw.so` is built from the MojoLauncher fork. OpenAL Soft is separately packaged as `libopenal.so`, not as an LWJGL module. The bundle includes per-file SHA-256 values and is auto-imported from the APK only for an exact Mojang metadata version match. Runtime loading and gameplay remain unverified. |
| Mesa Zink reference | `https://gitlab.freedesktop.org/mesa/mesa` | MIT (review component-level notices during packaging) | A preliminary Android Vulkan physical-device probe is implemented, but Mesa Gallium/Zink is not built or packaged. AXIS blocks selection unless the full runtime and device feature requirements are verified. |
| VirGL renderer reference | `https://gitlab.freedesktop.org/virgl/virglrenderer` | MIT | Not built or packaged. VirGL is a virtual GPU for a guest/host transport; AXIS currently has no QEMU/virtio host stack. |

## Runtime distribution used by v1.36.3

- **FreeType 2.13.2** — FreeType Project License (FTL); binary attribution is packaged at `app/src/main/assets/third_party_licenses/FREETYPE-NOTICE.txt`. Source archive SHA-256 `1ac27e16c134a7f2ccea177faba19801131116fd682efc1f5737037c5db224b5`, verified before Android/Bionic cross-compilation. The compiled `libfreetype.so` is included in the versioned LWJGL native bundle.
- **Shaderc 0.0.2** — Apache-2.0; the license is packaged at `app/src/main/assets/third_party_licenses/SHADERC-APACHE-2.0.txt`. `AngelAuraMC/shaderc` ARM64 Android release asset, SHA-256 `2ce2607ef50315fd9864c3774709bcfdf58a7b82fd12e9d13c6775209dd767cf`, verified before bundle packaging. It is a prebuilt upstream platform dependency, not source-compiled by AXIS.

- **AngelAuraMC Android OpenJDK 21 ARM64 JRE** — <https://github.com/AngelAuraMC/angelauramc-openjdk-build>, release asset `jre21-android-arm64.tar.xz`, download URL `https://github.com/AngelAuraMC/angelauramc-openjdk-build/releases/download/download_jre21/jre21-android-arm64.tar.xz`, pinned SHA-256 `8d41ec401ee59f7722df60ed991f81ad146e130452804bfdd8a05d3436f7bbfe`. AXIS downloads this archive only after user action and verifies the digest before extraction. This is a separately distributed JRE package associated with Amethyst's Android runtime manager; it is not the Amethyst launcher application or engine. The runtime's own license and legal notices remain part of the downloaded archive and must be retained with the installed runtime. Device execution and Minecraft integration remain unverified.
- **Apache Commons Compress** — `org.apache.commons:commons-compress:1.28.0`, Apache-2.0. Used to parse TAR archives during runtime import.
- **XZ for Java** — `org.tukaani:xz:1.10`, public-domain/0BSD licensing as published by its upstream project. Used to decode XZ-compressed runtime archives.

## Binary and provenance policy

- No placeholder `.so` or `.jar` is generated to imitate an upstream runtime component.
- No desktop Mojang native archive is renamed to `arm64-v8a` and treated as Android/Bionic.
- `native-stack/STACK_LOCK.json` is the machine-readable inventory. CI-enabled native dependencies must use a pinned upstream tag or commit and be compiled from source by CMake/Gradle.
- OpenAL Soft source build and the LWJGL OpenAL Android/Bionic JNI module are separate artifacts; both are included in the configured v1.32 build path, but loading and playback still require device proof.
- GL4ES source build is not a complete Minecraft renderer path by itself: the game still needs a compatible LWJGL/GLFW implementation to load and call `libGL.so` with a current EGL context.
- When a component is added to the APK, include its upstream license/notice files and record generated artifact SHA-256 in release evidence. GitHub Actions is configured to hash `libGL.so`, `libmobileglues.so`, OpenAL, GLFW, MojoExec, the version-matched LWJGL bundle, AXIS native libraries, the runtime bridge JAR and APK after a successful build.
- Zink/VirGL selection is gated on the actual native libraries and platform features. A Vulkan feature flag alone does not mean the device satisfies Zink's Vulkan feature requirements, and a `virglrenderer` library alone does not provide the required guest/host transport.

## Excluded project type

No launcher runtime from PojavLauncher, Amethyst, or another launcher application is included. AXIS owns launch orchestration and its process/input integration. Third-party entries above are limited to individual libraries and renderer references.

## Selectively integrated native components carried into v1.36.3

- **MojoExec** — <https://github.com/MojoLauncher/mojoexec>, pinned commit `9ec4b836e93900135bad823eaac16ebc81cf6b98`, MIT license. AXIS builds only the native helper targets `mojoexec`, `linkerhook` and `fopenhook`. It does not include the MojoLauncher application or Zink/Mesa itself.
- **MojoLauncher Android GLFW fork** — <https://github.com/MojoLauncher/glfw>, pinned commit `7a6c6ceb51f20cd0db84dec2914ac1a0237051f6`, GLFW zlib license for the GLFW code. AXIS builds the GLFW Android platform as `libglfw.so`; it does not import the launcher UI. The source is kept as a CMake-fetched dependency and the license/attribution remains upstream.

These source pins and launch adapters do not imply that hosted CI has completed, that the exact LWJGL ABI has initialized successfully, or that Minecraft has rendered a world on a device. See `docs/LOCAL_VALIDATION_V1_32.0.md` for the tested and untested boundaries.

The corresponding MIT, zlib/libpng, FreeType attribution and Apache-2.0 notices are packaged as Android assets under `app/src/main/assets/third_party_licenses/` so the native dependency acknowledgements travel with the APK.
