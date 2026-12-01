# AXIS v1.35.2 — Amethyst GLFW JNI ABI correction

## What changed in this source patch

- `net.kdt.pojavlaunch.utils.JREUtils.setupBridgeWindow` now declares `Object`, matching the upstream JNI descriptor `(Ljava/lang/Object;)V`. Android `Surface` is still passed at runtime because `Surface` is an `Object`; using `Surface` as the declared Java parameter changes the descriptor and can prevent native method lookup.
- `JREUtils` explicitly loads `libpojavexec.so` before the native bridge methods can be invoked. `CallbackBridge` continues to initialize the Amethyst input queue and callbacks.
- `AxisAndroidGameBridgeAssets` verifies SHA-256 for every native library named by the imported bridge manifest before staging the bridge JAR for Minecraft.
- Regression checks now validate the actual LWJGL module selector, actual JAR entry paths, native hash checks and the exact JNI signature.
- Lifecycle tests now assert the Amethyst bridge that the game Activity actually calls rather than the former Mojo GLFW diagnostic path.

## What this does not prove

This patch fixes a source-level JNI ABI mismatch and strengthens bridge integrity checks. It does **not** contain generated Amethyst JARs or native binaries from a fresh upstream build, and it does not prove Minecraft has created an EGL context, rendered a world, or completed gameplay. The hosted GitHub Actions Android build and real-device acceptance test are still required.

## Required device acceptance

1. Launch a supported LWJGL 3.3.3 instance and a supported 3.4.1 instance.
2. Confirm the Android Surface binds, the game window initializes, and MobileGlues renders the title screen and a world.
3. Test touch, physical keyboard, mouse buttons, cursor movement, wheel, clipboard and window resize/recreate.
4. Confirm OpenAL output, leave the world, close the game, and launch it again without stale EGL/JNI state.
5. Repeat with GL4ES only on a Minecraft version/profile supported by that renderer.

Do not mark the renderer ready from a successful source test or APK compilation alone.
