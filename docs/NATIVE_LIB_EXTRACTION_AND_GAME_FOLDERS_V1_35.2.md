# Native library extraction and game folder fix (v1.35.2)

## Problem 1: `libaxisengine.so tidak ditemukan di folder nativeLibraryDir`

The APK contained `lib/arm64-v8a/libaxisengine.so`, but Android Gradle Plugin 9 with `minSdk 26` stores native libraries uncompressed inside the APK and does not extract them. `ApplicationInfo.nativeLibraryDir` is therefore empty on the device. The launcher checks that directory on disk, and the child Bionic JVM loads `libaxisengine.so`, `libopenal.so` and the renderer libraries through `java.library.path`, so both need real files.

Fix: `app/build.gradle` now sets `packaging.jniLibs.useLegacyPackaging = true`, which makes AGP write `extractNativeLibs="true"` into the merged manifest. Every packaged `.so` is extracted to `nativeLibraryDir` at install time.

## Problem 2: mods and resource packs were not visible to Minecraft

The game runs with `--gameDir <instance>/.minecraft`, but mods, shader packs, saves and `options.txt` were written to `<instance>/mods`, `<instance>/shaderpacks` and so on, a folder Minecraft never reads.

Fix:

- `InstanceAssetManager.ensureGameLayout()` creates `mods`, `config`, `resourcepacks`, `shaderpacks`, `saves`, `screenshots` and `logs` inside `.minecraft`, and moves content from the old instance-level folders without overwriting existing files.
- The layout is ensured on instance creation, every asset import or listing, backup restore, world listing and before every game launch.
- Mod import (JAR/ZIP), Modrinth install, `.mrpack` import, shader install and the shader options profile now all target `.minecraft`.
- New resource pack import (`.zip`): requires `pack.mcmeta`, repacks a ZIP wrapped in a single folder so `pack.mcmeta` sits at the ZIP root, rejects mods and shader packs, rejects unsafe paths, and stores the file in `.minecraft/resourcepacks`. The pack then appears in Minecraft under Options > Resource Packs. AXIS does not edit `options.txt` to enable it.
- Mod import reports a loader hint: Vanilla instances do not load mods, and Fabric/Quilt need the Mod Menu mod to show a Mods screen in game.

## Not changed

Version, versionCode, workflow steps and pinned toolchain are unchanged, so the CI verification scripts and the checksum manifest logic stay valid. `SOURCE-FILES.sha256` was regenerated.
