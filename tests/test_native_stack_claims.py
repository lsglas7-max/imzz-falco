import re
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]

class NativeStackClaimTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.backend = (ROOT / "app/src/main/java/com/imzyyaxis/launcher/AxisBackend.java").read_text(encoding="utf-8")
        cls.audit = (ROOT / "docs/NATIVE_INTEGRATION_AUDIT_V1_29.0.md").read_text(encoding="utf-8")
        cls.gradle = (ROOT / "app/build.gradle").read_text(encoding="utf-8")

    def test_game_lifecycle_is_not_claimed_integrated(self):
        self.assertEqual(self.backend.count('c.put("minecraftGameLifecycleIntegrated", false)'), 2)
        self.assertNotIn('c.put("minecraftGameLifecycleIntegrated", true)', self.backend)

    def test_mobileglues_and_gl4es_are_not_claimed_game_ready(self):
        for renderer in ("mobileglues", "gl4es", "angle"):
            start = self.backend.index(f'.put("id", "{renderer}")')
            end = self.backend.index('));', start)
            entry = self.backend[start:end]
            self.assertIn('.put("available", false)', entry)
            self.assertIn('.put("minecraftGameBridgeReady", false)', entry)

    def test_zink_and_virgl_are_fail_closed(self):
        for marker in (
            'if ("zink".equals(value)) {\n            return error(',
            'if ("virgl".equals(value)) {\n            return error(',
        ):
            self.assertIn(marker, self.backend)

    def test_graphics_preferences_are_labeled_saved_only(self):
        self.assertIn('"SAVED_ONLY;MINECRAFT_FRAME_LOOP_AND_FRAMEBUFFER_NOT_CONNECTED"', self.backend)
        self.assertIn("Preferensi grafis disimpan.", self.backend)

    def test_multiplayer_join_not_claimed(self):
        self.assertIn('c.put("multiplayerJoin", false)', self.backend)

    def test_audit_covers_all_eight_requested_groups(self):
        for marker in (
            "LWJGL 2 and LWJGL 3 Android ARM64/Bionic",
            "Real Android `libglfw.so`",
            "GL4ES",
            "MobileGlues",
            "Zink/Vulkan",
            "VirGL",
            "LWJGL OpenAL binding",
            "Replace Mojang desktop natives",
            "Attach touch overlay",
            "FPS pacing, VSync and render scale",
            "Join LAN and online multiplayer",
        ):
            self.assertIn(marker, self.audit)

    def test_release_version_is_bumped(self):
        version_code = re.search(r"\bversionCode\s+(\d+)", self.gradle)
        version_name = re.search(r"\bversionName\s+['\"]([^'\"]+)['\"]", self.gradle)
        self.assertIsNotNone(version_code)
        self.assertIsNotNone(version_name)
        self.assertEqual(version_code.group(1), "34")
        self.assertEqual(version_name.group(1), "1.32.0-android-game-engine")

    def test_input_status_distinguishes_queue_from_child_runtime_ipc(self):
        native_engine = (ROOT / "app/src/main/cpp/axisengine.cpp").read_text(encoding="utf-8")
        native_ipc = (ROOT / "app/src/main/cpp/axis_input_ipc.cpp").read_text(encoding="utf-8")
        smoke = (ROOT / "tests/AxisNativeEngineJniSmokeTest.java").read_text(encoding="utf-8")
        self.assertIn('inputIpcListening', native_engine)
        self.assertIn('childIpcConnected', native_engine)
        self.assertIn('const bool inputConnected = attached && childConnected;', native_engine)
        self.assertIn('axisengine_input_ipc_is_connected()', native_ipc)
        self.assertIn('childIpcConnected', smoke)
        self.assertIn('gameInputConnected', smoke)

    def test_workflow_rejects_duplicate_yaml_keys(self):
        workflow = (ROOT / ".github/workflows/android.yml").read_text(encoding="utf-8")
        self.assertIn("python3 scripts/verify_workflow_yaml.py .github/workflows/android.yml", workflow)
        self.assertIn("verify_workflow_yaml.py", workflow)
        gradle_toolchain_step = workflow.split("- name: Verify pinned Gradle toolchain", 1)[1].split("- name:", 1)[0]
        self.assertEqual(gradle_toolchain_step.count("shell:"), 1)

    def test_ci_sdk_setup_and_failure_diagnostics_are_fail_closed(self):
        workflow = (ROOT / ".github/workflows/android.yml").read_text(encoding="utf-8")
        self.assertIn("packages: 'platforms;android-35 build-tools;36.0.0 ndk;28.2.13676358 cmake;3.22.1'", workflow)
        self.assertNotIn("sdkmanager --licenses", workflow)
        self.assertIn('tee "$RUNNER_TEMP/axis-gradle-build.log"', workflow)
        self.assertIn("Upload Gradle diagnostics even when a build step fails", workflow)
        self.assertIn("if: always()", workflow)
        provenance_step = workflow.split("- name: Generate APK and native SHA-256 provenance", 1)[1]
        self.assertIn('GL4ES_REVISION=$(find app/.cxx -name axis-gl4es-source-revision.txt', provenance_step)
        self.assertIn('MOBILEGLUES_REVISION=$(find app/.cxx -name axis-mobileglues-source-revision.txt', provenance_step)

if __name__ == "__main__":
    unittest.main()
