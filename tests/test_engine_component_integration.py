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

    def test_pojav_engine_surface_host_owns_native_window_and_bridge_lifecycle(self):
        host = (ROOT / "app/src/main/java/com/imzyyaxis/launcher/AxisPojavEngineHost.java").read_text()
        activity = (ROOT / "app/src/main/java/com/imzyyaxis/launcher/AxisGameSurfaceActivity.java").read_text()
        for marker in (
            "setNativeSurface(surface)",
            "setLinkerSearchPath(linkerSearchPath)",
            "ensureBridgeLoaded()",
            "setupBridgeWindow(surface)",
            "sendWindowSize(width, height)",
            "rebindSurface(Surface newSurface",
            "onSurfaceDestroyed()",
            "releaseModifiers()",
            "unbindActivity(activity)",
        ):
            self.assertIn(marker, host)
        self.assertIn("initializePojavEngineOnMainThread(surface,", activity)
        self.assertIn("Looper.getMainLooper()", activity)
        self.assertIn("completed.await(15, TimeUnit.SECONDS)", activity)
        self.assertIn("pojavEngineHost.rebindSurface(surface, width, height)", activity)
        self.assertIn("pojavEngineHost.onSurfaceDestroyed()", activity)

    def test_engine_adapter_keeps_axIs_launcher_ui_outside_upstream_core(self):
        host = ROOT / "app/src/main/java/com/imzyyaxis/launcher/AxisPojavEngineHost.java"
        self.assertTrue(host.is_file())
        source = host.read_text()
        self.assertNotIn("MainActivity", source)
        self.assertNotIn("Compose", source)
        self.assertNotIn("LauncherPreferences", source)
        workflow = (ROOT / ".github/workflows/android.yml").read_text()
        self.assertIn("tests/AxisPojavEngineHostTest.java", workflow)
        self.assertIn("com.imzyyaxis.launcher.AxisPojavEngineHostTest", workflow)

    def test_does_not_claim_zink_or_minecraft_window_complete(self):
        audit = (ROOT / "docs/NATIVE_INTEGRATION_AUDIT_V1_29.0.md").read_text()
        self.assertIn("It does not build Mesa, Gallium, Zink", audit)
        self.assertIn("Not connected to the separately", audit)
        self.assertIn("VirGL", audit)

    def test_native_audit_requires_new_shared_libraries(self):
        audit_module = (ROOT / "scripts/audit_android_native_stack.py").read_text()
        for library in ("libglfw.so", "libmojoexec.so", "liblinkerhook.so", "libfopenhook.so"):
            self.assertIn(library, audit_module)

if __name__ == "__main__":
    unittest.main(verbosity=2)
