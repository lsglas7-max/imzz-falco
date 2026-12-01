# AXIS v1.34.0 local validation

## Changes covered

- Corrected the pinned LWJGL Android/Bionic 3.3.3 contract. The Ant build and bundle manifest require `liblwjgl.so` (`core`) and `liblwjgl_opengl.so` (`opengl`). OpenAL Soft is built by app CMake as `libopenal.so`; it is not a `liblwjgl_openal.so` bundle module. Android GLFW is a separate `libglfw.so` APK native dependency; a `liblwjgl_glfw.so` output is not mandatory.
- Added a CI-side ZIP/manifest check immediately after the native cross-build. It verifies ZIP integrity, ARM64 ABI, exact LWJGL version, required modules and actual core/OpenGL library paths, and rejects an OpenAL module role.
- Updated the bundle packager, Android importer, launch preflight, and LWJGL OpenAL adapter to use that library contract.
- Updated Skin Studio to show the locally imported PNG as textured cuboid head, torso, arms and legs, with Classic/Slim arm variants and rotation controls. Legacy 64x32 and 128x64 skins are normalized to the correct 64x32 UV canvas; old right-limb textures are copied into modern left-limb UV slots so both sides render.

## Local checks completed

- Python source tests: 59 passed across the bundle packager, native audit, runtime bootstrap, workflow, engine integration, process lifecycle, and Gradle bootstrap tests.
- Workflow YAML duplicate-key and structure validation: passed.
- Gradle bootstrap/version/checksum validation: passed.
- Project/version/XML/HTML bridge and native stack structural verification: passed (`1.34.0-lwjgl-openal-skin-studio`, versionCode 36).
- JavaScript syntax, Python compilation, Bash syntax and source formatting checks: passed.
- Java 8 compatibility compile of the runtime bridge: passed (class-file major version 52).
- Java launch, FPS profile, touch/input, GLFW event loop, and OpenAL adapter fail-closed tests: passed.
- Host C++ compile plus Java/JNI/native input IPC and OpenAL boundary smoke test: passed.
- A generated ARM64-shaped test bundle passed the same manifest checks added to GitHub Actions.

## Not verified here

- The local environment has no Android SDK/NDK (`ANDROID_HOME` is unset), so no local Android APK/NDK build was run.
- GitHub Actions must still run on the repository after these changes are pushed. This local work cannot promise a green hosted build.
- Actual ARM64 device loading, Minecraft 1.21 world rendering, input, OpenAL playback and FPS/stutter behavior still require installation and testing on the phone. The source/host tests do not certify the game as playable.
