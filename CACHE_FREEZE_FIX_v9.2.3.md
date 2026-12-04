# IMZYY KNOX Game Turbo v9.2.3 — Cache Exclusion & Freeze Fix

- Cache Cleaner explicitly excludes `com.imzyyknox.gameturbo` during inventory and again at the Shizuku command boundary.
- Removed system-wide cache-clearing operations because they cannot guarantee excluding this app.
- No startup, optimize, CACHE APP, or floating-cleanup shortcut deletes Game Turbo's own cache directory.
- Other apps are cleaned one package at a time using `pm clear --cache-only`; app data is not the selected target.
- Package inventory and game detection run on background workers.
- Floating cache inventory refreshes only while its panel is visible, no more often than once per minute.
- Removed recursive main-looper handling, added Activity lifecycle guards, and fixed truthful success/failure reporting.
- Version 9.2.3 / versionCode 42.

This is a source patch. A full Gradle/APK build and device test are still required.
