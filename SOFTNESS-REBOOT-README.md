# SOFTNESS REBOOT — Premium Performance Edition 1.2.0

A separate Android module inside `lsglas7-max/imzz-falco`. The existing `app/` (KosmikTurboX) module is not edited.

## New dashboard and controls
- Premium dark / blue Compose dashboard with heavier typography and status chips.
- Live RAM overview: total, available and approximate occupied memory.
- **Global RAM housekeeping:** one explicit user action runs `am kill-all`, which asks ActivityManager to reclaim only processes that Android considers safe to kill (typically cached/background processes). It does not force-stop foreground applications.
- **Global app-cache trim:** runs `pm trim-caches 2G`, asking Package Manager to trim application cache files only as needed to reach about 2 GiB free storage. It does not clear app data, logins, photos, game saves, or personal files.
- Before/after memory and `/data` free-space snapshots are included in the live console. This is a one-shot action; no constant cleaner service or aggressive background loop is installed.
- CPU control: requests Android Fixed Performance Mode through `cmd power` / vendor Power HAL. It is system-wide, not per-app clock control.
- GPU + per-game policy: selects a game/app and requests Android Game Mode `performance` or restores `standard`; the Android/OEM intervention may coordinate CPU/GPU behavior.
- FPS stabilizer: uses the platform Game Mode performance intervention where supported. It is not a guaranteed FPS lock or frame-rate measurement.
- Thermal awareness using Android `PowerManager`; at severe status or above, Softness attempts to restore CPU and selected Game Mode policies to normal when Shizuku permission is still available.
- Read-only device diagnostics and confirmed system reboot.

## Hardware / safety limits
Softness does not write CPU/GPU clock or voltage nodes, disable thermal protection, force-stop foreground apps, delete app data, or promise a fixed FPS. `am kill-all` is limited by Android to processes considered safe to kill; affected background apps may need to reload and that reload can temporarily consume CPU/battery. `pm trim-caches 2G` is storage-pressure based: if the device already has at least the target free storage, it may trim little or nothing. Android normally reclaims RAM itself, and a larger “free RAM” number is not automatically faster. Android/OEM firmware decides whether Fixed Performance Mode and Game Mode commands are supported. Unsupported commands are shown in the live console. Sustained performance can increase power draw and heat. The thermal guard is best-effort only: OEMs can delay, suppress, or handle thermal events differently, so users must still stop gaming and cool the phone when it becomes hot.

RAM available is a snapshot. Android intentionally uses otherwise-unused RAM for caches and reclaims it when required; a lower free-memory number does not automatically mean a performance problem.

## Verifikasi source

Setelah ZIP diekstrak, jalankan `bash VERIFY-SOFTNESS.sh` untuk memeriksa checksum setiap file source.

## Build
From the repository root after integration:

```bash
gradle :softness:assembleDebug --no-daemon
```

APK:
`softness/build/outputs/apk/debug/softness-debug.apk`

GitHub Actions workflow: `.github/workflows/build-softness.yml`
Artifact: `Softness-Reboot-APK`

## Shizuku setup
1. Install and start Shizuku using a method supported by the device.
2. Open Softness Reboot and grant the app Shizuku permission.
3. Use **OPTIMIZE ALL APPS • RAM + CACHE** before gaming; run once and read the console result. Refresh RAM / run device scan as needed.
4. Select the game package then apply Game Mode Performance if the device supports it.
5. Enable CPU Fixed Performance Mode only when the device is cool and has sufficient battery.
6. Restore CPU and Game Mode to normal after gaming.
7. Reboot only after saving work.

Game Mode performance requires supported Android 12+ / OEM implementation. Some games and Samsung firmware may ignore or reject the request.


## Why the global optimizer is deliberately one-shot
Android's `am kill-all` command only targets processes ActivityManager considers safe to kill (cached/background); it is not a force-stop of all packages. The Package Manager `trim-caches` operation works across applications in least-recently-used order and only removes cache when free storage is below the requested target. If storage already has at least 2 GiB free, it can legitimately remove nothing. This avoids deleting caches when storage pressure is absent.

RAM cache and disk app cache are different. Android normally keeps useful processes/data cached in RAM for faster reopen and reclaims them as needed. Clearing them repeatedly can increase cold-start CPU/battery load, so Softness performs no automatic repeating cleaner and does not promise higher FPS from a cache clear.

Developer references:
- https://android.googlesource.com/platform/frameworks/base/+/master/services/core/java/com/android/server/am/ActivityManagerShellCommand.java
- https://android.googlesource.com/platform/frameworks/base/+/master/core/java/android/content/pm/PackageManager.java
- https://developer.android.com/games/optimize/adpf/gamemode/gamemode-api
- https://developer.android.com/games/optimize/adpf/gamemode/fps-throttling
