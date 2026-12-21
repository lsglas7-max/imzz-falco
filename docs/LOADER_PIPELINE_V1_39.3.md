# AXIS v1.39.3 — loader pipeline foundation

Release metadata: Android `1.39.3-loader-pipeline-foundation` / `versionCode 45`.

## Implemented in source

- Fabric and Quilt profile preparation now validates `id`, `mainClass`, and `inheritsFrom` against the instance's selected Minecraft version.
- Loader profile JAR dependencies are resolved from the declared Maven coordinates or `downloads.artifact.path`, downloaded over HTTPS from a constrained Maven host allowlist, checked as ZIP/JAR archives, and checked against SHA-1 where profile metadata supplies it.
- The loader profile is committed only after dependency installation completes. Its status is `FABRIC_PROFILE_READY` or `QUILT_PROFILE_READY`; this is a preparation state, not proof of successful device launch.
- `MinecraftLaunchSpecBuilder` now resolves safe `inheritsFrom` chains (depth-limited, path-contained, cycle-checked), merges parent and child libraries and modern argument arrays, combines legacy `minecraftArguments`, inherits the base Minecraft client JAR/assets/Java requirement, derives Maven JAR paths for loader libraries, ignores native classifiers, and rejects corrupt or missing archives.
- Launch preflight reads the Fabric/Quilt profile when that loader is selected and checks that its root parent version matches the instance's Minecraft base version. It no longer silently uses the vanilla metadata for a Fabric/Quilt instance.
- Mod installation is gated on a prepared loader profile. A file copied into `mods/` is reported as installed-on-disk but not runtime-confirmed.

## Not implemented / not proven

- Forge and NeoForge installer JARs are still only downloaded and archive/checksum checked. They are not executed to generate versions, process installer manifests or resolve installer-side Maven dependencies.
- CurseForge modpack external dependency downloads are not implemented.
- Android APK build, real Android child-JVM execution, renderer `dlopen`, EGL world frames, input/audio, mod initialization, shaders and sustained gameplay frame-time have not been tested in this workspace.
- Resource-pack and shader-pack imports remain asset import operations; actual in-game shader support still depends on Iris/OptiFine and a compatible Android renderer.

## Tests completed in this workspace

- 15 `MinecraftLaunchSpecBuilderTest` methods compiled and passed in an isolated Java 21 host harness using a local JSON-compatible test shim. The harness tests inheritance, base client JAR selection, loader Maven classpath entries, missing-parent rejection, argument construction, native module selection and path validation. This is not an Android Gradle build.
- 71 Python tests passed across native packager, format, Gradle bootstrap, native claims, engine integration, child-process lifecycle and runtime bootstrap groups.
- `verify_project.py`, `verify_gradle_bootstrap.py`, strict workflow YAML validation, `verify_engine_components.py`, and Amethyst source-only verification passed before packaging.
- The full Android Gradle/APK build was not run because this workspace has no Android SDK/NDK and no device is attached.

## Device acceptance still required

1. Install APK on ARM64 Android and verify launcher installation/open.
2. Install Vanilla Minecraft base files, then prepare Fabric and Quilt separately; verify each generated profile and dependency list.
3. Launch each prepared profile, enter a new world, and confirm loader initialization in `latest.log`.
4. Install one minimal known-compatible mod per loader and confirm its initialization in the game log.
5. Execute Forge and NeoForge installers and implement/verify processor output before marking those loaders ready.
6. Test resource packs and Iris/OptiFine shaders independently.
7. Record average FPS, 1% low FPS, frame-time percentiles and temperature during a repeatable 10-minute gameplay scene.

A source-level pass does not substitute for these tests.
