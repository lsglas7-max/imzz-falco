# Engine implementation status — v1.40.0

## v1.40.0 Vanilla preflight, data estimate and resumable downloader

- Reordered Vanilla installation so the Mojang manifest and version JSON are fetched first; the backend validates an already installed Android/Bionic Java runtime with a prior successful `java -version` probe, exact LWJGL 3.3.3, pinned Amethyst/GLFW package candidates and ARM64 native ELF files before the asset index is fetched. No client JAR, libraries or asset objects are downloaded during this stage.
- Added a combined 24 MiB metadata preflight budget, 3 GiB session payload cap, 512 MiB per-artifact cap, asset-object-count cap, SHA-1 verification and a 128 MiB storage reserve. If Android reports unavailable/unknown free space, installation fails closed.
- A second confirmation shows metadata bytes already consumed, remaining network bytes, SHA-1 verified cache, untrusted partial bytes that can be resumed, and additional storage needed. Estimates exclude HTTP/TLS/redirect overhead and explicitly exclude separate runtime/native/mod/resource/shader downloads.
- `.axis-part` downloads resume from the actual offset using HTTP Range. A non-Range response is rejected before reading its second body; the unusable partial is deleted and the next estimate counts the full artifact. Size/hash failures stop without a blind retry. A host HTTPS integration harness tests interrupted transfer resume, no-Range servers, bad hashes and byte estimates against the actual Java installer implementation.
- The estimator no longer counts partial files as verified cache and subtracts their size from the remaining network amount. Previously verified cache is counted only after size and SHA-1 verification. A Java integration test verifies this accounting.
- These are source-level protections for the Vanilla Mojang installer, not a proof of gameplay. The package preflight only validates candidate native files and a prior Bionic `java -version` execution. `deviceEglSurfaceVerified`, `childJvmGlfwWindowVerified`, `rendererDlopenVerified`, `audioPlaybackVerified`, `gameInputVerified`, `deviceWorldRenderVerified` and `gameplayReadinessVerified` remain false. A real ARM64 APK and device test are still required.

## v1.39.6 LWJGL native library binding correction

- Fixed the embedded-JVM native binding selection: LWJGL's `org.lwjgl.opengl.libname` points to the Android LWJGL JNI binding `liblwjgl_opengl.so`, not the GLES implementation `libng_gl4es.so` / `libmobileglues.so`.
- Configured `org.lwjgl.openal.libname` to the absolute APK-native `libopenal.so` OpenAL Soft implementation before LWJGL ALC initialization.
- `AxisJvmHost` verifies both libraries exist in the canonical merged ARM64 native directory and rejects attempts by metadata or extra JVM arguments to replace AXIS-owned paths. `AxisGameBootstrap` repeats the verified property setup before initializing GLFW/GL/OpenAL classes.
- Regression tests verify the exact paths, prevent renderer/JNI library confusion, compile the bridge as Java 8, and are included in CI. Host JNI smoke covers the child input IPC boundary and test-only OpenAL stubs.
- These fixes address a concrete source-level launch defect but do not establish Android `dlopen`, EGL context creation, Minecraft menu/world frames, device audio, mod initialization, shader compilation or stable frame pacing. APK/device acceptance remains mandatory.

## v1.39.4 loader pipeline foundation

- The dedicated `:axis_game` Activity owns the Android `SurfaceView`, retains the `ANativeWindow`, binds it to the Amethyst `JREUtils.setupBridgeWindow` path and forwards gameplay input through Amethyst `CallbackBridge`.
- AXIS now supplies the Android ART `Application` global-reference handle and ART `JavaVM` pointer expected by the Amethyst native bridge through `DALVIK_APPLICATION` and `DALVIK_JAVAVM`. The pointer representation matches the upstream native `jObjectToString` and `getJavaVMPointer` helpers.
- The Android `JREUtils.setLdLibraryPath` JNI contract is included and called before JLI. It updates Bionic's linker namespace with the merged app native library directory plus the JRE server/JLI/runtime library directories. This complements the JLI process environment and is required for transitive Android/Bionic library resolution.
- The JRE library search now includes `lib/aarch64/jli` in Android linker namespace and native `LD_LIBRARY_PATH`; native `dlopen()` failures are written to the per-session log.
- Renderer candidates are no longer reported as a ready Minecraft game renderer: `minecraftRendererGameBridgeReady`, `minecraftDeviceRenderVerified`, `eglSurfaceIntegrated` and `minecraftReady` stay false until real device gameplay is verified.
- Resource-pack and shader-pack imports validate ZIP structure before copying; a validated shader pack still needs Iris/OptiFine and a compatible renderer.
- Fabric/Quilt profiles install their declared Maven JAR dependencies into the instance library directory. Launch preflight selects the child loader profile, resolves `inheritsFrom`, inherits the base Minecraft client JAR/assets, merges parent and child libraries/arguments, and validates JAR archives. Maven fallback repositories are selected from the dependency group and restricted to HTTPS allowlisted hosts.
- Forge/NeoForge installers now run as headless child JVM processes through `AxisNativeEngine.spawnJvmProcess` / `waitJvmProcess` / `signalJvmProcess`, using the selected execution-verified Android/Bionic runtime. An installer without an explicit client CLI action is rejected; nonzero exit and timeout fail the operation and preserve a per-installer log. READY is set only after the generated loader profile inherits the requested Minecraft version and the base client/dependency JARs validate.
- Installer Java selection uses the installed Mojang version JSON `javaVersion.majorVersion` before a known-version fallback. The installer-runner host smoke tests exercise CLI argument selection, rejection, child exit code and timeout termination; they do not execute a real Forge/NeoForge installer.
- Mods remain staged files until the in-game loader log proves initialization. CurseForge remote dependency resolution remains incomplete.
- Renderer selection matches Amethyst's ABI: MobileGlues uses `libmobileglues.so`, GLES 3 and the MobileGlues EGL provider; GL4ES uses `libng_gl4es.so` for GLES 2 and does not masquerade as an EGL provider.
- `AxisGameBootstrap` validates native files, renderer identity, LWJGL/OpenAL libraries, Amethyst GLFW classes, ART bridge variables and Minecraft's public static main entry before transitioning the JVM bootstrap status to `running`. This does not prove a rendered world frame.
- Backend capability flags expose packaged bridge/native candidates separately from gameplay verification. The UI says NOT VERIFIED until a Minecraft world frame is proven; a packaged library is shown as LIBRARY ONLY.
- Minecraft FPS cap and VSync are now written to `options.txt` even when the automatic quality profile is disabled. When enabled, the user-selected cap/VSync are merged into the thermal/resource tier instead of being overwritten.
- The actual game `Surface` receives `Surface.setFrameRate()` on Android 11+ as a display cadence hint; Minecraft still owns its renderer and loop.
- Android app metadata is `1.39.4-forge-neoforge-installer` / versionCode `46`; runtime bridge and desktop module are `1.39.4`.
- Local validation scope is source/static and selected Python tests. The new Android JUnit archive-validator tests require an Android SDK-enabled Gradle runner; this workspace has no Android SDK/NDK and cannot claim a local APK install or device-render test.
- Android NDK APK assembly, hosted Actions, real Forge/NeoForge installer completion and in-game device validation remain external execution steps; this source report does not substitute a device launch.

# Engine implementation status — v1.32.0 (historical v1.31.0 notes retained)

## v1.31.0 Android Java 21 runtime bootstrap

- Added a built-in downloader for the ARM64 Android/Bionic Java 21 JRE distributed for Amethyst. The exact GitHub release asset URL and SHA-256 are pinned in `RuntimeArchiveManager`; the installer rejects a checksum mismatch before extraction.
- Added manual ZIP and TAR.XZ runtime import. TAR extraction preserves executable bits and supports safe in-root relative symbolic links and existing-file hard links while rejecting absolute paths, traversal, special files, duplicate file paths, oversized entries and excessive archive/entry sizes.
- Added runtime validation for ELF64 little-endian AArch64 `bin/java`, `/system/bin/linker64`, `libjvm.so` and `JNI_CreateJavaVM`, plus Java major-version validation for the recommended archive.
- Added asynchronous download/import and progress updates to Java Core. The UI identifies the selected source, reports the checksum-verified package, and does not equate a successful import with a ready game.
- Runtime metadata remains `executionVerified=false` and `launchReady=false`. Device-level `java -version`/Test JVM and a functioning Minecraft LWJGL/GLFW/Surface/EGL bridge are still required.
- No Amethyst launcher UI, account manager, instance manager or application engine was imported; only its separately distributed Android OpenJDK runtime archive is used as an optional runtime source.
- Bumped app version to `1.31.0-android-jre-bootstrap` / versionCode 33 and aligned workflow/module metadata.

## v1.31.0 process lifecycle and branded notification (carried forward)

- Added the AXIS foreground runtime service and notification: `LAUNCHER BY IMZYY`.
- Added Android 13+ POST_NOTIFICATIONS request behavior and Android 14+ `specialUse` foreground-service declaration.
- Added child PID/version tracking, notification stop action, SIGTERM followed by a five-second SIGKILL fallback, and finish cleanup.
- Prevented `MainActivity.onDestroy()` from detaching game input or ending the child session while the foreground service is active.
- Deferred executor/input shutdown until the process monitor sees the child exit.
- Added a CLOEXEC pipe handshake around `fork`/`execve` so pre-exec failures return their errno before a PID is accepted.

## Remaining Minecraft engine limitations

The v1.31.0 changes add a missing Java runtime distribution and carry forward process-lifecycle improvements; they do not finish the Minecraft Android engine. The separate child JVM still does not share the Activity's `Surface`/`ANativeWindow`. Version-matched LWJGL 2/3 Android Java/JNI modules, the actual GLFW/Surface/EGL handoff inside the Minecraft process, LWJGL OpenAL bindings, a complete Mojang Android/Bionic native dependency set, and tested in-game touch/input remain outstanding. Zink/Mesa and VirGL/QEMU are optional renderer directions, not prerequisites that this release pretends to have delivered. The launcher must continue to report Play as blocked until the relevant runtime and device gates pass.

The prior v1.29.0 native-component selection history and audit remain in `docs/NATIVE_INTEGRATION_AUDIT_V1_29.0.md` and `docs/LOCAL_VALIDATION_V1_29.0.md`. The v1.30.0 process-lifecycle details are in `docs/RUNTIME_PROCESS_LIFECYCLE_V1_30.0.md`.

---

## v1.29.0 selected native engine components

- Bumped the Android app to `1.29.0-mojo-native-components` / versionCode 31 and aligned the Java bridge, desktop module, native inventory, APK assertions and provenance.
- Adopted only two low-level native modules from the MojoLauncher ecosystem: MojoExec for Android linker/EGL/Vulkan driver helpers, and its Android GLFW fork for the GLFW C API plus Android `ANativeWindow`, input queue, EGL and Vulkan surface code. AXIS did not import the MojoLauncher application, launcher UI, account manager or instance manager.
- Pinned MojoExec to `9ec4b836e93900135bad823eaac16ebc81cf6b98` and Android GLFW to `7a6c6ceb51f20cd0db84dec2914ac1a0237051f6` in CMake and `native-stack/STACK_LOCK.json`.
- Added Java/JNI declaration and callback classes under `git.artdeell.mojoexec` and `git.artdeell.dnbootstrap.glfw`; the declarations match the native method names and Surface/callback descriptors. They are not yet hosted by the child Minecraft JVM.
- Configured the Android CMake build to generate `libmojoexec.so`, `liblinkerhook.so`, `libfopenhook.so` and `libglfw.so`, and added source-revision, APK-entry and ELF dependency checks to GitHub Actions.
- Preserved the existing AXIS launcher UI and screen structure. No Amethyst or FlameLauncher engine/application was imported.
- Updated the feature matrix and audit so source-pinned, source-built, packaged, game-integrated and device-tested remain distinct statuses.
- Verified source structure, Gradle bootstrap checksum metadata, workflow YAML, 35 Python tests, C++ input-router test and the new JNI binding classes in an isolated host `javac` check. The full combined JNI host smoke command was not completed in this workspace.
- Android NDK compilation of the fetched upstream dependencies, APK assembly, hosted GitHub Actions and physical-device Minecraft gameplay were not run.

## v1.29.0 remaining native runtime gates

- The Minecraft JVM is still launched as a separate child process. Its process does not automatically inherit the Android Activity's Java `Surface` or `ANativeWindow`; the newly built GLFW library and Java callback declarations are not yet connected to the actual Minecraft window.
- Version-matched Android/Bionic LWJGL 2 and 3 Java classes and native JNI modules remain incomplete. `libglfw.so` is not the same library as the LWJGL GLFW JNI module.
- MojoExec is a driver/namespace loader helper, not Mesa Gallium Zink and not a Vulkan driver. Mesa Zink Android builds and a compatible device Vulkan driver remain absent.
- VirGL still requires a QEMU guest and virtio-GPU guest/host transport. No such transport is included.
- OpenAL Soft remains distinct from the LWJGL OpenAL Java/JNI module.
- A complete Android/Bionic Mojang native dependency set, Minecraft render-loop FPS/VSync hooks, actual touch dispatch to Minecraft GLFW, and verified multiplayer joins remain incomplete.
- Local validation and unrun steps are listed in `docs/LOCAL_VALIDATION_V1_29.0.md`; the authoritative per-component report is `docs/NATIVE_INTEGRATION_AUDIT_V1_29.0.md`.

---

# Engine implementation status — v1.27.0

## v1.27.0 native-stack preflight and truthful capability gates

- Bumped the Android app to `1.27.0-native-stack-preflight` / versionCode 28 and aligned runtime bridge, desktop module, native inventory, workflow package checks and provenance.
- Audited all native-stack roadmap requirements against the actual source tree. See `docs/NATIVE_INTEGRATION_AUDIT_V1_27.0.md` for the per-component table and concrete missing deliverables.
- Changed capability reporting so MobileGlues and GL4ES are not marked available for Minecraft gameplay until the Minecraft LWJGL/GLFW/Surface/EGL bridge is present. Installed-library detection remains separate from gameplay readiness.
- Kept Zink and VirGL fail-closed. Their current UI/backend choices return explicit unavailable errors rather than storing a renderer as active.
- Changed Minecraft game lifecycle capability to false. Generic child-process control is not an integrated Minecraft window/game lifecycle.
- Changed FPS/VSync/render-scale status to `SAVED_ONLY;MINECRAFT_FRAME_LOOP_AND_FRAMEBUFFER_NOT_CONNECTED`; saving preferences no longer implies that Minecraft consumes them.
- Added a local validation report that separates successful sandbox checks from unrun Android SDK/NDK build, hosted GitHub Actions, relay network integration and device gameplay tests.
- This release does not implement the missing Android LWJGL 2/3 source ports, real GLFW Android `libglfw.so`, Mesa Zink stack, VirGL QEMU/virtio transport, LWJGL OpenAL JNI binding, Mojang Android native replacement set, Minecraft-owned touch window, Minecraft frame-loop controls or end-to-end multiplayer join. Those remain open and are not represented as completed.

## v1.26.0 implemented changes (historical baseline)

- Added `AxisTouchController` and `AxisTouchControlsView`: a virtual WASD joystick, Jump/Attack/Use/Sprint/Sneak/Inventory/Drop/Perspective pads, right-side camera-look drag and independent pointer tracking.
- Added release handling for pointer cancellation, Activity pause, window-focus loss and surface-size changes so virtual keys and mouse buttons are not left held after interruptions.
- Added Java 8 regression coverage for simultaneous movement and attack, press/release pairs, camera deltas, resize cleanup and all configured GLFW key/mouse mappings.
- Included the controller in the runtime bridge JAR, Java 8 compilation, JNI smoke compilation, Actions execution and the APK's bridge-JAR class inventory check.
- Kept the diagnostic/game boundary explicit: `AxisGameSurfaceActivity` hosts the overlay for IPC validation, but the Minecraft-owned upstream GLFW/LWJGL window is not connected by this release.
- Aligned release metadata to `1.26.0-platform-dependency-bundle` / versionCode 27.
- Extended the LWJGL Android bundle schema with optional `platformLibraries`. The importer validates each extra Android/Bionic ARM64 dependency independently, denies Android system-library overrides, checks path/size/SHA-256/ELF, displays the dependency list, and copies it to the child JVM native directory. The packager accepts repeatable `--dependency /path/libname.so` entries.

- Fixed the Actions Java smoke compile list to include the LWJGL OpenAL adapter class before compiling and running its fail-closed test.
- Fixed malformed C++ JSON escaping in `axis_openal_host.cpp`. The host JNI smoke build now compiles that source with test-only OpenAL API stubs and exercises native open/status/close calls; these stubs are not used by the Android NDK build or packaged in the APK.
- Added strict verifier checks for the Vulkan JNI probe, OpenAL adapter, and `axis-desktop` source/test module.
- Added a separate AXIS desktop Java backend module for platform/architecture selection, Mojang desktop native classifier selection, safe archive extraction, and OS-native child process command construction. This is not yet a complete desktop launcher UI or installer.
- Added an Android Vulkan physical-device diagnostic JNI call. Its Zink result is intentionally preliminary and does not assert Mesa Zink integration.
- Aligned app versionCode/versionName, runtime-bridge and desktop module versions, workflow package checks and provenance at `1.26.0-platform-dependency-bundle` / versionCode 27.

- Added `scripts/audit_android_native_stack.py` and CI unit tests. After APK assembly, CI audits every packaged `arm64-v8a` shared object for ELF64/AArch64 identity, Android/Bionic dependency closure, duplicate entries, unsupported ABIs, RPATH/RUNPATH, and GLIBC symbol versions. This validates the contents of the produced package; it does not create missing game-runtime libraries.
- Corrected the MobileGlues child-JVM environment: `LIBGL_GLES` now points to the absolute packaged `libmobileglues.so` path, and `MG_COUNT_LAUNCH=1` plus `MG_DIR_PATH` are passed only for the selected MobileGlues renderer. Stale inherited renderer variables are scrubbed before constructing the child environment.
- CI now checks that `libaxisengine.so` has a real dynamic dependency on `libopenal.so` and exports AXIS's diagnostic OpenAL JNI methods; this still does not create the missing LWJGL OpenAL binding.

- Added upstream GL4ES v1.1.6 Android/GLES2 FetchContent build to the locked CMake toolchain. The `GL` target is packaged as `libng_gl4es.so` and linked as a real native dependency so AGP cannot silently omit it. GL4ES is a legacy OpenGL 2.1/1.5 translation backend; it is not a modern OpenGL 3.2 renderer.
- Added Minecraft-version-to-LWJGL-major selection in the launch specification: 1.12 and earlier map to LWJGL 2; 1.13 and later map to LWJGL 3. Supported snapshot IDs use the 18w43 boundary. The child JVM receives `-Daxis.launch.lwjglMajor` and `-Daxis.launch.gl4esLibrary` properties. This is profile selection, not a substitute for missing Android-patched LWJGL JARs and native modules.
- Expanded the fixed-size AXIS input IPC event contract without changing its struct layout or JNI method signatures. New records cover Unicode character input, cursor-enter, window focus, window size, and touch down/move/up.
- `AxisLwjglEventConsumer` translates the primary touch pointer to GLFW-style cursor and left-button callbacks, while preserving raw pointer callbacks for touch-aware adapters. Window, cursor and Unicode callbacks remain on the single owning render/window thread.
- `AxisGameSurfaceActivity` diagnostic surface captures Android multitouch, physical keyboard and mouse input, and IME virtual-keyboard text; it forwards events into the native AXIS input queue. This screen is still a diagnostic surface, not the Minecraft-owned GLFW window.
- Added C++ and Java regression coverage for touch release, codepoint validation, cursor-enter, focus, resize and primary-pointer mouse translation.
- Versioned the app to `1.26.0-platform-dependency-bundle` / versionCode 27 and the Java 8 bridge to 1.26.0. Updated CI APK package checks and SHA-256 provenance to include `libng_gl4es.so`.
- Existing asset element IDs and `data-action` names are still checked against the v1.16.0 UI contract. Tested JNI signatures are preserved.

## v1.26.0 CI bootstrap hardening

- Unix and Windows Gradle bootstraps now download to unique staging directories, verify the official distribution SHA-256, validate the expected Gradle executable, and promote the extracted distribution only after those checks pass.
- Added `scripts/verify_gradle_bootstrap.py` and regression tests to ensure `gradlew`, `gradlew.bat`, `gradle-wrapper.properties`, the AGP compatibility floor and GitHub Actions JDK version remain aligned.
- The source-level and offline native/Java checks pass in the preparation workspace. A hosted Android APK build and physical-device Minecraft test still require their respective environments and evidence.
- Native renderer, Mojang-native and actual Minecraft GLFW touch requirements are detailed in `docs/NATIVE_STACK_INTEGRATION_ROADMAP.md`.

## Retained AXIS runtime and multiplayer paths

- Android launcher, instance management, runtime selection/import and Mojang metadata handling.
- Bionic child JVM process host via `/system/bin/linker64`, process stop/exit reporting, and bounded process log collection.
- Microsoft session refresh source and encrypted local guest-profile storage. Guest mode is not official Minecraft authentication.
- Modern Quick Play and legacy server/port launch arguments for LAN/online invite endpoints.
- AXIS EGL diagnostic host and renderer plugin ABI.
- OpenAL Soft Android build definition and diagnostic audio host; a reflective LWJGL adapter source and fail-closed test now exist, but the matching Android-patched LWJGL OpenAL JAR/native binding remains missing.
- LAN UDP discovery, WSS rendezvous/relay and guest TCP loopback forwarding.

## Still required before claiming Minecraft gameplay

### LWJGL and GLFW

- Version-matched LWJGL 2 Java/native Android/Bionic artifacts for legacy Minecraft and LWJGL 3 Java/native artifacts for 1.13+.
- A production upstream-compatible GLFW Android `libglfw.so` which exports exactly the ABI expected by the selected LWJGL build, owns the Android `Surface`/EGL window lifecycle, resolves GL functions and calls the AXIS event bridge from the game render thread.
- Real device proof that Minecraft's legacy `Display` or modern GLFW initialization reaches a rendered world.

### Renderer

- GL4ES v1.1.6 is now configured as an Android/GLES2 build dependency for legacy OpenGL 2.1/1.5 compatibility. This does not provide OpenGL 3.2 support for modern Minecraft and has not yet been built by Android NDK CI or consumed by LWJGL in a game session.
- MobileGlues is now pinned to upstream commit `18b34b07966bf25d62135549f5fd272ad21b8680` and added to the Android CMake source build. AXIS passes MobileGlues selection into the child JVM environment when `libmobileglues.so` is present and the device reports GLES 3.0+. This is a renderer-library integration, not proof that the Minecraft LWJGL/GLFW window consumes it.
- Zink/Vulkan is still not built or packaged: it needs Mesa Gallium/Zink, a compatible Android Vulkan driver, and Zink feature validation. VirGL is still not built or packaged: it is a virtual GPU renderer and needs a QEMU/virtio guest-host transport that AXIS does not currently run.
- Renderer selection now gates MobileGlues/GL4ES/Zink/VirGL/ANGLE on the actual packaged libraries and device API. MobileGlues/GL4ES environment variables are forwarded to the child JVM, but a real LWJGL/GLFW native backend must still consume the symbols and share the correct EGL surface/context.

### OpenAL and Mojang natives

- OpenAL Soft `libopenal.so` has a pinned Android source-build definition and is expected to be packaged by CI. The version-matched LWJGL OpenAL Java classes/native JNI implementation are still missing, so Minecraft sound creation, buffer upload, source playback and shutdown are not connected.
- Desktop Mojang native archives cannot execute on Android/Bionic simply by renaming their classifier. Each required library needs a genuine Android/Bionic build or supported compatibility implementation, with matching JNI exports, dependency graph, ELF ABI, license and checksum.

### Input, pacing and resolution

- AXIS internal IPC carries touch, key, mouse, text, focus, cursor and window-size events, and its Java bridge dispatches them on a single owner thread. It is not connected to the upstream GLFW native callback ABI because the matching Android-patched LWJGL/GLFW ABI is not present.
- The `AxisGameSurfaceActivity` touch/IME bridge is currently a diagnostic input source; the Minecraft process does not own that surface, so real in-game touch/camera/buttons remain unconnected.
- FPS pacing, VSync and render-scale preferences exist in AXIS. The actual Minecraft frame loop and framebuffer must consume these values before they can improve gameplay FPS or resolution.

### Multiplayer

- Invite transports and launch-argument handoff are implemented. Actual Minecraft join is still unverified until the game runtime, renderer, authentication and native networking work together on a phone. Online relay must be deployed separately.

## Release verification gates

- Android NDK compilation of both OpenAL Soft and GL4ES, APK native packaging and the hosted GitHub Actions job must pass.
- The physical Android ARM64 device test must install the APK, boot a selected Minecraft version into a world, verify movement/camera/IME/mouse and sound, measure FPS/thermal behavior, and join both LAN and deployed online servers.
- Do not mark any feature `teruji di CI` from sandbox-only testing or `teruji di perangkat` from desktop tests.

## Status vocabulary

- `terimplementasi`: source code or a reproducible build definition exists.
- `teruji di CI`: the relevant hosted GitHub Actions job completed successfully.
- `teruji di perangkat`: tested on an actual Android arm64 device.

## v1.26.0 Android native bundle manager

- Added `AndroidLwjglNativeBundleManager` and the `axis-lwjgl-android.json` manifest contract for Android/Bionic ARM64 LWJGL native libraries. Bundle selection now requires an exact LWJGL version match parsed from Mojang's `org.lwjgl:*` library coordinates, plus ABI, ELF type, module roles, size, and SHA-256 checks.
- Import validation rejects archive traversal, duplicate ZIP paths, oversized archives, malformed manifest data, incomplete LWJGL module roles, duplicate `.so` basenames, non-ELF files, non-ELF64/non-little-endian binaries, non-AArch64 objects, non-`ET_DYN` objects, file-size mismatches and SHA-256 mismatches.
- The manager assembles a private child-JVM native directory containing AXIS APK libraries and the imported LWJGL bundle. `AxisBackend` passes that exact path through the launch spec, Java `java.library.path`, native `LD_LIBRARY_PATH`, and AXIS native engine environment. Conflicting filenames with different hashes are rejected.
- The Java Core page now has an Android LWJGL bundle import flow. The bundle packaging script and regression tests are included in GitHub Actions. Workflow runs on `push`, `pull_request` and manual dispatch.
- This adds a real bundle installation path; it does not include the LWJGL Android binaries themselves. The build tool packages only already-built native outputs. ELF and checksum validation do not prove JNI exports, runtime `dlopen`, window ownership, EGL interoperability, or Minecraft gameplay.
- Zink remains dependent on a real Mesa Gallium/Zink Android build and a compatible Vulkan implementation. VirGL remains dependent on QEMU guest/host virtio-GPU transport; it is not enabled as a local phone renderer.
- Version aligned to `1.26.0-platform-dependency-bundle` / versionCode 27.

## v1.33.0 CI repair and automatic FPS profile

- Fixed Android LWJGL 3.3.3 validation to require only the JNI modules emitted by the pinned Android fork (`liblwjgl.so` and `liblwjgl_opengl.so`). OpenAL Soft is packaged separately by APK CMake as `libopenal.so`, and GLFW Android is a platform library rather than a required LWJGL JNI module. The Android `libglfw.so` is separately built by app CMake, but the replacement `org.lwjgl.glfw` Java/JNI compatibility layer and real Minecraft window initialization remain unverified. The CI filename-check fix alone does not make Minecraft playable.
- Added a per-instance `Automatic FPS & stutter optimization` toggle in Instance Manager. The default is enabled for new instances.
- Before launching Minecraft, AXIS selects Low, Balanced, High or Thermal Safe using total RAM, CPU core count, Android thermal status and display refresh rate, then applies conservative `options.txt` values for FPS cap, render distance, simulation distance, graphics, particles, entity distance, mipmaps, biome blend, VSync, ambient occlusion and entity shadows.
- Profile restoration is key-scoped: AXIS restores only keys it manages and preserves other Minecraft options edited during gameplay. Legacy v1.32 whole-file backups are migrated without replacing unrelated current settings.
- Added automated profile selection tests and CI checks for the GLFW module rule and adaptive-FPS toggle wiring.
- The optimization is a pre-launch Minecraft settings profile. It is not a live FPS controller or a guarantee that stutter will disappear; actual results depend on the device, Minecraft version, renderer, mods and thermal conditions.
- Release metadata is `1.33.0-android-game-engine-fps` / versionCode 35. Android NDK/Gradle hosted build and real-device Minecraft gameplay remain external verification gates.

## v1.32.0 embedded Android game engine integration

- Added a dedicated `AxisGameSurfaceActivity` Android process (`:axis_game`) which owns the game `SurfaceView`, obtains and tracks `ANativeWindow`, hosts the embedded JLI VM, and sends touch, key, mouse, scroll and text input to the pinned Android GLFW adapter in the same process.
- Added `AxisEmbeddedGameHost` session request/status files with canonical-path checks, strict request-size and argument limits, atomic writes, startup/exit monitoring and explicit failure reporting.
- Added `JLI_Launch` loading from the Android Java runtime `libjli.so`, with `libjvm.so` preloaded, fixed environment variables, renderer selection, OpenAL Soft OpenSL configuration, log redirection and single-VM-per-process enforcement. The former separate `linker64` JVM launch path is no longer used for this game-launch flow.
- Added pinned MojoExec and Android GLFW CMake source integrations. The Android Activity passes its actual `Surface` to the GLFW adapter; `AxisNativeEngine` separately retains an `ANativeWindow` reference for lifecycle/size validation.
- Added an immutable-source CI cross-build recipe for Android/Bionic LWJGL 3.3.3 ARM64 modules (`core`, `glfw`, `opengl`, `openal` and supported extras), per-file SHA-256 packaging, APK asset embedding, exact Mojang LWJGL-version matching and verified auto-import.
- The build also carries MobileGlues/GL4ES selection, OpenAL Soft `libopenal.so`, OpenSL environment setup and direct GLFW touch/keyboard/mouse event forwarding.
- Release metadata is `1.32.0-android-game-engine` / versionCode 34.
- Offline validation results are recorded in `docs/LOCAL_VALIDATION_V1_32.0.md`. Android NDK build, hosted APK build and physical-device Minecraft gameplay remain unverified and must not be represented as complete.

## v1.34.0 OpenAL packaging correction and Skin Studio

- Corrected the pinned LWJGL Android/Bionic contract: the Ant build emits `liblwjgl.so` and `liblwjgl_opengl.so`; OpenAL Soft is a separate APK CMake target named `libopenal.so`, not an LWJGL module. The bundle must not require `liblwjgl_openal.so`.
- Updated the build script, packager, manifest importer, exact-version runtime selection, reflective adapter, CI bundle assertions and validation tests to use the real library roles.
- Skin Studio now normalizes imported local PNG textures and previews the Minecraft head, torso, arms and legs with UV texture regions. Classic/Slim arm models and rotation controls are available. Legacy 64×32 skins duplicate their right-limb UV regions into the modern left-limb slots for a complete preview.
- Host-side source checks are not a substitute for the GitHub Android NDK/APK build or on-device Minecraft audio/window/render testing.

## v1.35.1 source-format CI regression fix

- GitHub Actions checks out the pinned upstream LWJGL repository under `third_party/lwjgl3-android` before running source formatting validation.
- The AXIS formatter now excludes `third_party/` and `vendor/` dependency trees, so upstream files are not treated as first-party formatting violations and are never rewritten by `--fix`.
- Added `tests/test_clean_format.py` to prove upstream dependency trees are excluded while AXIS-owned source files remain checked. The new test is included in the CI unittest and Python compilation commands.
- Source-level checks can verify this exclusion, but a green hosted GitHub Actions run and successful APK build still require a new push and CI execution.

## v1.36.0 renderer bridge readiness audit

- Aligned release metadata to `1.36.0-renderer-bridge-audit` / versionCode `39` across the Android app, runtime bridge, desktop module, native stack lock, GitHub Actions packaging and diagnostics.
- Corrected capability telemetry so Android `libglfw.so`/AXIS surface adapter is not reported as Minecraft's `org.lwjgl.glfw` Java/JNI backend. `minecraftRendererGameBridgeReady` and `minecraftGlfwWindowTouchIntegrated` remain fail-closed.
- Updated the Renderer UI to distinguish a present native library (`LIBRARY ONLY`) from a working Minecraft renderer bridge (`GAME READY`).
- Added regression tests and a source verifier assertion for this distinction.
- This release does not complete the missing LWJGL GLFW Java/JNI compatibility layer or connect a Minecraft world render loop to the EGL renderer. Android SDK/NDK build, hosted CI and physical-device gameplay remain unverified.

# Engine implementation status — v1.38.0

## v1.38.0 LWJGL native bundle correction

- Pinned AngelAuraMC/Amethyst-Android at exact commit `7eea3d49dd1e1e0ac577e5606ab5d95f2e3f42fc` (upstream GNU LGPL v3) and added a CI-only source checkout.
- GitHub Actions builds `:jre_lwjgl3glfw:build`, `:app_pojavlauncher:externalNativeBuildDebug`, and `:app_pojavlauncher:mergeDebugNativeLibs`, then packages only the LWJGL 3.3.3 GLFW compatibility JAR and required ARM64 PojavExec helper libraries into AXIS inputs. The launcher app/activities/account/instance UI are not imported.
- Added SHA-256/size/class/ELF verification for the generated JAR/native bridge manifest and an LGPL notice asset.
- `AxisBackend` installs the version-matched stub, validates native bridge files, merges APK and LWJGL native libraries into the child-JVM path, and passes the stub JAR into the Minecraft classpath.
- `AxisGameSurfaceActivity` loads the Android-side callback bridge, attaches its `Surface` through `JREUtils.setupBridgeWindow`, forwards AXIS controls through `CallbackBridge`, and starts the embedded JLI VM in the Surface-owning process.
- Version metadata is aligned to `1.38.0-native-bundle-fix` / versionCode `41`.
- LWJGL 3.3.3 Android/Bionic launch args select `-Dorg.lwjgl.system.allocator=system`; `jemalloc` is not a native bundle role for this build, while other metadata-required JNI modules remain mandatory.
- Bundle readiness and launch preflight now share the same module-role filter. The embedded APK bundle is compared against the complete required role set so a partial imported bundle cannot suppress fallback import.
- GitHub Actions verifies the final APK itself contains the bundle and rechecks its manifest, version, ELF64/AArch64 files, sizes and SHA-256 values. This validates package contents only; Android `dlopen` and gameplay are still unverified.
- Local tests verify source wiring and packaging behavior using synthetic test fixtures only. The Android upstream build outputs are generated in GitHub Actions, not included as placeholders in the source ZIP. A successful APK build plus a real device test entering a Minecraft world, rendering frames, playing audio and accepting touch/keyboard input remain required before gameplay can be called proven.

## v1.40.0 Pojav/Amethyst engine-only Surface host

AXIS now centralizes its Android native-window/GLFW bridge lifecycle in `AxisPojavEngineHost`, adapted from the engine-side lifecycle of Pojav/Amethyst `MinecraftGLSurface`. It owns Surface retention, linker namespace setup order, JNI bridge binding, initial/updated window size, Surface recreation/rebind, and bounded teardown. AXIS launcher UI and in-game touch overlay remain AXIS-owned. This is not a transplant of all `Tools.launchMinecraft()` or the entire Pojav launcher runtime graph. Android EGL/GLFW context creation and actual Minecraft world rendering remain unverified.
