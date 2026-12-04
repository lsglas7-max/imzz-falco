# IMZYY KNOX Game Turbo v9.2.0 — Permission Cleanup

## Main changes

- No notification-permission prompt on first launch.
- No bulk permission wizard.
- Permission center only surfaces the three common integrations: overlay, Usage Access, and Shizuku.
- Microphone, DND, refresh-rate/write settings, ADB-only controls, and system-wide cache cleanup remain explicitly tied to the feature that needs them.
- The system-wide cache-cleanup dialog still requires Android's `MANAGE_EXTERNAL_STORAGE` permission; it is not requested unless the user selects that feature.
- Exact-alarm permissions removed; recovery uses inexact alarms and the persistent JobScheduler fallback.

## Shizuku and cache runner

- UserService remains the command transport instead of reflecting into Shizuku's private `newProcess` method.
- UserService version bumped to 3 so Shizuku recreates the service after update.
- Added AIDL destroy transaction according to Shizuku's UserService lifecycle contract.
- Shell process PATH is set to Android's standard system binary directories.
- On non-zero exit, error reporting now prefers stderr.
- Per-app clearing remains `pm clear --cache-only PACKAGE`; it does not call full `pm clear PACKAGE`.

## Validation limits

XML/manifest parsing, AIDL/source consistency checks, archive integrity, and targeted static checks were performed. A full Gradle APK build and device-side Samsung Browser cache-clear test were not possible in this environment; do not treat this source ZIP as a verified APK.
