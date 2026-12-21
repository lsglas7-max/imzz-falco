# AXIS v1.39.4 — real validation record

Date: 2026-12-19

This record separates host/source checks from Android device acceptance. A passing host check is not evidence that Minecraft has rendered a world on Android.

## Source changes in this package

- Fabric and Quilt profiles are downloaded from their loader metadata endpoints, their Maven artifacts are resolved into the instance library tree, `inheritsFrom` is resolved by the launch builder, and preflight selects the generated loader version rather than silently selecting Vanilla.
- Forge and NeoForge are downloaded as official installer JARs. The downloaded file's SHA-1 sidecar is checked. AXIS inspects the installer manifest/profile and requires a recognizable headless client-install action. The installer is launched through the Bionic child-JVM process host with a timeout, log file and exit-code check.
- Forge/NeoForge are not marked profile-ready until the generated version JSON matches the selected loader/version, resolves to the requested Minecraft parent, has a valid base client JAR, and the active dependency JARs pass ZIP/JAR checks.
- Runtime major selection reads the installed Minecraft `javaVersion.majorVersion` metadata first. A known-version fallback is used only if the metadata is absent.
- Maven dependency fallback is routed by group to Fabric, Quilt, Forge, NeoForge, SpongePowered, Mojang or Maven Central repositories, with HTTPS host restrictions.
- Renderer status remains candidate-only until device-side world-frame proof. FPS/VSync options and Android frame-rate hint are wired; render scale remains a saved preference and is not applied to a Minecraft framebuffer.

## Executed host tests

The following commands were executed from the repository root:

```bash
python3 scripts/verify_project.py
python3 scripts/verify_workflow_yaml.py .github/workflows/android.yml
python3 scripts/clean_format.py --check
python3 scripts/verify_gradle_bootstrap.py
python3 scripts/verify_engine_components.py
python3 scripts/verify_amethyst_backend.py --source-only
python3 -m unittest tests.test_loader_installer_pipeline tests.test_native_stack_claims tests.test_engine_component_integration tests.test_child_process_lifecycle tests.test_runtime_bootstrap -v
python3 -m unittest tests.test_amethyst_backend_packager tests.test_clean_format tests.test_audit_android_native_stack tests.test_gradle_bootstrap tests.test_android_lwjgl_bundle_packager tests.test_loader_installer_pipeline -v
javac --release 8 -Xlint:all,-options -Werror -d /tmp/axis-loader-runner-smoke app/src/main/java/com/imzyyaxis/launcher/AxisLoaderInstallerRunner.java tests/AxisLoaderInstallerRunnerSmokeTest.java
java -cp /tmp/axis-loader-runner-smoke com.imzyyaxis.launcher.AxisLoaderInstallerRunnerSmokeTest
g++ -std=c++17 -Wall -Wextra -Werror -pthread -Iapp/src/main/cpp tests/axis_input_router_test.cpp -o /tmp/axis-input-router-test
/tmp/axis-input-router-test
node --check app/src/main/assets/axis.js
bash -n gradlew
```

Results:

- Python test group 1: 54 tests passed.
- Python test group 2: 33 tests passed. The 5 loader-pipeline tests are intentionally repeated in both groups; this is 82 distinct Python tests across 87 test executions.
- `AxisLoaderInstallerRunnerSmokeTest`: 5/5 passed (Forge/NeoForge command contract, fail-closed unsupported installer, child exit code and timeout handling).
- Android GLFW/runtime bridge Java sources compiled with `javac --release 8`; key bridge classes reported class-file major version 52.
- Host C++ JNI shared library compiled with `-Wall -Wextra -Wformat=2 -Wshadow -Werror`; Java tests for performance options, child-JVM launch arguments, LWJGL event consumer, touch controller, game-loop/frame pacing, OpenAL adapter and JNI/native IPC passed.
- Native C++ input-router test passed.
- Project verification, workflow YAML, source formatting, Gradle pin, engine-component integration, Amethyst source wiring, JS syntax and shell syntax checks passed.

## Not tested / release blockers

- This workspace has no Android SDK/NDK, `adb`, or `sdkmanager` configured. No APK was built or installed here.
- No Android ARM64 device was available. Therefore no Android/Bionic runtime boot, real Forge/NeoForge installer execution, Minecraft main-menu launch, world rendering, in-game mod initialization, audio or touch/camera session was verified.
- CurseForge import currently handles manifest and overrides only; remote mod dependency acquisition remains incomplete and requires a proper CurseForge API integration/credentials.
- OptiFine import is still an installer-file import, not an executed installer. Iris/OptiFine shader-loader integration and actual shader compilation are not proven.
- Resource packs and shader ZIPs are structurally validated and copied into their expected folders. In-game activation/compatibility is not proven.
- Render scale is stored only. Zink/Mesa and VirGL are not implemented. MobileGlues/GL4ES candidate wiring is not device-proven.
- FPS stability cannot be promised from a frame-rate hint. A repeatable ARM64 gameplay benchmark with frame-time p50/p95/p99, 1% lows, thermal and memory measurements is required.

## Acceptance gate before calling AXIS playable

1. Build the APK using the pinned Android SDK/NDK workflow and install it on an ARM64 Android device.
2. Boot the bundled/downloaded Bionic JRE and pass Test JVM.
3. Install the intended Vanilla version and enter a world before testing loaders.
4. Install Fabric, Quilt, Forge and NeoForge one at a time on supported Minecraft versions. Preserve installer logs, verify resulting profile/dependency closure, and launch each into a world.
5. Install at least one known-compatible mod on every loader and prove initialization using game logs plus its visible behavior.
6. Test resource pack selection in-game. Install a compatible Iris/OptiFine path, compile a known compatible shader and capture the shader log.
7. Run a repeatable 15-minute gameplay test; record FPS 1% lows, frame-time p50/p95/p99, thermal state, memory pressure, audio and input responsiveness. Repeat after background/foreground and a cold relaunch.

Until the device acceptance evidence exists, this is a source-integrated engineering build, not a verified fully playable launcher.
