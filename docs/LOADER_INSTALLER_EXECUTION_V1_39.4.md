# AXIS v1.39.4 — Forge/NeoForge installer execution

## What changed

Forge and NeoForge preparation no longer stops after downloading an installer JAR. The backend verifies the official Maven SHA-1 sidecar, inspects the JAR manifest and installer entry point, and requires a recognizable headless client-install action (`installClient` or `install-client`). An installer without a client CLI action is rejected; AXIS does not attempt to automate its Swing UI.

The installer is executed as a child Java process using the selected, execution-verified Android/Bionic runtime. The process host uses `/system/bin/linker64`, the runtime's `bin/java`, an instance-scoped `.minecraft` target directory, a dedicated installer log, and a bounded timeout. The child exit code is checked. Timeout triggers TERM followed by KILL, and any non-zero exit is reported as a failed installation with the log path.

Before invocation, AXIS ensures the instance's `launcher_profiles.json` has a `profiles` map while preserving existing content. It selects the runtime Java major from the installed Minecraft version JSON's `javaVersion.majorVersion`; a known-version fallback is used only when metadata does not specify it. NeoForge installation is blocked when the required Minecraft Java major is below 17.

After an exit code of zero, AXIS does not immediately mark the loader ready. It scans the generated version profiles, requires the selected loader and exact version in the generated profile ID, resolves the `inheritsFrom` chain, checks the inherited Minecraft ID, verifies the base client JAR, and validates active dependency JAR archives. Only then is `FORGE_PROFILE_READY` or `NEOFORGE_PROFILE_READY` persisted. A later game launch and mod initialization remain separate proof stages.

Fabric/Quilt Maven dependency fallback now selects a repository based on the artifact group (Fabric, Quilt, Forge, NeoForge, SpongePowered, Mojang or Maven Central). An explicit metadata URL is preferred and must be HTTPS on the allowlist. Artifact paths are confined to the instance libraries directory and JAR contents are checked after download.

## Tests added

- `AxisLoaderInstallerRunnerSmokeTest` compiles with `javac --release 8 -Xlint:all,-options -Werror` and checks Forge/NeoForge flag construction, rejection of a client installer without the expected CLI action, successful child exit-code handling, and timeout termination.
- `AxisLoaderInstallerRunnerTest` provides equivalent JUnit coverage under the Android Gradle test task.
- `tests/test_loader_installer_pipeline.py` checks backend status ordering, runtime metadata selection, Maven repository routing and CI wiring.

These are host/process-contract and source tests. They do not download and execute a real Forge/NeoForge installer against Android/Bionic, and they do not prove a Minecraft world renders.

## Known limits

- Old Forge installer versions without a headless client-install action are rejected by design. A GUI-only installer is not reported as installed.
- A base Minecraft version and execution-verified Android/Bionic Java runtime must be installed before loader preparation.
- A successful installer and verified version JSON do not prove LWJGL/GLFW/EGL rendering, audio, input, or mod initialization inside a world.
- CurseForge modpack remote dependency resolution is still incomplete; manifest/override import is not the same as a runnable modpack install.
- Shader compilation still requires a supported shader loader (for example Iris/OptiFine) and compatible renderer. Resource-pack import is verified structurally, not by an in-game session.
- Stable frame pacing must be measured on actual ARM64 devices during gameplay; `Surface.setFrameRate` is a hint, not an FPS guarantee.

## Required acceptance tests before calling AXIS playable

1. Build and install the debug APK from the pinned Android SDK/NDK workflow on an ARM64 device.
2. Install the target Minecraft version and run the built-in Test JVM.
3. Install one Fabric, Quilt, Forge and NeoForge client profile, each using a real official installer/profile; verify the generated JSON, dependency closure and successful launch into a world.
4. Install known compatible test mods for each loader and confirm their initialization in the Minecraft log and visible in-game behavior.
5. Import and select a valid resource pack; compile and render a known compatible shader pack with Iris/OptiFine on a supported renderer.
6. Run a repeatable 15-minute world test and record 1% low FPS, frame-time p50/p95/p99, thermal state, memory pressure, audio and input responsiveness; repeat after background/foreground and relaunch.
7. Treat any JVM/native crash, missing library, shader compile error, failed mod initialization, or excessive frame-time spike as a release blocker.

Until those tests are recorded, AXIS is a source-integrated launcher under device validation, not a fully verified playable release.
