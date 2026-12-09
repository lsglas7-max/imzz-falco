# Kosmik TurboX v1.5.46 — Touch Engine Repair / Game Profiles

## Purpose
Restore the actual local input path for touch macros, expose the required Android permission state, and keep each floating M button bound to the intended game package. No display size, density, DPI, or resolution modification is performed.

## Input paths
- TAP: AccessibilityService.dispatchGesture one-shot tap.
- SWIPE: one-finger path from start to end.
- DRAG TOUCH: explicit down-move-up gesture with selectable duration and optional curve.
- HOLD: fixed-position one-shot gesture for the selected duration.
- Macro Bantu and Macro Pads share the same Macro runner.
- PC CODE: Shizuku InputManager keyboard injection; requires Shizuku permission and compatible target-game keyboard input.

## Game profiles
- Each floating M pad stores an optional target package name.
- Pads are visible only while their bound game package is foreground.
- Existing pre-v1.5.46 pads with no target remain GLOBAL for backwards compatibility.
- “IKAT GAME AKTIF” binds the pad to the foreground package or selected package in the Game tab. “GLOBAL” removes the binding.
- Pad slots remain unique in the current local Macro store.

## Permission / diagnostics
- Macro execution no longer requires the separate Macro Bantu diamond entitlement.
- When no input engine is active, the app opens Accessibility settings so the user can enable the protected service manually.
- Macro editor includes TEST TAP and TEST DRAG and reports the actual dispatch callback result.
- PC CODE editor reports Shizuku InputManager readiness.

## Limitations
- Android requires the user to enable the AccessibilityService manually.
- Shizuku/PC KEY does not imply an official integration with any third-party Mobilador application.
- Dispatching a touch macro is not an FPS/rendering optimization.
- Full build and physical-device validation must be performed with Android SDK/Gradle and required permissions.
