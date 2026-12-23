# Netro Launcher Bedrock — v1.4.0

**Developer By Imzyy**

Netro is a landscape Android companion launcher for an installed Minecraft Bedrock-compatible app. The UI uses a white / charcoal palette, the default language is Indonesian, and English can be selected in Tools.

## v1.4.0 — UI, Floating Utility & Creator Tools

### Launcher UI and identity
- Refined landscape navigation and spacing for the control-center layout.
- Added a custom Netro app icon and a visible `N · NETRO · IMZYY DEV` brand treatment.
- Added **Developer By Imzyy** credit on the home page and in the launcher navigation rail.
- Added a language switch. Indonesian is the default; English can be selected from the top bar or Tools. Changing the language refreshes the in-game HUD and utility labels too.
- Added an in-app Guide page that describes major features and compatibility limits.

### Minecraft-only floating utility
- The Accessibility service checks only foreground window-state events against the selected Minecraft package. It ignores `TYPE_WINDOWS_CHANGED`, which can be triggered by the overlay windows themselves and could otherwise close the utility panel. It does not retrieve window text or inspect screen content.
- When the selected Minecraft app is in front, tap the floating `N` chip to open the draggable Netro Game Utility panel.
- The panel includes 12 base touch actions plus any custom skill buttons created in Netro. It uses a scrollable button grid so extra controls remain reachable in landscape mode: camera/F5, drop/Q, off-hand, free-look, inventory, jump, sneak, sprint, swap, chat, and previous/next hotbar.
- Tap each utility tile to replay a single tap at its calibrated target. Long-press a tile to calibrate it. Targets are user-calibrated screen coordinates, not keyboard keycodes.
- The panel shows the display refresh rate. The actual Minecraft FPS is shown as unavailable because Android does not provide an ordinary companion app with internal FPS telemetry for another app.
- The panel position is saved locally.

### Custom skill buttons
- Add custom labels such as `DASH`, `POWER`, or `SKILL 1`.
- Custom buttons appear alongside the 12 base HUD controls and are included in saved profile snapshots.
- Each custom button can be calibrated to an existing touch target in Minecraft or a compatible Bedrock add-on.
- The button builder does not generate the underlying ability or convert Java bytecode into Bedrock behavior.

### Java archive to Bedrock starter add-on
- Select a user-owned Java `.jar` / `.zip` archive.
- Extracts PNG assets under `assets/<namespace>/textures/` with archive entry, per-file and total-size limits.
- Places common block and item textures in Bedrock-style folders and generates starter `terrain_texture.json` / `item_texture.json` atlas files where applicable.
- Produces a `.mcaddon` containing a resource pack plus a behavior-pack template with sample function placeholders and a porting guide.
- Includes a JSON conversion report.

**This is a texture extraction and scaffolding workflow, not a full Java mod converter.** Java/Forge/Fabric bytecode, mod events, custom models, entity geometry, animation controllers, recipes, and gameplay logic are not automatically translated. Java GLSL shader packs cannot be installed as-is on Bedrock; use packs made for Bedrock or recreate effects using supported Bedrock capabilities. See [Minecraft edition differences](https://learn.microsoft.com/en-us/minecraft/creator/documents/differencesbetweenbedrockandjava) and [Bedrock resource-pack docs](https://learn.microsoft.com/en-us/minecraft/creator/documents/resourcepack?view=minecraft-bedrock-stable).

## Retained features
- Automatic and manual game package selection.
- Version information and Android installer handoff.
- `.mcpack`, `.mcaddon`, `.mcworld` import handoff to the selected game.
- Resource / behavior pack manifest inspection, UUID and dependency checks, SHA-256, and import history.
- Saved HUD profiles, four base layouts, 12 controls, joystick, and per-control calibration.
- Smooth / Balanced / Visual settings for the Netro overlay only.

## Important Android and game limitations
- Accessibility overlay gestures send screen taps/swipes. They do not inject keyboard keycodes such as `Q` or `F5` into every Android game. A Q/F5 tile works only when calibrated to a corresponding on-screen control.
- Android accessibility gesture dispatch may cancel an in-progress gesture when a new gesture is dispatched. The joystick remains a directional swipe on release, not continuous analog input.
- The actual Minecraft FPS is not available to this companion app. The panel displays display refresh rate separately and does not label it as game FPS.
- Netro cannot modify Minecraft's private settings, force GPU clocks, or guarantee a higher game FPS. Performance advice and overlay-size presets are provided instead.
- Installer metadata is informational; it does not prove whether a package is genuine, licensed, or pirated.
- Private world and pack folders are not directly accessed. Import is handed to Minecraft through Android document intents.

## Build
1. Open the `NetroLauncherBedrock` folder in Android Studio.
2. Install Android SDK Platform 35 and JDK 17.
3. Sync using Android Gradle Plugin 8.7.3 and Kotlin 2.0.21.
4. Build the `:app:assembleDebug` task.
5. Install the debug APK on an Android device and test with the target Minecraft version.

The source authoring environment did not have Android SDK / Gradle installed, so this ZIP has **not** been compiled into an APK or tested on a live Android device. Run `bash scripts/verify-source.sh` for source and XML checks first; a successful static check is not a substitute for an Android build and device test.

## Main source files
- `app/src/main/java/com/netro/launcher/MainActivity.kt` — launcher UI, language, guide, package detection, import management, Java archive extraction and `.mcaddon` scaffolding.
- `app/src/main/java/com/netro/launcher/NetroAccessibilityService.kt` — floating HUD, game foreground detection, draggable utility window, calibrated controls and joystick.
- `app/src/main/java/com/netro/launcher/NetroProfileStore.kt` — saved control layouts and snapshots, including custom skill button targets.
- `app/src/main/res/drawable/ic_netro_launcher.xml` — Netro application icon.
- `app/src/main/AndroidManifest.xml` — launcher identity and accessibility service declaration.
- `scripts/verify-source.sh` — static source and XML checks.
