# AXIS v1.36.4 — Gradle asset staging and CI diagnostics

Release: `1.36.4-gradle-asset-staging-fix` / versionCode `44`.

## Targeted build hardening

- Replaced the custom `DefaultTask` plus Android Variant API wiring for the runtime bridge JAR with Gradle's built-in `Sync` task. The generated assets directory is registered as a static main-assets source directory, and every `merge*Assets` task depends explicitly on the staging task. The packaged path remains `assets/runtime/axis-runtime-bridge.jar`.
- Split the Android Gradle build into named stages: clean, bridge/desktop, app unit tests, lint, and APK packaging. Each stage gets its own full log artifact. On failure, the Actions console prints only the first failure context (about 29 lines) instead of streaming the full stack trace or dumping another 100 lines.
- Preserved the pinned LWJGL 3.3.3 bundle, Bionic/ARM64 runtime resolver, selected native renderer backends, existing AXIS UI and launcher flow.

## Local validation

- The complete Python regression suite passed: 100 tests.
- Source checksums, formatting, project verification, workflow YAML, release metadata, Gradle bootstrap and native bridge contracts are checked independently.
- Gradle/Android SDK native APK compilation could not be executed in this sandbox because the Gradle distribution host does not resolve and no Android SDK/NDK is installed. Therefore this note does not claim hosted GitHub Actions or device gameplay has passed.

The next GitHub Actions run will identify the precise failing Gradle stage and upload its dedicated log rather than presenting only a long undifferentiated stack trace.
