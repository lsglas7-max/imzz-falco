# AXIS v1.35.2 local source validation

## Release scope

Version `1.35.2-axis-stability-hardening`, versionCode `39`, is a source/build pipeline hardening update carried over the v1.35.1 AXIS codebase. It synchronizes release metadata, adds a version-contract verifier and regression tests, refreshes the dashboard release label, and packages the renderer audit. It does not add a new renderer implementation or claim successful Minecraft gameplay.

## Local checks completed in this workspace

The following checks were run against the v1.35.2 source before packaging:

- SHA-256 verification of every source/documentation file against `SOURCE-FILES.sha256`.
- Python unit tests: **69 tests passed across 10 test modules**, including renderer routing, runtime bootstrap, release metadata, LWJGL bundle packaging, native dependency audit, and child-process lifecycle regressions.
- First-party source-format check.
- Duplicate-key-rejecting GitHub Actions YAML parse.
- Gradle wrapper checksum/AGP compatibility check.
- Project structural and native source-pin verification.
- C++ input-router and strict renderer-selection resolver tests: passed.
- Java 8 bridge compilation (class-file major version 52): passed.
- Java unit/smoke tests and Java-to-JNI-to-native input IPC/OpenAL boundary smoke test: passed. The child-process test also confirms a missing Java executable still reports `-ENOENT` before renderer preflight.

## Checks not performed in this workspace

- Android Gradle APK assembly: Android SDK/NDK are not installed in this workspace.
- Hosted GitHub Actions result: the update has not been pushed from this workspace.
- Physical-device Bionic JRE execution, native `dlopen`, Minecraft LWJGL initialization, world rendering, in-game controls/audio, multiplayer join, and long-session stability.

A green static/source test suite is useful but is not evidence of a playable Android Minecraft renderer. Review `NATIVE_RENDERER_BLOCKER_AUDIT_V1_35.2.md` for the remaining gates.
