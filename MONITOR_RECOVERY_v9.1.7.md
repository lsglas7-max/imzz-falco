# v9.1.7 Monitor & Floating Recovery Fix

## UI
- Rebuilt `PerformanceMonitorView` header and metric layout to remove overlapping KNOX LIVE / SYSTEM MONITOR text.
- Metric tiles flow into up to four columns with a two-row layout for the standard eight metrics.
- Floating monitor size: 320dp by 142dp; drag coordinates are clamped against this size.

## Sampling
- `SystemMonitorEngine.read()` no longer waits for Shizuku shell reads. It reads local sources and immediately returns the last recent remote sample.
- Shizuku CPU/GPU data refreshes on one daemon worker at a minimum 2.2-second interval, with a 3.2-second command timeout.
- FPS `dumpsys` work runs on its own daemon worker and updates the HUD asynchronously.
- GPU unavailable states remain explicit (`NO COUNTER` / `NO DATA`); no fabricated load values are used.

## Recovery
- Rolling AlarmManager watchdog checks every three minutes. In-process overlay watchdog repairs detached views. Recovery remains best-effort under Android background-start, idle-alarm, OEM, and explicit Force Stop policies.

## Build status
- Source-level checks only. Full Android APK compilation and Galaxy A07 runtime validation are still required.
