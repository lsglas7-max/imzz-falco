# Kosmik TurboX v1.5.45 — Macro Pelicin Scope

## Changed files
- `MacroTuning.kt`: per-slot profile/config storage and built-in presets.
- `MacroPads.kt`: compact expandable Pelicin editor, preset chips, editable numeric settings, FLICKER block, and coordinate re-picking for existing touch steps.
- `MacroBlocks.kt`: FLICKER block definition and readable step detail.
- `Bantu.kt`: FLICKER runner support, configurable tap interval, and per-run swipe curve forwarding.
- `TouchControlAccessibilityService.kt`: optional quadratic swipe path with fixed configured endpoints.
- `app/build.gradle.kts`: version 1.5.45 / code 50.

## Per-slot values
- FLICKER interval: 0–3000 ms.
- Speed: 0.25x–4x.
- Gap between blocks: 0–5000 ms.
- Swipe arc: -35% to +35%; zero keeps the swipe straight.

## Built-in profile starting values
- FLICKER: 55 ms / 1.50x / 0 ms / 0%.
- ULTRAMEN: 35 ms / 3.20x / 0 ms / 0%.
- LOYO: 220 ms / 0.70x / 160 ms / 0%.
- FLASHER FLICKED: 75 ms / 1.80x / 25 ms / +14%.
- LAMBAT KALI: 420 ms / 0.45x / 280 ms / 0%.

All profile values can be edited. The labels do not imply universal compatibility or guaranteed frame-perfect timing; Android gesture dispatch and game input handling can vary.
