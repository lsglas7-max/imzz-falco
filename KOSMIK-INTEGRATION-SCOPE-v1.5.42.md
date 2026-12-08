# Kosmik TurboX 1.5.42 — Integration scope

## Source review

The first archive contains documentation and website assets for ZKMNEXT GameSpace, not an Android/Kotlin app source tree. Its included `LICENSE` identifies the product as proprietary and restricts copying, adaptation, rebranding, and derivative works. This update therefore does not import its code, web UI, design assets, fonts, or artwork.

The second archive is the Kosmik TurboX Android/Kotlin project and remains the only codebase being changed.

## Added to Kosmik

- Original Kosmik Command Deck on the Beranda page.
- Direct navigation to the project's existing Game, Graphics, Macro, Game Assistant, Menyala, Audio, FPS Monitor, and File Center modules.
- Per-game performance-mode persistence keyed by Android package name.
- Selection restores the stored profile; it applies immediately only if Shizuku is ready.

## Existing Kosmik modules kept intact

- Installed-game detection and selection.
- Graphics profile controls.
- Floating panel / HUD.
- Macro editor, macro pads, PC key presets, and touch accessibility bridge.
- Game assistant, audio enhancement, FPS monitor, usage-time page, and file center.
- Existing account, owner, and access-gate flows.

## Not represented as implemented

The supplied GameSpace documentation mentions capabilities which are not present as equivalent engines in this Kosmik project, including its own App Templates whitelist/blacklist workflow, game-grouped album/recording manager, notification barrage suite, alternate Explore/Handheld/Gamepad navigation engines, and a broad set of device-specific kernel/fan/charging controls. Those capabilities are not faked as working toggles in this update. They need independent implementation and device/API validation before being exposed as operational.

## Validation status

Source-level edits and archive structure are reviewed. An Android Gradle build and physical-device test were not run in this environment; the archive has no Gradle wrapper and no system Gradle executable was available.
