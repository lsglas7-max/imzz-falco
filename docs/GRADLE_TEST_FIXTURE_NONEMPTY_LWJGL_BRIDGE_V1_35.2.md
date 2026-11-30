# Gradle Unit-Test Fixture Correction — AXIS v1.35.2

## Diagnostic evidence

The uploaded Gradle diagnostics report 27 tests with exactly one failure:

`MinecraftLaunchSpecBuilderTest.androidBridgeReplacesOnlyGlfwAndOpenGlAndRetainsLwjglCore`

The failure is thrown at `MinecraftLaunchSpecBuilder.java:160` because the optional Android LWJGL/GLFW compatibility JAR must exist and have a length greater than zero. The test previously used `File.createNewFile()`, which creates a zero-byte file, so the fixture contradicted the production precondition.

## Minimal correction

The test now writes a small, valid JAR archive containing a test marker entry using `JarOutputStream`. It retains the same filename (`lwjgl-3.3.3-merged-modules.jar`), runtime directory, Minecraft metadata, and classpath assertions.

No production application source, Android UI, menus, styles, launcher functionality, Gradle dependency, native library, or renderer selection logic is changed.

## Verification boundary

This corrects the failing test fixture identified by the attached Gradle HTML report. The full Android Gradle unit-test task must be rerun in GitHub Actions to confirm the test passes in the same CI environment. This patch does not claim that APK packaging or on-device Minecraft gameplay has been verified.
