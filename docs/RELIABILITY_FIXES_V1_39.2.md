# AXIS v1.39.2 — runtime path and asset reliability

Release metadata: Android `1.39.2-asset-runtime-reliability` / `versionCode 44`.

## Changes in this source revision

- Add the architecture-specific JLI directory (`lib/aarch64/jli`) to both Android linker namespace setup and native process `LD_LIBRARY_PATH`. This closes a runtime library-resolution gap for Android ARM64 JRE layouts that keep `libjli.so` under the architecture-specific JLI directory.
- Redirect native stdout/stderr before renderer/JVM `dlopen()` and log the failing library path plus Bionic `dlerror()` details into the session log. The session status now carries that log path.
- Stop exposing packaged renderer/GLFW/JNI files as a verified Minecraft renderer. The launcher now reports native candidates separately from actual device-rendered gameplay; renderer and Minecraft-ready flags remain false until that test is implemented and passed.
- Add a strict bounded archive validator for imported assets. Resource packs must contain root `pack.mcmeta`, a valid `pack` object and an `assets/` payload. Shader packs must contain a root `shaders/` tree with recognised shader source files. Ordinary Java library JARs no longer pass as mods merely because they contain a `.class` file or a generic manifest.
- Add Android document-picker import, per-instance storage, list and delete support for resource packs and local shader ZIPs.
- Validate downloaded Modrinth shader ZIPs after checksum verification and remove them if their internal layout is not a shader pack.
- Import success messages now distinguish a validated/copy-installed file from a loader or game that actually loaded it. Modrinth mod downloads are also checked for recognized mod metadata before they are committed to the instance.

## Important runtime boundaries

- Resource packs are copied into the instance `resourcepacks/` folder after validation. The player selects them inside Minecraft under **Options → Resource Packs**; this launcher does not force-enable them.
- Shader packs are copied into `shaderpacks/` after structural validation. They still need a compatible Iris/OptiFine loader and a renderer that supports the selected shader. ZIP validation is not a shader compile test.
- Mods are validated and copied to `mods/`, but this source still does not flatten/merge Fabric or Quilt loader profiles into the actual launch metadata or run Forge/NeoForge installers. Modrinth downloads and MRPACK imports are labelled as copied/imported files, not active mods. A copied JAR is not proof that a loader ran it. Use the UI's loader status and do not interpret file import as in-game activation.
- The actual Android SDK/NDK build and device launch must run in CI/on an ARM64 device. This workspace does not contain an Android SDK/NDK or a device, so it cannot produce a verified APK or prove renderer startup, world rendering, mod loading, shader compilation, or stable FPS.

## Validation commands

```bash
python3 scripts/verify_project.py
python3 scripts/verify_workflow_yaml.py .github/workflows/android.yml
python3 scripts/verify_engine_components.py
python3 scripts/verify_amethyst_backend.py --source-only
python3 -m unittest discover -s tests -v
```

The Android unit tests include synthetic valid/invalid resource-pack, shader-pack and mod-JAR ZIP cases. Run `./gradlew :app:testDebugUnitTest` in an Android SDK-enabled environment to execute them.
