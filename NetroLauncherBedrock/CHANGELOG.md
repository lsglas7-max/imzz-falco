# Netro Launcher Bedrock — Changelog

## v1.4.0 — UI & In-Game Utility Upgrade

- Bumped Android version code to 6 so this release is recognized as an update over the prior package.

- Refined landscape navigation, card spacing, and the Netro home page.
- Added the Netro `N` app icon and visible **Developer By Imzyy** credit.
- Indonesian is the default launcher language, with an English switch.
- Added the in-app guide with feature explanations and capability notes.
- Added a draggable floating Game Utility panel, shown when the selected Minecraft package is in the foreground.
- Added all 12 base touch actions and custom skill buttons to the floating panel; panel contents scroll when needed.
- Avoided `TYPE_WINDOWS_CHANGED` foreground detection so changes caused by Netro's own accessibility overlays do not close the utility panel.
- Added custom touch-button creation for manually mapping skill controls.
- Improved the Java asset workflow: PNG extraction, basic Bedrock texture atlases, and a behavior-pack starter template.
- Kept honest limitations visible: no general Minecraft FPS access, no universal keyboard injection, and no automatic Java bytecode/GLSL shader conversion.
- Source verification script passes, including XML well-formedness checks.

## Build status

Source static checks pass. This source package has not been compiled with Android Gradle Plugin or tested against a live Minecraft installation in the authoring environment because Android SDK/Gradle are unavailable there.
