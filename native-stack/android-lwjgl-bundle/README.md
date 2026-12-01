# AXIS Android LWJGL Native Bundle

This package format allows AXIS to import **already-built** Android/Bionic ARM64 LWJGL `.so` modules. It is not a converter for Windows/Linux desktop libraries and it does not manufacture native libraries from Mojang metadata.

## Required bundle contract

The ZIP must contain `axis-lwjgl-android.json` at its root and each declared shared object under `lib/arm64-v8a/`. Every shared object is checked for ELF64 little-endian, `ET_DYN`, AArch64 (`e_machine=183`), exact file size and SHA-256 before import. The manager also reads the exact `org.lwjgl:*` version from Mojang metadata and only selects a native bundle with the same major and exact version.

LWJGL 3 bundles must provide module roles `core` and `opengl`, plus each additional JNI module emitted by the pinned Android fork and required by the exact Mojang metadata. `core` maps to `liblwjgl.so`; `opengl` maps to `liblwjgl_opengl.so`. The pinned `AngelAuraMC/lwjgl3` Android/Bionic build explicitly disables the `jemalloc` binding (`-Dbinding.jemalloc=false`), so the native bundle must not invent or require `liblwjgl_jemalloc.so`; AXIS selects LWJGL's system allocator with `-Dorg.lwjgl.system.allocator=system`. `glfw` is an Android platform backend (`libglfw.so`), not a guaranteed `liblwjgl_glfw.so` module in this fork. `openal` is the LWJGL Java binding artifact, not a native module role: OpenAL Soft is packaged by the APK as `libopenal.so` and loaded directly by LWJGL's OpenAL class. Do not invent `liblwjgl_openal.so`. LWJGL 2 bundles must provide `core`, `lwjgl2-gl`, and `lwjgl2-input`. A role label is metadata only; it does not prove JNI compatibility.

For the pinned Android/Bionic LWJGL 3.3.3 build, `platformLibraries` must include real `libfreetype.so` and `libshaderc.so` outputs in addition to any other genuine Android/Bionic dependencies needed by the selected bindings. The CI wrapper pins Shaderc release `0.0.2` by SHA-256 before using it. Platform libraries are stored as direct children of `lib/arm64-v8a/`, have their own size/hash/ELF checks, and are merged into the child-JVM library directory. Android system libraries (for example `libEGL.so`, `libGLESv2.so`, `libvulkan.so`, `libc.so`, and `liblog.so`) are explicitly blocked from being overridden.

## Build a bundle from native outputs

The native modules must already have been compiled for Android/Bionic `arm64-v8a` with a supported NDK and linked against Android system libraries. The GLFW library must be a real Android window/surface backend compatible with the Java LWJGL classes shipped in the matching Minecraft version, not a link-only stub.

Example for LWJGL 3 (replace file paths with your built outputs):

```bash
python3 scripts/package_android_lwjgl_bundle.py \
  --output IMZYY-AXIS-LWJGL3-ANDROID-ARM64.zip \
  --lwjgl-major 3 \
  --lwjgl-version 3.3.3 \
  --min-android-api 26 \
  --library core=dist/arm64-v8a/liblwjgl.so \
  --library opengl=dist/arm64-v8a/liblwjgl_opengl.so \
  --library stb=dist/arm64-v8a/liblwjgl_stb.so \
  --dependency dist/arm64-v8a/libglfw.so \
  --dependency dist/arm64-v8a/libfreetype.so \
  --dependency dist/arm64-v8a/libshaderc.so
```

Include optional module lines only when the matching Mojang version metadata lists those LWJGL artifacts; the selected native bundle must contain all roles required by that metadata.

Only include `--dependency` files that are genuine Android/Bionic ARM64 libraries and are compatible with the exact native runtime. In particular, a link-time GLFW stub is not a usable window backend; the runtime dependency must own or attach to the Android `Surface`/EGL lifecycle and expose the ABI expected by the corresponding LWJGL JNI build.

The manager imports this ZIP from the launcher's Java Core page and merges its shared objects with AXIS's own `libaxisengine.so`, APK-built `libopenal.so` (OpenAL Soft), GL4ES and MobileGlues files into a private child-JVM library directory. Conflicting filenames with different hashes are rejected.

## Important runtime boundary

ELF and checksum validation do not prove that a shared object can be loaded by Android's linker, exports every JNI symbol expected by Minecraft, or owns a Surface/EGL context. AXIS reports these checks separately. A real Minecraft launch still requires a matching Android GLFW/LWJGL implementation and device-side proof that Minecraft reaches a world and receives touch input.
