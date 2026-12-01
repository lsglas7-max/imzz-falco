# AXIS v1.39.0 source validation

Release: `1.39.0-game-native-integration` / Android `versionCode 42`.

## Native game path audited

`AxisGameSurfaceActivity` owns the Android Surface and performs the launch sequence: verify merged native files; initialize `JREUtils` (which loads `libexithook.so` before PojavExec/GLFW); update Android Bionic linker namespace paths through `JREUtils.setLdLibraryPath`; bind the current Surface using `JREUtils.setupBridgeWindow`; attach game input; then call the native embedded-JLI launcher with the Android `Application` object.

The native JLI launcher creates a process-lifetime global reference to that Application, obtains the ART `JavaVM*`, and exports the exact pointer handles through `DALVIK_APPLICATION` and `DALVIK_JAVAVM`. It configures the selected renderer, loads the renderer with global symbol visibility, then starts the embedded OpenJDK JLI VM. `AxisGameBootstrap` validates the ARM64 native library set, LWJGL core/OpenGL, OpenAL Soft, selected MobileGlues/GL4ES renderer, Amethyst GLFW bridge classes, ART handles and Minecraft `main(String[])` before writing the `running` stage.

Renderer setup follows the upstream Amethyst contract: MobileGlues uses `opengles_mobileglues`, GLES 3 and `POJAVEXEC_EGL=libmobileglues.so`; GL4ES uses `opengles2`, GLES 2 and `libng_gl4es.so`, without falsely configuring GL4ES as EGL.

## Local checks passed

- `scripts/verify_amethyst_backend.py --source-only`
- `scripts/verify_project.py` (release `1.39.0-game-native-integration`, versionCode `42`)
- `scripts/verify_engine_components.py`
- `scripts/verify_gradle_bootstrap.py`
- `scripts/verify_workflow_yaml.py .github/workflows/android.yml`
- GitHub Actions retries the pinned LWJGL/Ant build, the Amethyst Gradle build and the final AXIS Gradle build only for recognized transient repository/network errors; apt has bounded network retries too. Deterministic source/compiler failures still stop immediately. Build and retry-attempt logs are uploaded for diagnosis.
- `scripts/clean_format.py --check`
- 75 Python unit tests across native packager/integration, native stack claims, child process lifecycle, formatting, SDK/Gradle bootstraps, Android ELF audit, LWJGL bundle packaging and runtime archive validation.
- Child-process lifecycle test scopes startup-order assertions to `startGameHost()` and separately verifies the initialized-bridge guard in `rebindGameSurface()`, avoiding false failures from source-order-only matches.
- Java 8 compilation of the runtime bridge, including `AxisGameBootstrap`.
- Java 17 host smoke tests including compilation of the `JREUtils` JNI boundary and JLI launch arguments/renderer selection, LWJGL event consumption, touch controls, Android game loop/FPS pacing and OpenAL adapter behavior.
- C++17 syntax-only compilation of `axis_embedded_jvm.cpp` with strict warnings.

## Execution still performed by the Android build/device

The local workspace has no Android NDK toolchain or physical Android device. GitHub Actions must compile the ARM64 JNI code and assemble the APK. The final device test must launch the selected Minecraft instance, create an EGL context, draw actual world frames, accept touch/keyboard/mouse input and play game audio. A green source suite cannot replace those execution checks.
