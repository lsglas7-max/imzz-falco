# Netro Launcher Bedrock — v1.3.0

**Developer By Imzyy**

Netro is a landscape Android companion launcher for installed Minecraft Bedrock-compatible game apps. It does not bundle, modify, or redistribute Minecraft. The launcher identity remains white, charcoal and gray.

## v1.3.0 — Universal Game Detection & Performance Center

### Universal game detection

- Scans installed apps that expose a launcher activity and matches visible app names / package IDs containing Minecraft or Bedrock indicators.
- Recognizes the standard `com.mojang.minecraftpe` package, common package-name variants, and differently distributed builds when their launcher label or package ID identifies Minecraft / Bedrock.
- Includes a manual app picker from all launcher apps visible through Android's declared launcher-intent query. This provides a fallback for renamed package IDs.
- Remembers the selected package and uses it when launching the game or handing `.mcpack`, `.mcaddon`, and `.mcworld` files to Android.
- Shows visible app label, package ID, version name/code, first install/update date, and installer-package metadata when the OS exposes it.
- Does not label an installation as genuine or pirated. Installer metadata is informational only and cannot establish licensing or authenticity.
- Package detection is scoped to launcher activities through `<queries><intent>`; it does not request `QUERY_ALL_PACKAGES`.

### Minecraft Settings Center

- Opens Android's App Info page for the selected game package.
- Opens Android Display Settings for user-controlled display / refresh options where supported by the device.
- Provides launch access to the selected game.
- The actual Minecraft graphics, touch settings, render distance, world settings and private options remain controlled inside Minecraft. Android does not provide a normal companion app with unrestricted write access to another app's private data.

### Performance Lab

- **Smooth:** reduces Netro HUD scale to 0.84 and overlay opacity to 0.62.
- **Balanced:** uses HUD scale 0.96 and opacity 0.82.
- **Visual:** uses HUD scale 1.08 and opacity 0.96.
- Applying a profile refreshes the active Netro accessibility overlay.
- Includes device model / Android version information and guidance for reducing in-game graphics load (lower render distance, reduce particles, disable expensive visual options, and use lighter packs).
- These presets optimize Netro's own overlay only; they cannot force Minecraft's FPS, GPU clocks, graphics engine, or hidden app configuration to change.

## Retained v1.2.0 features

- Saved HUD profiles: create, rename, load, save and delete local control profiles.
- Four HUD layouts: Classic, Compact, Left-handed and Split.
- 12 calibrated touch controls and a gesture-based directional joystick.
- Resource Pack and Behavior Pack / Add-on import entry points.
- Pack manifest validation, UUID / dependency inspection, SHA-256, and import history.
- Java archive PNG texture extraction into a basic Bedrock resource-pack scaffold. This is not a full Java mod converter.
- `.mcpack`, `.mcaddon`, and `.mcworld` handoff to the selected installed game package.

## Package visibility and detection limits

Android 11 and newer filter which installed packages an app can inspect. Netro declares a launcher-intent query and scans visible apps that have a launchable activity. It deliberately does not request broad access to every installed package. If a modified build uses an unrelated app name and package ID, choose it manually from the installed-app picker. Apps without a launcher activity cannot appear in this list.

The installer package reported by Android can be missing, changed, or unavailable. It is not proof of authenticity, ownership or license status. Netro does not bypass package signatures, payment/licensing checks or installation restrictions.

## Performance limits

A normal Android companion launcher cannot directly change another app's private graphics settings or force its GPU/FPS behavior. Netro's Smooth / Balanced / Visual profiles only change Netro overlay size and transparency. For actual Minecraft performance adjustments, change supported graphics options inside the game. The suggested starting points are lower Render Distance, reduced particles, disabling expensive visual settings, and choosing lightweight packs; available settings vary by game version and device.

## Build

1. Open the `NetroLauncherBedrock` folder in Android Studio.
2. Install Android SDK Platform 35 and JDK 17.
3. Sync using Android Gradle Plugin 8.7.3 and Kotlin 2.0.21.
4. Build > Build Bundle(s) / APK(s) > Build APK(s).
5. Install the generated APK on an Android device.

This source-preparation environment does not include Android SDK / Gradle, so the archive does not contain a compiled APK and has not been tested against a live Minecraft installation. Run `bash scripts/verify-source.sh` for the included source and XML checks. Static checks do not replace a full Android build or device test.

## Source layout

- `app/src/main/java/com/netro/launcher/MainActivity.kt` — launcher UI, game detection / selection, version information, settings shortcuts, performance presets, pack management and imports.
- `app/src/main/java/com/netro/launcher/NetroAccessibilityService.kt` — 12 floating controls, virtual joystick, calibration, gesture dispatch and HUD scale / opacity settings.
- `app/src/main/java/com/netro/launcher/NetroProfileStore.kt` — per-profile layout, target and control-state persistence.
- `app/src/main/AndroidManifest.xml` — package visibility scoped to launcher activities and app entry points.
- `scripts/verify-source.sh` — source and XML validation checks.


## Build hotfix

The v1.3.0 source archive includes the missing `releaseJoystick()` cleanup method in `NetroAccessibilityService.kt`. It resets the joystick touch vector on cancellation and service cleanup without dispatching an extra gesture or clearing the HUD-drag transition state. The source verifier checks that the method is present.
