# Netro Launcher Bedrock — Changelog

## v1.3.0 — Universal Game Detection & Performance Center

- Added automatic discovery of installed launcher apps whose package ID or visible app name identifies Minecraft / Bedrock.
- Added a manual installed-launcher-app picker for distributions that use an unusual or renamed package ID.
- Added persistent active-game selection; launch and `.mcpack` / `.mcaddon` / `.mcworld` handoff now target the selected installed package.
- Added installed app label, package ID, version code/name, install/update dates and installer-source metadata when Android exposes it.
- Added selected-game Android App Info and device Display Settings shortcuts.
- Added Smooth, Balanced and Visual Netro HUD presets; they adjust the size and opacity of Netro's own overlay and refresh the active accessibility HUD.
- Added device model / Android version summary and per-game graphics tuning guidance.
- Retained the v1.2.0 saved HUD profiles, four layouts, 12 calibrated controls, virtual joystick and pack inspector.
- Kept package discovery scoped to launcher activities declared through `<queries>`; no broad `QUERY_ALL_PACKAGES` permission is requested.

### Platform boundaries

- Detection is based on visible launcher activity, app label and package identifier. An unusual renamed package may need manual selection. Apps without a launcher activity cannot be discovered by this scan.
- Android's installer metadata is only what Android reports; it does not prove whether an app is original, modified, licensed or pirated.
- Netro does not bypass package signatures, license checks, installer restrictions or Android app sandbox boundaries.
- Performance presets tune Netro's overlay only. They do not force Minecraft FPS, GPU clocks, renderer settings or hidden game configuration to change.
- Minecraft graphics and world settings must be adjusted inside the selected game. Netro provides shortcuts to Android App Info and Display Settings, not direct access to private Minecraft settings files.
- A source-level audit is not a substitute for a full Android build and device test. This archive has not been compiled or tested against a live Minecraft installation in this environment.


### Build hotfix
- Added the missing `releaseJoystick()` method referenced by lifecycle and joystick touch handlers.
- Reset joystick vector/state safely on cancellation and service cleanup.
- Added a source-verifier assertion to prevent this missing-method regression.
