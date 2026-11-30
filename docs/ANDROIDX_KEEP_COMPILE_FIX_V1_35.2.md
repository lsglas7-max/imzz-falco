# AndroidX `@Keep` Compile Fix — AXIS v1.35.2

## Failure confirmed by CI diagnostics

The uploaded Gradle log fails at `:app:compileDebugJavaWithJavac`. The compiler reports 11 instances of `cannot find symbol` for `androidx.annotation.Keep` in:

- `app/src/main/java/net/kdt/pojavlaunch/utils/JREUtils.java`
- `app/src/main/java/org/lwjgl/glfw/CallbackBridge.java`

Both source files intentionally retain `@Keep` on Android-side JNI classes and methods. The app module did not declare the AndroidX Annotation artifact, so the annotation type was absent from the Java compile classpath. These are repeated manifestations of one missing dependency, not 11 separate source defects.

## Minimal fix

Added this app-module dependency in `app/build.gradle`:

```groovy
implementation 'androidx.annotation:annotation:1.11.0'
```

The project already declares Google's Maven repository in `settings.gradle`, which is the repository required for this AndroidX artifact. The selected `1.11.0` is the stable release documented by Android Developers as of November 2026.

## Scope

Only the app compile classpath and a regression test were changed. No Android UI, menus, CSS, JavaScript behavior, navigation, launcher feature, SDK level, target SDK, or native engine behavior was changed. The existing `@Keep` annotations remain in place for JNI-facing methods.

## Verification performed locally

- Regression test checks the AndroidX Annotation dependency is declared.
- Regression test checks both JNI-facing classes still use `@Keep`.
- Project Python unit tests and source-format checks are run against this source tree.

A full Android Gradle build must still run in GitHub Actions to confirm dependency resolution and Android compilation in the CI environment.
