# Third-party components and licenses — v1.26.0

AXIS remains the only launcher/runtime integration project in this repository. The entries below are low-level libraries, not another launcher engine. A build definition does not imply that a successful Android binary or playable game session has been verified.

| Component | Upstream / pinned reference | License | v1.26.0 status |
|---|---|---|---|
| OpenAL Soft | `https://github.com/kcat/openal-soft`, version `1.24.3`, commit `dc7d7054a5b4f3bec1dc23a42fd616a0847af948` | LGPL-2.0-or-later | CMake FetchContent source build remains enabled; `axisengine` links this target and exposes AXIS-only diagnostic OpenAL JNI open/status/close calls. A Java adapter source attempts to load the version-matched LWJGL binding and fails closed, but the Android-patched LWJGL OpenAL JAR and native JNI module remain absent. |
| GL4ES | `https://github.com/ptitSeb/gl4es`, tag `v1.1.6` | MIT | Added as a CMake FetchContent Android build. Configures `ANDROID`, `NOX11`, `GBM=OFF`, `USE_ANDROID_LOG` and `DEFAULT_ES=2`; exports `libGL.so`. This is legacy OpenGL 2.1/1.5 to GLES2 compatibility, not modern GL3.2. Android build and Minecraft consumption remain unverified. |
| MobileGlues | `https://github.com/MobileGL-Dev/MobileGlues`, commit `18b34b07966bf25d62135549f5fd272ad21b8680` | LGPL-2.1 | Pinned source build added to CMake as `libmobileglues.so`; required glslang, SPIRV-Cross, xxhash and flat_hash_map submodules are fetched. Child JVM receives the Android renderer environment, including `LIBGL_GLES` absolute library path, `MG_COUNT_LAUNCH=1` and `MG_DIR_PATH` when selected. Matching LWJGL/GLFW integration and NDK/device verification remain open. |
| AXIS multi-touch controller | AXIS Java source `AxisTouchController` + Android `AxisTouchControlsView` | project | Multi-pointer controller/overlay source is built with the app and runtime bridge JAR. It is a project-owned input mapper, not a vendored upstream GLFW implementation; the diagnostic Activity and Minecraft window integration remain separate. |
| GLFW Android reference | `https://github.com/MojoLauncher/glfw`, commit `7a6c6ceb51f20cd0db84dec2914ac1a0237051f6` | Zlib | Android fork reference only; not yet built into AXIS or proven to export the ABI expected by the selected LWJGL build. |
| LWJGL upstream reference | `https://github.com/LWJGL/lwjgl3`, tag `3.3.3` | BSD-3-Clause | Upstream desktop version reference only; desktop natives are not Android/Bionic builds. AXIS now selects major version 2 or 3 in launch metadata but does not ship the Android ABI. |
| LWJGL Android fork reference | `https://github.com/FCL-Team/LWJGL-Pojav`, branch `wip/rebase_3.3.3` | BSD-3-Clause | Archived fork, not adopted into this release. Its Android build script fetches additional binary dependencies outside the AXIS pin/verification policy, so it requires a clean dependency audit and reproducible rebuild before adoption. |
| Mesa Zink reference | `https://gitlab.freedesktop.org/mesa/mesa` | MIT (review component-level notices during packaging) | A preliminary Android Vulkan physical-device probe is implemented, but Mesa Gallium/Zink is not built or packaged. AXIS blocks selection unless the full runtime and device feature requirements are verified. |
| VirGL renderer reference | `https://gitlab.freedesktop.org/virgl/virglrenderer` | MIT | Not built or packaged. VirGL is a virtual GPU for a guest/host transport; AXIS currently has no QEMU/virtio host stack. |

## Binary and provenance policy

- No placeholder `.so` or `.jar` is generated to imitate an upstream runtime component.
- No desktop Mojang native archive is renamed to `arm64-v8a` and treated as Android/Bionic.
- `native-stack/STACK_LOCK.json` is the machine-readable inventory. CI-enabled native dependencies must use a pinned upstream tag or commit and be compiled from source by CMake/Gradle.
- OpenAL Soft source build is not its LWJGL OpenAL Java/JNI binding. The native module can be packaged without proving that Minecraft can load OpenAL through LWJGL.
- GL4ES source build is not a complete Minecraft renderer path by itself: the game still needs a compatible LWJGL/GLFW implementation to load and call `libGL.so` with a current EGL context.
- When a component is added to the APK, include its upstream license/notice files and record generated artifact SHA-256 in release evidence. GitHub Actions is configured to hash `libGL.so`, `libmobileglues.so`, OpenAL, AXIS native libraries, the runtime bridge JAR and APK after a successful build.
- Zink/VirGL selection is gated on the actual native libraries and platform features. A Vulkan feature flag alone does not mean the device satisfies Zink's Vulkan feature requirements, and a `virglrenderer` library alone does not provide the required guest/host transport.

## Excluded project type

No launcher runtime from PojavLauncher, Amethyst, or another launcher application is included. AXIS owns launch orchestration and its process/input integration. Third-party entries above are limited to individual libraries and renderer references.

## Selectively integrated native components in v1.29.0

- **MojoExec** — <https://github.com/MojoLauncher/mojoexec>, pinned commit `9ec4b836e93900135bad823eaac16ebc81cf6b98`, MIT license. AXIS builds only the native helper targets `mojoexec`, `linkerhook` and `fopenhook`. It does not include the MojoLauncher application or Zink/Mesa itself.
- **MojoLauncher Android GLFW fork** — <https://github.com/MojoLauncher/glfw>, pinned commit `7a6c6ceb51f20cd0db84dec2914ac1a0237051f6`, GLFW zlib license for the GLFW code. AXIS builds the GLFW Android platform as `libglfw.so`; it does not import the launcher UI. The source is kept as a CMake-fetched dependency and the license/attribution remains upstream.

These source pins do not imply that the new libraries have already been built by hosted CI, packaged in an APK, loaded on a device, or consumed by Minecraft. See `docs/NATIVE_INTEGRATION_AUDIT_V1_29.0.md`.

The corresponding MIT and zlib/libpng notices are also packaged as Android assets under `app/src/main/assets/third_party_licenses/` so the native dependency acknowledgements travel with the APK.
