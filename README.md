# IMZYY AXIS LAUNCHER LITE — v1.35.2 AXIS Stability Hardening + GLFW JNI ABI Fix

AXIS remains the launcher, application shell, UI, instance manager, runtime coordinator, file manager, mod/version manager and control surface. This release does not replace AXIS with another launcher.

## v1.35.2 source corrections

- Fixed `ID runtime tidak valid.` on **Test JVM** and **Launch**: runtime folder ids such as `arm64-21.0.1-1a2b3c4d` contain the Java version's dots, which the instance-id validator rejected. Runtime ids now use their own validator (`isSafeRuntimeId`); already-installed runtimes keep working. See `docs/ENGINE_IMPLEMENTATION_STATUS.md`.

- Corrected `JREUtils.setupBridgeWindow` to the exact Amethyst JNI descriptor `(Ljava/lang/Object;)V`; using Android `Surface` as the Java parameter changes the descriptor and can break native method lookup for `org.lwjgl.glfw`.
- Added SHA-256 verification for every imported Amethyst native bridge dependency before staging the game bridge.
- Corrected the bridge contract verifier so it checks the actual LWJGL artifact selector and actual JAR entry path format.
- Added regression coverage for the `Object` JNI signature to prevent reintroducing the ABI mismatch.

## JVM permission-denied correction

- Changed **Test JVM** to run `libjli.so` and `libjvm.so` through AXIS embedded JLI in its own Android process (`:axis_jvm_probe`), using the same execution path as Minecraft launch. It no longer tries to execute `files/axis/.../bin/java` directly, avoiding the app-private executable-permission failure shown in the Java Core screen.
- Kept the runtime validation for ARM64/Bionic ELF, Java version, `JNI_CreateJavaVM`, and `JLI_Launch`. The `bin/java` file must be present/readable for runtime validation, but it no longer needs an executable bit for the embedded JLI flow.
- Kept the Axis UI, menus, renderer choices, and existing launcher features unchanged. The change only adjusts JVM probing and runtime validation.

## v1.35.2 changes

- Bumped the application to versionCode 39 and synchronized Android, runtime bridge, desktop module, native stack lock, GitHub Actions artifact names and APK provenance metadata.
- Added a strict release-metadata verifier so CI rejects mismatched version names, version codes, module JAR names and artifact labels before building the APK.
- Added unit tests for the release metadata contract and wired them into the existing Python CI suite.
- Updated the dashboard version label and clarified the runtime status: the AXIS Android runtime host is available, but the Minecraft LWJGL window bridge is not yet device-verified. The UI layout and existing launcher features are retained.
- Added a source-grounded native-renderer audit and a local-validation report to this archive.
- Updated the Termux instructions for this JVM fix, including ZIP/source-checksum verification, offline checks, the `ISI_TOKEN` push template and GitHub Actions handoff.

## Existing AXIS features retained

- Minecraft versions, instances, game assets and library installation.
- Java runtime import/download and Android/Bionic runtime validation.
- Embedded JLI host and foreground process lifecycle handling.
- Android Surface, touch controls, keyboard and mouse input routing.
- MobileGlues and GL4ES native source-build paths.
- OpenAL Soft source-build path and LWJGL audio adapter source.
- Mod/shader workflows, Skin Studio, World Atlas, instance backup and multiplayer invite handoff.

## Important runtime status

This is a **source/build-hardening update**, not a claim that Minecraft gameplay is already stable. The source contains a pinned Amethyst import/build pipeline and an AXIS-owned Android callback host. The bridge JNI window parameter ABI has been corrected and imported native dependencies are hash-checked, but the generated upstream JAR/native bundle and the complete Java-to-EGL-to-Minecraft flow are not built or device-verified in this environment; the end-to-end game window is not proven end-to-end. MobileGlues/GL4ES are renderer libraries; packaging them does not prove Minecraft has created the correct EGL context or rendered a world. LWJGL 2 coverage, the full Mojang Android/Bionic native dependency set, in-game audio/input, multiplayer join, and sustained device testing remain gates.

The Play flow must continue to report precise errors rather than treating a successful Gradle build, native library package, or JLI process start as proof of a playable Minecraft world. See `docs/GLFW_JNI_ABI_CORRECTION_V1_35.2.md`, `docs/NATIVE_RENDERER_BLOCKER_AUDIT_V1_35.2.md` and `docs/FEATURE_MATRIX.md`.

## Validation

Run `bash scripts/verify_source_checksums.sh`, `python3 -m unittest discover -s tests -p 'test_*.py' -v`, `python3 scripts/clean_format.py --check`, `python3 scripts/verify_workflow_yaml.py .github/workflows/android.yml`, `python3 scripts/verify_release_metadata.py`, `python3 scripts/verify_gradle_bootstrap.py`, `python3 scripts/verify_project.py`, and `python3 scripts/verify_engine_components.py`. GitHub Actions then performs the pinned Android SDK/NDK build, native ELF dependency audit, APK checks and artifact upload.

A green hosted workflow and successful real-device Minecraft world render are not asserted by this source ZIP.
