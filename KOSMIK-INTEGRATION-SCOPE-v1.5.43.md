# Kosmik TurboX 1.5.43 — Auto Profile Switch

## Incremental module added

Auto Profile extends the existing foreground game detector. It is an original Kosmik implementation and does not import third-party code or artwork. When enabled in Tools Pembantu, the existing foreground-game service reads the saved performance mode for the detected package and applies it through the existing Shizuku command engine.

## Behavior and safeguards

- Usage Access is required to identify the foreground game.
- Shizuku must be running and authorized before system/game-mode commands can be applied.
- Profile selection remains stored per package using the existing `mode_<package>` preference keys.
- Automatic mode application targets the detected package directly and does not overwrite the user's manually selected game in the Game Library.
- A manual FPS cap is only reused when its recorded target package matches the foreground package.
- Auto Profile can be disabled independently from Auto Detect.
- If Shizuku is unavailable, no profile command is sent; the service retries while Auto Profile remains enabled.

## Existing systems retained

The Command Deck, existing game library, per-game profile selector, graphics settings, floating HUD, macro systems, game assistant cards, audio, FPS tools, file center, account/access gates, and existing service structure are retained.

## Not added or claimed

This update does not claim hardware fan control, kernel tuning, notification blocking, recording gallery management, or a true in-game FPS reading where Android does not provide a valid sample. Those require separate APIs, permissions, or device testing.

## Validation

Kotlin parser checks and archive/integrity checks are to be run on the packaged source. A complete Android Gradle build and physical-device test are not available in this runtime.
