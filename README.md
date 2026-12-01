# IMZYY AXIS LAUNCHER LITE — v1.36.4 Native Render + LWJGL Window Bridge

AXIS remains the launcher, application shell, UI, instance manager, Java runtime coordinator, file manager, mod/version manager and control surface. This release does **not** copy or replace AXIS with another launcher. It selectively uses the Android-native GLFW/EGL bridge and ARM64 renderer libraries as backend components only.

## v1.36.4 changes

- Stabilize runtime bridge JAR staging with a built-in Gradle `Sync` task and explicit asset-merge dependencies; remove custom task/Variant API wiring.
- Split the Android Gradle build into named stages and upload a separate log for each stage, with first-failure markers to make the real cause visible.

- Fix the pinned LWJGL Android/Bionic build step: locate the `libffi.a` archive produced by libtool under the build tree instead of assuming a target-triplet `.libs` path that the in-tree configure command does not create.
- Extend the build regression test to execute the corrected archive lookup against a fixture with the actual `.libs/libffi.a` layout.

- The Android game Surface host now provisions its APK-native dependencies and the CI-generated Android/Bionic LWJGL 3.3.3 bundle as soon as the launcher backend starts. The Java & Files page refreshes after the asynchronous import so the bundled archive is not hidden until the first Minecraft launch. Launch also blocks on the same built-in provisioning step, so it cannot ask the user to import the bundled 3.3.3 archive manually.
- The pinned Amethyst Android source is used only for the Android GLFW/EGL native bridge (`libpojavexec.so`) and version-matched LWJGL GLFW/OpenGL bridge JARs exposing `org.lwjgl.glfw` and `org.lwjgl.opengl`. AXIS keeps its own navigation, layout, controls, instance handling and launcher functions.
- The native render path remains AXIS-owned at the host layer and can select the packaged MobileGlues (GLES 3) or GL4ES (GLES 2) library through the Android game-process environment. Renderer availability now means that the device capability, library and host bridge are present; it does not mean a Minecraft world has been rendered successfully.
- The Android LWJGL bundle importer continues to verify Android/Bionic platform, ARM64 ELF headers, module roles, per-file size and SHA-256 before installation. Desktop Mojang natives are never treated as Android libraries.
- Application, runtime bridge, desktop module, native-stack inventory, CI artifact names and APK provenance are synchronized at versionCode 44 / `1.36.4-gradle-asset-staging-fix`.

## JVM launch fix

- The Java Core **Test JVM** action now runs in its own Android process (`:axis_jvm_probe`) and uses the same embedded launch boundary as Minecraft: `dlopen(libjvm.so)`, `dlopen(libjli.so)`, `dlsym(JLI_Launch)`, then `JLI_Launch("-version")`.
- AXIS no longer tries to execute the JRE's `bin/java` through `/system/bin/linker64`. The ELF header and Bionic interpreter are still checked during import, but app-private executable-bit support is not required for the embedded JLI path.
- GitHub Actions now includes a host JNI smoke with fake test-only `libjvm.so`, `libjli.so` and a dependent runtime module. The fake JLI refuses to run unless AXIS preloads that module first. This validates loader/JLI call plumbing only; it is not a replacement for a real Android/Bionic JRE test or a Minecraft world-render test.

## Runtime package boundaries

- The CI workflow cross-builds the Android/Bionic ARM64 LWJGL 3.3.3 bundle from the pinned Amethyst fork, pins Shaderc 0.0.2 by SHA-256, requires the real `core`/`opengl` modules and FreeType/Shaderc platform libraries, and places it at `app/src/main/assets/runtime/axis-lwjgl-android-3.3.3-arm64.zip` before the APK is assembled. Gradle fails the APK build if the bundle or its manifest is missing, and a post-build APK verifier opens the finished APK, checks that the asset is present, then validates every bundled ARM64 ELF file, size and SHA-256. The asset is included in APK provenance. The source ZIP does not contain locally fabricated `.so` binaries; GitHub Actions generates and audits them from pinned sources.
- The bundled native LWJGL 3.3.3 package is version-specific. LWJGL 3.4.1 bridge Java classes are present for metadata compatibility, but this workflow does not pretend that the 3.3.3 native bundle supports 3.4.1. A Minecraft version requiring a different LWJGL native version needs an exact Android/Bionic ARM64 bundle imported separately.
- Java 21 Android ARM64 JRE is a separate runtime package. It is downloaded or imported by the user and is **not** the same thing as the LWJGL native bundle. Android ART cannot replace the Minecraft JRE.
- The game-window Surface bridge, renderer environment and input callbacks are wired in source, but full Minecraft JVM initialization, EGL context creation, OpenAL playback, input delivery and world rendering still require device-side testing. `minecraftReady`, `minecraftGameBridgeReady` and device verification flags remain false until those tests pass.

## Validation

Run `bash scripts/verify_source_checksums.sh`, `python3 -m unittest discover -s tests -p 'test_*.py' -v`, `python3 scripts/clean_format.py --check`, `python3 scripts/verify_workflow_yaml.py .github/workflows/android.yml`, `python3 scripts/verify_release_metadata.py`, `python3 scripts/verify_gradle_bootstrap.py`, `python3 scripts/verify_project.py`, and `python3 scripts/verify_engine_components.py`.

GitHub Actions performs the pinned Android SDK/NDK builds, native ELF/dependency audits, checks that the LWJGL asset is physically embedded in the APK, validates its manifest and all per-library SHA-256 values, and only then uploads the artifact. Minecraft gameplay remains unverified end-to-end until a green hosted workflow and a successful real-device world render are demonstrated.
