# Kosmik TurboX v1.5.47 — Input integration scope

## Touch path

`MacroPads` / `Bantu` / floating PC Keys -> `Macro.runSlot` or `dispatchFloatingKey` -> `TouchControlAccessibilityService` -> Android `AccessibilityService.dispatchGesture`.

- TAP: one tap stroke.
- SWIPE: one down-move-up stroke from calibrated start to end.
- DRAG: a distinct editor/mapping action using the same real continuous touch stroke semantics.
- HOLD / JOYSTICK: continued touch strokes with explicit release.
- Physical USB/Bluetooth keyboard mappings can trigger TAP, SWIPE, DRAG, HOLD, and JOYSTICK.

The Accessibility service is declared in the manifest with `BIND_ACCESSIBILITY_SERVICE`, `canPerformGestures=true`, and `canRequestFilterKeyEvents=true`. The user must explicitly enable it in Android Accessibility Settings; the app cannot silently grant this protected permission.

## Game-specific macro pads

Each floating M pad stores a `targetPackage`. It can be bound to the current foreground game or explicitly set to GLOBAL. Package-bound pads are hidden when another package is foreground. Older saved pads without a target remain GLOBAL for backward compatibility.

## PC KEY path

PC CODE -> `PcMacroRunner` -> `KeyInjector` -> Shizuku-wrapped Android InputManager `injectInputEvent`.

This requires Shizuku running with permission and a game that accepts keyboard events. The PC KEY MODE switch is a local runner switch and does not invoke an official third-party Mobilador API. Legacy preference key `mpad_mobilador_mode` is retained so prior user settings are not lost.

## Access and account behavior

- Sign-in remains required.
- Diamond balance no longer blocks the app main UI, floating overlay service, or Macro Advanced page.
- Macro Bantu / Macro Advanced / Macro Pads do not require feature-unlock checks.

## Display safety

This version does not write Android display density/DPI or resolution, and does not call `wm size` or `wm density`. Touch coordinates are calibrated in the current display coordinate space. Input automation can make a sequence repeatable but cannot itself improve frame rendering or raise FPS.

## Validation boundary

The source was inspected and static checks were run. A full Gradle build and device test cannot be claimed until built with the project's Android Gradle dependencies/SDK and tested on a phone with Touch Accessibility enabled; PC KEY also needs Shizuku.
