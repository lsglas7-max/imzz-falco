# IMZYY AXIS LAUNCHER LITE — v1.40.0 Bedrock Hub & Landscape

AXIS remains Imzyy's launcher: the existing AXIS design, menu, navigation, launcher features and instance flows are retained. This release hardens the existing Minecraft launch source path around the Amethyst Android GLFW/JNI bridge, Android linker namespace, embedded OpenJDK/JLI, LWJGL 3.3.3 and candidate GLES renderers without importing or replacing the AXIS launcher application. In-game renderer output remains unverified until tested on an ARM64 device.

## v1.40.0 Bedrock Hub, landscape and shader-port tools

- Launcher screens and the AXIS in-app game surface are locked to sensor landscape; the official Bedrock app keeps control of its own orientation after the import handoff.
- Bedrock `.mcpack`, `.mcaddon`, `.mcworld`, and `.mctemplate` inputs are checked before handoff. `.mcaddon` nested pack archives are recursively validated with per-archive and total expansion limits. A successful Android intent is recorded only as `HANDED_TO_MINECRAFT`, not as a confirmed game import.
- ZIP-to-MCPACK staging uses a unique temporary filename and removes partial files if the copy, size guard, or FileProvider handoff fails.
- The 12-action behavior pack contains first/third-person camera presets, fixed free-camera preset, reset, Education-only mayfly, coordinates, night vision, day, clear weather and spawnpoint. AXIS copies the selected `/function` command to clipboard; it does not inject input into the separate game process. Cheats and Game Director permission may be required.
- Java shader ZIP import validates PNG/JPEG/TGA signatures and dimensions before copying reusable images into a Bedrock PBR/Vibrant Visuals scaffold. The original Java GLSL programs are detected and reported, never claimed to be translated.
- The Bedrock status reports display refresh rate in Hz only; the actual FPS of the separate Minecraft process is not exposed through AXIS.
- Host validation includes recursive add-on inspection, 12 function entries, PBR template assets and image-signature rejection. A real Bedrock import, pack activation, shader rendering, external-game FPS and Android APK still require physical-device testing.

## v1.40.0 Pojav/Amethyst engine-only surface adoption

- Renderer selection is limited to Android Minecraft backends actually connected in source: Auto, MobileGlues and GL4ES. Zink, VirGL, ANGLE and Vulkan are not advertised as playable renderers.
- Launch preflight blocks LWJGL 2 and non-pinned LWJGL 3 versions before starting the child JVM. The current Amethyst Android GLFW/native stack is pinned to LWJGL 3.3.3.
- Child-JVM status is named `minecraft-main-invoked`, not `running`. This means only that Minecraft main(String[]) was called; it does not prove a menu or world rendered. World, mods, shader and frame-time proof flags remain false.
- Render scale is disclosed as a saved preference only; framebuffer scaling is not implemented.
- App metadata is `1.40.0-bedrock-hub-landscape` / versionCode 52.

The Mojang Vanilla installer now performs a bounded metadata-only preflight, checks the execution-verified Bionic Java runtime and packaged ARM64 native candidates before fetching the asset index, estimates remaining payload and free storage before any game binaries, resumes interrupted payloads with HTTP Range when supported, and refuses silent restart when a server does not support Range (the unusable partial is removed and a fresh estimate is required). It distinguishes SHA-1 verified cache from untrusted resumable partial bytes. Storage availability that cannot be measured fails closed.

See `docs/ZALITH_ENGINE_ONLY_ADOPTION.md` for the engine-only reuse decision, `docs/DEEP_AUDIT_V1_39.7.md` for the source audit, test evidence, mobile-data accounting and hard device-validation limits. This is not yet a fully verified playable release.

## v1.39.4 Forge/NeoForge installer execution

- `AxisGameSurfaceActivity` owns the Android `SurfaceView` and passes its `Surface` to the Amethyst `JREUtils` bridge before JLI starts.
- The Android-side Amethyst bridge receives a stable ART `Application` global reference and ART `JavaVM` pointer through `DALVIK_APPLICATION` and `DALVIK_JAVAVM`, using the same pointer format as upstream Amethyst.
- The upstream `JREUtils` wrapper loads `libexithook.so` before PojavExec/GLFW, then `setLdLibraryPath` updates Android Bionic's runtime linker namespace with the app native directory and the JRE `lib/server`, `lib/jli`, `lib`, and ARM64 subdirectories. Setting only the environment string is not treated as sufficient.
- MobileGlues is configured as the GLES 3 renderer and EGL provider; GL4ES is loaded as `libng_gl4es.so` with GLES 2 and leaves EGL ownership to Android/Amethyst.
- The embedded JLI bootstrap verifies LWJGL core/OpenGL, OpenAL Soft, the selected renderer, Amethyst GLFW classes, ART bridge handles and the Minecraft main entry point before reporting `minecraft-main-invoked`; this is not a world-render success signal.
- Fixed a critical LWJGL native binding configuration bug: `org.lwjgl.opengl.libname` now points to the absolute `liblwjgl_opengl.so` JNI binding, and `org.lwjgl.openal.libname` points to the absolute `libopenal.so` OpenAL Soft implementation. GL4ES/MobileGlues are selected independently through the Amethyst renderer environment, never as LWJGL JNI binding libraries.
- The launch host validates both binding libraries, pins their absolute paths into the child JVM, and rejects metadata/extra JVM arguments that attempt to replace AXIS-owned LWJGL native paths. The child bootstrap repeats this configuration before any LWJGL class initialization.
- Added host regression tests for the exact GL/OpenAL library paths and added them to GitHub Actions. This proves command/property construction on the host, not Android `dlopen`, EGL context creation or Minecraft rendering on a device.
- AXIS input remains routed from the Surface-owning Activity through Amethyst `CallbackBridge`; keyboard, touch, mouse, wheel and text callbacks are not redirected to a diagnostic renderer.
- Renderer/gameplay readiness is reported only after device-side world-frame verification; package presence remains a native-library candidate, not a ready renderer.
- The per-instance FPS cap and VSync settings are now applied to Minecraft's `options.txt` in both automatic and manual performance modes. The selected FPS target is also forwarded to the real game `Surface` as an Android 11+ frame-rate hint.
- Render scale remains a stored preference only; no framebuffer interception or Minecraft renderer hook is claimed. Zink/Mesa, VirGL/QEMU, LWJGL 2 Android and complete Mojang Android/Bionic native replacements remain outside this source release.
- Android app release metadata is `1.39.4-forge-neoforge-installer` / versionCode `46`; the runtime bridge and desktop module are versioned `1.39.4`.
- Forge and NeoForge installer execution is now wired through the verified Android/Bionic child-JVM host. The downloaded installer must expose an explicit headless client action; otherwise AXIS rejects it. Success is recorded only after the generated version profile inherits the requested Minecraft version, the base client JAR is valid, and active dependency JARs pass archive checks.
- Installer Java selection reads Mojang's installed `javaVersion.majorVersion` metadata first and uses a version fallback only when that metadata is unavailable. Forge recommended/latest promotions are preferred when no exact version override is selected.
- Loader Maven fallback repositories are selected by artifact group (Fabric, Quilt, Forge, NeoForge, SpongePowered, Mojang or Maven Central); metadata-provided HTTPS artifact URLs remain preferred and host-allowlisted.
- A separate Java 8-compatible child-installer smoke test covers command construction, unsupported installer rejection, child exit status and timeout termination. This is a host test, not proof that an actual Forge/NeoForge installer completed on Android.

## v1.38.0 changes (carried forward)

- Keeps AXIS UI, menus, design, instance manager and launcher features unchanged.
- Uses LWJGL's system allocator on Android/Bionic (`-Dorg.lwjgl.system.allocator=system`) because the pinned Android build does not ship a `jemalloc` JNI library. This matches the Android runtime policy used by Amethyst when jemalloc is unavailable.
- Removes `jemalloc` from required Android JNI bundle roles while retaining other Mojang-declared LWJGL modules and exact version matching.
- Uses one shared module-requirement policy for launch preflight and the Java Core status screen, preventing a verified bundle from being reported differently by the two paths.
- Checks the existing bundle against every module required by the selected Minecraft instance before deciding that the embedded APK bundle is unnecessary. An incomplete imported bundle can no longer block importing the complete built-in bundle.
- Reports missing required modules and fails with a specific diagnostic instead of a generic "bundle tidak tersedia" message.
- GitHub Actions extracts the native bundle back out of the finished APK and verifies its manifest, exact LWJGL version, ELF64/AArch64 identity, file sizes and SHA-256 values.
- Release metadata is aligned to Android `versionCode 41`, runtime bridge `1.38.0`, desktop module `1.38.0`, native stack lock and GitHub Actions artifacts.

## Loader pipeline update

- Fabric and Quilt preparation now downloads the official profile, verifies the parent Minecraft version, installs profile Maven JAR dependencies into the instance `.minecraft/libraries` folder, and records a ready-for-preflight status only after those files pass ZIP validation and any provided SHA-1 checks.
- The launch builder resolves `inheritsFrom` chains, merges parent/child library and argument metadata, uses the base Minecraft client JAR, derives Maven artifact paths when profile entries omit `downloads.artifact.path`, and rejects missing/cyclic parent metadata or corrupt JARs.
- Launch preflight selects the installed Fabric/Quilt profile instead of silently launching the vanilla JSON. Mod installation is blocked unless the selected loader profile is installed; a copied mod file is still not claimed as runtime-loaded until game logs confirm it.
- Forge and NeoForge now invoke the official client installer through AXIS's Android/Bionic child-JVM process host. The installer is accepted only when its own Main-Class exposes a recognized client CLI action; generated profiles, Minecraft parent version, base client JAR and active dependency JARs are checked before the instance is marked ready. Older installers without a headless client CLI are rejected. Actual Android installer execution is still unverified in this workspace. CurseForge modpack dependency acquisition is not complete either.

## Runtime/build model

The source ZIP intentionally contains no fabricated `.so` or `.jar` binaries. GitHub Actions checks out pinned upstream sources, cross-builds the Android/Bionic ARM64 LWJGL natives and Amethyst bridge assets, embeds them into the APK, and verifies their manifests and ELF identities. The Minecraft world-render path is still unverified on a physical Android device; renderer, sound, controls, mod loading and frame-time stability cannot be declared playable from source tests alone. This release adds a real Forge/NeoForge installer child-process path but is not a claim that the entire launcher is device-proven. See `docs/LOADER_INSTALLER_EXECUTION_V1_39.4.md` and the historical `docs/LOADER_PIPELINE_V1_39.3.md`.

## Verification boundary

Source-level tests verify the JNI launch boundary, ART handle export, linker namespace path update, module filtering, bootstrap ordering, workflow structure and source checksums. This workspace cannot run the hosted Android SDK/NDK pipeline or a physical-device Minecraft session. The actual execution proof still requires a built APK on ARM64 hardware: successful installation, JRE boot, renderer `dlopen`, Minecraft world frames, audio and touch/keyboard/mouse gameplay. In-game mod and shader loading are not claimed.

## Validate

```bash
./scripts/verify_source_checksums.sh
python3 -m unittest tests/test_amethyst_backend_packager.py tests/test_clean_format.py tests/test_audit_android_native_stack.py tests/test_gradle_bootstrap.py tests/test_android_lwjgl_bundle_packager.py tests/test_native_stack_claims.py tests/test_engine_component_integration.py tests/test_child_process_lifecycle.py tests/test_runtime_bootstrap.py tests/test_loader_installer_pipeline.py -v
python3 scripts/clean_format.py --check
python3 scripts/verify_workflow_yaml.py .github/workflows/android.yml
python3 scripts/verify_gradle_bootstrap.py
python3 scripts/verify_project.py
python3 scripts/verify_engine_components.py
python3 scripts/verify_amethyst_backend.py --source-only
```

See `docs/LOADER_INSTALLER_EXECUTION_V1_39.4.md`, `docs/LOADER_PIPELINE_V1_39.3.md`, `docs/RELIABILITY_FIXES_V1_39.2.md`, `docs/LOCAL_VALIDATION_V1_39.1.md`, `docs/THIRD_PARTY.md` and `native-stack/STACK_LOCK.json` for upstream pins, test scope and integration boundaries.

Native library candidates and the JLI path are wired in source; actual renderer/world-frame readiness is deliberately not reported until proven on device. Fabric/Quilt metadata/classpath integration and Forge/NeoForge headless installer execution are wired in source, but actual loader installation, game launch, mod initialization and shader compilation still require Android device acceptance tests.

## CI checkout hotfix

- Amethyst is pinned to the exact upstream commit `7eea3d49dd1e1e0ac577e5606ab5d95f2e3f42fc` instead of the abbreviated `9423d60` reference.
- Amethyst submodules are fetched in a separate retryable step with diagnostics.
- Runtime/library integration, AXIS UI and launcher features are otherwise unchanged.
- See `docs/CI_AMETHYST_CHECKOUT_FIX.md` for the incident note and remaining CI/device verification gates.

Packaging the `org.lwjgl.glfw` bridge does not by itself make Minecraft's GLFW initialization playable; the game launch path must also establish the Android Surface, ART handles, Amethyst callbacks, Bionic linker namespace and renderer before invoking the Minecraft main class.

## v1.40.0 — Pojav/Amethyst engine surface core (engine-only)

AXIS keeps its own launcher screens and in-game touch-control overlay. The Android game window/native bridge lifecycle is now encapsulated in `AxisPojavEngineHost`, an AXIS adapter following the Pojav/Amethyst `MinecraftGLSurface` lifecycle: retain the Android `Surface` as the native window, set the Bionic linker namespace, initialize the PojavExec GLFW bridge, bind the window, forward size/cursor updates, support Surface recreation, and release the bridge in a bounded/idempotent teardown. The existing AXIS launcher UI is not replaced.

This is a selective Pojav/Amethyst surface-host integration, not a claim that the complete Amethyst `Tools.launchMinecraft()` pipeline or a playable Minecraft build has been imported. The current AXIS launch-spec/JLI pipeline remains in use. Android EGL/GLFW context creation and Minecraft world rendering still require Android device verification.
