# IMZYY KNOX Game Turbo v9.2.0 — Shizuku UserService Cache Fix

## What changed

The old command runner reflected into Shizuku's private `newProcess` method. That path is deprecated and is not a stable API for future Shizuku releases. The command bridge now uses the documented `Shizuku.bindUserService` API with a small AIDL contract.

## Cache safety

Per-app cache clearing still calls:

`pm clear --cache-only PACKAGE`

It does not use `pm clear PACKAGE`, which would clear application data. The selected package name is validated before a command is issued. The UI reports the actual command output or exception detail when Android rejects a request.

## Build and validation

- Gradle AIDL generation is enabled for the app module.
- Version is 9.2.0 / versionCode 39.
- Full Gradle build and physical-device verification are pending. The working environment used to prepare this patch could not download Gradle because external network access was unavailable.

## Permission cleanup (9.2.0)

- Removed the automatic notification-permission prompt on first launch.
- Removed the bulk permission wizard from the launcher and floating Tools page.
- Overlay, Usage Access and Shizuku are shown as the three common integrations; microphone, DND, display settings, ADB and system-wide external-cache clearing remain feature-scoped.
- Removed exact-alarm permissions; service recovery now uses inexact alarms plus the persisted JobScheduler safety net.
- Removed `POST_NOTIFICATIONS` because the app does not post ordinary notifications. The foreground-service notification remains part of the service; Android may surface it through its active-apps UI when notification permission is not granted.
- `MANAGE_EXTERNAL_STORAGE` remains declared only because Android explicitly requires it for `StorageManager.ACTION_CLEAR_APP_CACHE`; that flow is optional and is not requested at startup.

## Additional reliability changes

- Added the documented AIDL teardown transaction for the UserService.
- Set a deterministic Android system binary PATH for shell processes.
- Failed command messages now prefer stderr, so the underlying reason is not hidden by generic stdout.
- UserService version was increased to force Shizuku to recreate the remote runner after upgrade.
