# IMZYY KNOX Game Turbo v9.2.1 — AIDL build hotfix

## Build error fixed

The v9.2.0 build failed during `:app:compileDebugAidl` because `IKnoxRemoteShell.aidl` mixed an automatically assigned transaction ID for `execute(...)` with the explicit Shizuku UserService destroy transaction ID.

## Change

`execute(in String[] command, long timeoutMs)` now explicitly uses transaction ID `1`.

`destroy()` retains transaction ID `16777114`, which Shizuku reserves for UserService process destruction.

## Scope

- Version bumped to 9.2.1 / versionCode 40.
- No cache command, permission request, UI, or Shizuku command behavior was changed.
- This source patch addresses the exact AIDL error from `build-log-2.zip`.
- A full Gradle build and on-device test are still required; this environment does not have the Android SDK installed.
