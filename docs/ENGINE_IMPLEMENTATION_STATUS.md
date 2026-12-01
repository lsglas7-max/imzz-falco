# Engine implementation status — v1.32.0 (historical v1.31.0 notes retained)

## v1.35.2 native engine provisioning ("libaxisengine.so tidak ditemukan di folder nativeLibraryDir aplikasi")

- Device report: after the runtime id fix, **Test JVM** reached the native pre-flight and failed because `libaxisengine.so` was not a file inside `ApplicationInfo.nativeLibraryDir`, although the CI-built APK does contain `lib/arm64-v8a/libaxisengine.so`.
- Root cause: the shipped v1.35.2 build did not set legacy native-library packaging. With AGP's default for minSdk 26 (`extractNativeLibs=false`) the `.so` files stay inside the APK, `nativeLibraryDir` is empty, and `System.loadLibrary` still works from the APK while every file-based pre-flight check fails. `app/build.gradle` now sets `packaging.jniLibs.useLegacyPackaging = true` so Android unpacks the libraries at install time.
- Defence in depth: some installers/ROMs, and updates over an older APK, can still leave that folder empty. New `AxisNativeLibraries.directory(Context)` returns `nativeLibraryDir` untouched when it already holds `libaxisengine.so`; otherwise it copies every `lib/arm64-v8a/lib*.so` from the installed base/split APKs into `files/axis-native/<apk size-mtime>/` once (atomic staging + rename, size caps, strict file-name filter, stale builds removed) and returns that folder. `AxisBackend` uses it for `hasNativeLibrary`, Test JVM and the launch pre-flight, and warms it in the background when the backend starts. The linker64 child process, LWJGL native directory merge and every file-based check therefore no longer depend on how the device unpacked the APK.
- Not changed: native build, pinned stack, renderer selection, UI.
- Instance backup/clone/restore code now ignores the `.minecraft/<folder>` symlinks (the real instance folder is archived once) and `deleteRecursively` removes a symlink itself instead of walking into its target, so backups do not duplicate mods/saves and a restore can never delete through a link.
- Regression test: `tests/test_runtime_bootstrap.py::test_native_engine_is_provisioned_when_native_library_dir_is_empty`; the helper was also exercised on the JVM with a fake APK (official dir complete, empty, APK update, split APK, traversal entries).

## v1.35.2 mod and resource pack import hardening

- Importing the same mod JAR twice (or a second version of a mod, or Fabric API pulled in by two mods) created `name-2.jar` next to the original. Fabric Loader refuses to start with two JARs of one mod id ("duplicate mod"). `InstanceAssetManager.importModPackage` now skips a JAR whose SHA-1 matches an existing JAR or whose Fabric mod id is already installed (also inside one ZIP) and says so in the import message, the same rule the Modrinth installer already used.
- Fabric has no Mods screen of its own. Besides the automatic Mod Menu install after an install/import, `AxisBackend.ensureModMenuBeforeLaunch` now retries right before a launch when a Fabric instance has mods but no Mod Menu (for example the earlier attempt happened offline). It rechecks at most every six hours, never fails or blocks the launch, and Forge/NeoForge keep their own Mods screen.
- Importing mods into a Vanilla instance now tells the user that Vanilla does not load mods.
- Verified on the JVM against the real `InstanceAssetManager`: duplicate/identical imports, ZIP bundles, invalid JAR rejection, resource pack at ZIP root, resource pack inside a wrapper folder (repacked so `pack.mcmeta` is at the root), unique file names, broken `pack.mcmeta`, data pack rejection, shader pack routing, and no staging leftovers. Resource packs appear under Options > Resource Packs through the existing `.minecraft/resourcepacks -> ../resourcepacks` link; `options.txt` is not modified.
- Not claimed: in-game rendering of the Mods and Resource Packs screens still requires a real on-device Minecraft run.

## v1.35.2 runtime id validator fix ("ID runtime tidak valid")

- Device report: pressing **Test JVM** on an installed `Java 21.0.1` runtime showed the toast `ID runtime tidak valid.`
- Cause: the installer names runtime folders `arm64-<javaVersion>-<8 hex>` (for example `arm64-21.0.1-1a2b3c4d`), but `testRuntimeHost` and `runMinecraftLaunch` validated that id with `isSafeId`, an instance-id check (`[A-Za-z0-9_-]{6,40}`) that rejects the dots of the Java version. Test JVM and Launch were therefore both blocked for every runtime whose version contains a dot.
- Change: added `AxisBackend.isSafeRuntimeId` (`[A-Za-z0-9][A-Za-z0-9._-]{5,95}`, no `..`, no leading dot, no separators) for runtime ids only. Instance, server and other ids keep the strict `isSafeId`. Both runtime call sites still verify that the canonical runtime folder is a direct child of the AXIS runtimes directory. `RuntimeArchiveManager` now collapses `..` and caps the version part of newly generated ids at 40 characters so a generated id can never fall outside the validator. Runtimes that are already installed keep working without re-import.
- Regression test: `tests/test_runtime_bootstrap.py::test_runtime_folder_ids_are_accepted_by_runtime_id_validator`.
- Not changed: UI, menus, features, design, renderer/LWJGL/GLFW selection and the pinned native stack.
- Not claimed: this removes the id rejection only. Whether `java -version` then passes through `linker64` and whether Minecraft reaches a rendered world still requires an on-device run.

## v1.35.2 launch gate aligned with the real execution path

- Device report: `Launch Minecraft gagal: Runtime Android/Bionic Java 21 belum lulus Test JVM pada perangkat` even with an imported, structurally valid Java 21 runtime.
- Cause: `Test JVM` runs `java -version` as a child process through `/system/bin/linker64` and is the only thing that sets `executionVerified`, but the game itself is started through the embedded JLI host in `AxisGameSurfaceActivity`. A different execution path was gating Launch.
- Change: `runMinecraftLaunch` still prefers a runtime that passed Test JVM, and now also accepts a runtime that passed the Android/Bionic ELF + `JLI_Launch` export validation. The real JVM result is reported by the embedded host status (`awaitStage`) instead of being blocked up front. Test JVM stays available as a diagnostic.
- Not changed: UI, menus, features, design, renderer/LWJGL selection, and the built-in LWJGL 3.3.3 Android bundle auto-install.
- Not claimed: this does not prove Minecraft reaches gameplay on a device; that still requires an on-device run.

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

- Added upstream GL4ES v1.1.6 Android/GLES2 FetchContent build to the locked CMake toolchain. The `GL` target is packaged as `libGL.so` and linked as a real native dependency so AGP cannot silently omit it. GL4ES is a legacy OpenGL 2.1/1.5 translation backend; it is not a modern OpenGL 3.2 renderer.
- Added Minecraft-version-to-LWJGL-major selection in the launch specification: 1.12 and earlier map to LWJGL 2; 1.13 and later map to LWJGL 3. Supported snapshot IDs use the 18w43 boundary. The child JVM receives `-Daxis.launch.lwjglMajor` and `-Daxis.launch.gl4esLibrary` properties. This is profile selection, not a substitute for missing Android-patched LWJGL JARs and native modules.
- Expanded the fixed-size AXIS input IPC event contract without changing its struct layout or JNI method signatures. New records cover Unicode character input, cursor-enter, window focus, window size, and touch down/move/up.
- `AxisLwjglEventConsumer` translates the primary touch pointer to GLFW-style cursor and left-button callbacks, while preserving raw pointer callbacks for touch-aware adapters. Window, cursor and Unicode callbacks remain on the single owning render/window thread.
- `AxisGameSurfaceActivity` diagnostic surface captures Android multitouch, physical keyboard and mouse input, and IME virtual-keyboard text; it forwards events into the native AXIS input queue. This screen is still a diagnostic surface, not the Minecraft-owned GLFW window.
- Added C++ and Java regression coverage for touch release, codepoint validation, cursor-enter, focus, resize and primary-pointer mouse translation.
- Versioned the app to `1.26.0-platform-dependency-bundle` / versionCode 27 and the Java 8 bridge to 1.26.0. Updated CI APK package checks and SHA-256 provenance to include `libGL.so`.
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

## v1.35.2 AXIS release/build hardening

- Kept AXIS as the sole launcher UI and application engine; no Zalith, Pojav, Amethyst or other launcher UI/account/instance system is imported.
- Synchronized versionCode 39 / `1.35.2-axis-stability-hardening` across Android app, runtime bridge, desktop module, native stack lock, GitHub Actions labels and APK provenance.
- Added a release metadata verifier and regression tests so stale artifact names or mismatched module versions stop CI before APK assembly.
- Clarified the dashboard state without removing or rearranging AXIS UI: the AXIS Android runtime host exists, while the Minecraft LWJGL window bridge remains unverified.
- Added a source-level renderer audit. Existing MobileGlues, GL4ES, GLFW, MojoExec and LWJGL source pins remain unchanged; no new external renderer has been falsely declared integrated.
- Validation is limited to the local source/Python/Java/C++ checks recorded in `docs/LOCAL_VALIDATION_V1_35.2.md`. Android APK assembly still requires the hosted Android SDK/NDK workflow, and Minecraft world rendering/audio/input must be tested on an ARM64 Android device.

---

## v1.35.1 source-format CI regression fix

- GitHub Actions checks out the pinned upstream LWJGL repository under `third_party/lwjgl3-android` before running source formatting validation.
- The AXIS formatter now excludes `third_party/` and `vendor/` dependency trees, so upstream files are not treated as first-party formatting violations and are never rewritten by `--fix`.
- Added `tests/test_clean_format.py` to prove upstream dependency trees are excluded while AXIS-owned source files remain checked. The new test is included in the CI unittest and Python compilation commands.
- Source-level checks can verify this exclusion, but a green hosted GitHub Actions run and successful APK build still require a new push and CI execution.
