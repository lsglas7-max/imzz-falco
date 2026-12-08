# Kosmik TurboX 1.5.44 — Compact Macro and Resource Detail

## Macro Pad changes

- The editor is compacted to a 340 dp maximum width, with shorter action rows.
- HIDE/SHOW is available at the editor header. HIDE closes the editor and floating pads; the existing quick control can show the pads again.
- Each pad editor has TOUCH and PC CODE modes.
- PC CODE stores up to 120 keyboard/wait instructions per slot.
- Supported PC CODE instructions: key tap, key hold, and wait.
- A slot with PC CODE executes its PC instructions first and then its legacy touch steps, if any.
- PC CODE requires explicit MOBILADOR mode opt-in and Shizuku authorization. It reuses Kosmik's existing InputManager injector; compatibility with individual third-party keymapper apps/games is not guaranteed and no proprietary integration API is assumed.
- Stop paths release held keyboard states.

## Tools Pembantu resource details

- Modrinth search result opens an in-app detail panel.
- Detail panel reads the project's gallery, body, categories, source/wiki/issues/community links, and recent versions.
- Each release displays game-version/loader metadata and individual file entries.
- Game version and loader filters are provided to narrow the release list.
- Each download uses the exact file URL returned by the Modrinth API and is saved to Kosmik File Center.
- Downloaded resources are not installed or executed automatically.
- Image/file URLs require HTTPS and a Modrinth host; the existing File Center performs public-address/redirect validation and supported-extension checks for downloads.

## Retained behavior

The existing game detector, Auto Profile, game library, performance profiles, FPS monitor, audio tools, command deck, external controls, and classic touch macro engine are retained.

## Validation boundary

A complete Android Gradle build and real device test are not available in this runtime. Static source checks, consistency checks, and ZIP integrity checks should be run before publishing the APK.
