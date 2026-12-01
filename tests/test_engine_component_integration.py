import json
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]

class EngineComponentIntegrationTests(unittest.TestCase):
    def test_pins_and_sources_are_immutable(self):
        lock = json.loads((ROOT / "native-stack/STACK_LOCK.json").read_text())
        rows = {row["id"]: row for row in lock["components"]}
        self.assertEqual(rows["mojoexec-android-driver-loader"]["pin"], "9ec4b836e93900135bad823eaac16ebc81cf6b98")
        self.assertEqual(rows["glfw-android-reference"]["pin"], "7a6c6ceb51f20cd0db84dec2914ac1a0237051f6")
        self.assertTrue(rows["mojoexec-android-driver-loader"]["buildFromSource"])
        self.assertTrue(rows["glfw-android-reference"]["buildFromSource"])

    def test_native_build_enables_android_glfw_and_mojoexec_dependency(self):
        cmake = (ROOT / "app/src/main/cpp/CMakeLists.txt").read_text()
        for marker in (
            "GLFW_BUILD_ANDROID ON",
            "GLFW_BUILD_X11 OFF",
            "GLFW_BUILD_WAYLAND OFF",
            "target_link_libraries(glfw PRIVATE android log mojoexec dl m)",
            "OUTPUT_NAME axis_mojo_glfw",
            "add_dependencies(axisengine mobileglues GL mojoexec glfw linkerhook fopenhook)",
        ):
            self.assertIn(marker, cmake)

    def test_jni_bindings_match_the_native_component_contracts(self):
        mojo = (ROOT / "app/src/main/java/git/artdeell/mojoexec/MojoExec.java").read_text()
        glfw = (ROOT / "app/src/main/java/git/artdeell/dnbootstrap/glfw/GLFW.java").read_text()
        self.assertIn("package git.artdeell.mojoexec", mojo)
        self.assertIn("native boolean prepareEgl", mojo)
        self.assertIn("native void configureCustomVulkanDriver", mojo)
        self.assertIn("native void nativeSurfaceCreated(Surface surface)", glfw)
        self.assertIn("native boolean sendRawKeyEvent", glfw)

    def test_native_dependency_licenses_are_in_apk_assets(self):
        licenses = ROOT / "app/src/main/assets/third_party_licenses"
        mojo = (licenses / "MOJOEXEC-MIT.txt").read_text()
        glfw = (licenses / "GLFW-ZLIB.txt").read_text()
        self.assertIn("Copyright (c) 2026 Maksim Belov", mojo)
        self.assertIn("Copyright (c) 2002-2006 Marcus Geelnard", glfw)
        self.assertIn("Camilla Löwy", glfw)
        freetype = (licenses / "FREETYPE-NOTICE.txt").read_text()
        shaderc = (licenses / "SHADERC-APACHE-2.0.txt").read_text()
        self.assertIn("The FreeType Project", freetype)
        self.assertIn("www.freetype.org", freetype)
        self.assertIn("Apache License", shaderc)
        self.assertIn("Version 2.0", shaderc)

    def test_does_not_claim_zink_or_minecraft_window_complete(self):
        audit = (ROOT / "docs/NATIVE_INTEGRATION_AUDIT_V1_29.0.md").read_text()
        self.assertIn("It does not build Mesa, Gallium, Zink", audit)
        self.assertIn("Not connected to the separately", audit)
        self.assertIn("VirGL", audit)

    def test_native_audit_requires_new_shared_libraries(self):
        audit_module = (ROOT / "scripts/audit_android_native_stack.py").read_text()
        for library in ("libaxis_mojo_glfw.so", "libmojoexec.so", "liblinkerhook.so", "libfopenhook.so"):
            self.assertIn(library, audit_module)

    def test_workflow_requires_the_glfw_library_that_cmake_actually_builds(self):
        workflow = (ROOT / ".github/workflows/android.yml").read_text()
        self.assertIn('grep -Fx "lib/arm64-v8a/libaxis_mojo_glfw.so"', workflow)
        self.assertNotIn('grep -Fx "lib/arm64-v8a/libglfw.so"\n', workflow)
        self.assertIn('if unzip -Z1 "$APK" | grep -Fx "lib/arm64-v8a/libglfw.so"', workflow)

    def test_launch_spec_test_uses_a_non_empty_bridge_jar(self):
        builder = (ROOT / "app/src/main/java/com/imzyyaxis/launcher/MinecraftLaunchSpecBuilder.java").read_text()
        spec_test = (ROOT / "app/src/test/java/com/imzyyaxis/launcher/MinecraftLaunchSpecBuilderTest.java").read_text()
        self.assertIn("androidGlfwCompatibilityJar.length() <= 0L", builder)
        self.assertNotIn("assertTrue(bridge.createNewFile());", spec_test)
        self.assertIn("ZipOutputStream", spec_test)
        self.assertIn("import java.nio.charset.StandardCharsets;", spec_test)

    def test_launch_is_not_blocked_by_the_child_process_probe_alone(self):
        backend = (ROOT / "app/src/main/java/com/imzyyaxis/launcher/AxisBackend.java").read_text()
        self.assertIn("findExactBionicRuntime(installedRuntimes, required, true)", backend)
        self.assertIn("findExactBionicRuntime(installedRuntimes, required, false)", backend)
        self.assertNotIn("belum lulus Test JVM pada perangkat", backend)
        self.assertIn("jliLaunchExportVerified", backend)

    def test_native_renderer_selection_is_strict_and_shared_by_both_hosts(self):
        header = (ROOT / "app/src/main/cpp/axis_renderer_selection.h").read_text()
        embedded = (ROOT / "app/src/main/cpp/axis_embedded_jvm.cpp").read_text()
        child = (ROOT / "app/src/main/cpp/axis_process_host.cpp").read_text()
        native_test = (ROOT / "tests/axis_renderer_selection_test.cpp").read_text()
        self.assertIn('requested == "auto"', header)
        self.assertIn('requested == "mobileglues"', header)
        self.assertIn('requested == "gl4es"', header)
        self.assertIn('return {};', header)
        self.assertIn('axis::resolveRenderer(requestedRenderer, nativePath)', embedded)
        self.assertIn('axis::resolveRenderer(requestedRenderer, nativePath)', child)
        self.assertIn('return -ENODEV;', child)
        self.assertIn('resolveRenderer("zink", root).empty()', native_test)
        self.assertIn('resolveRenderer("auto", root) == "mobileglues"', native_test)

    def test_renderer_preference_is_gated_by_real_arm64_game_host_libraries(self):
        backend = (ROOT / "app/src/main/java/com/imzyyaxis/launcher/AxisBackend.java").read_text()
        self.assertIn('hasMinecraftNativeHostBridge()', backend)
        self.assertIn('"libaxisengine.so"', backend)
        self.assertIn('"libpojavexec.so"', backend)
        self.assertIn('"libopenal.so"', backend)
        self.assertIn('ENGINE_PATH_CONFIGURED_DEVICE_GAMEPLAY_NOT_VERIFIED', backend)

if __name__ == "__main__":
    unittest.main(verbosity=2)
