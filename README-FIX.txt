IMZYY AXIS v1.30.0 — BUILD ERROR FIX ONLY

What is included:
1) app/build.gradle replacement:
   - Adds AndroidX Activity, AppCompat, Core and ML Kit Text Recognition dependencies
     required by the already-existing Galaxy Autopilot source files in the app module.
   - Generates AI_API_URL / AI_API_URL_2 BuildConfig constants from the existing
     Gradle properties or GALAXY_AI_API_URL / GALAXY_AI_API_URL_2 environment variables.
   - Keeps the AXIS Microsoft client ID, package id, version, SDK, NDK, CMake,
     native configuration, tests and existing dependencies.
   - Uses the AGP Variant API for the generated runtime bridge asset directory.
2) app/src/main/res/values/strings.xml replacement:
   - Adds the two string resources already referenced by accessibility_config.xml.
   - Reuses the existing app name and accessibility description strings.
3) patches/fix-existing-source-imports-and-actions.patch:
   - Corrects the BuildConfig and R imports to the app module namespace.
   - Passes the existing Galaxy AI repository variables into the Gradle build step.

No Kotlin/Java business logic, launcher menus, UI layout, web assets, game runtime,
rendering, native code, or feature behavior is changed by these fixes.

APPLY:
- Extract this ZIP to the ROOT of the existing imzz-falco repository (merge/overwrite files).
- From the repository root run:
    git apply patches/fix-existing-source-imports-and-actions.patch
    git diff --check
    git status --short
- Then commit and push the changes.

Keep your API endpoint values in GitHub repository Variables named
GALAXY_AI_API_URL and GALAXY_AI_API_URL_2, if you use those existing settings.
Do not put access tokens in the push URL or commit them to source control.

Validation note:
The uploaded diagnostics are sufficient to identify and patch the errors shown.
A full GitHub Actions rebuild is still needed to verify the remote APK build; this
container does not have the complete Android SDK/NDK toolchain for a full APK build.
