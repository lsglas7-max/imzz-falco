from pathlib import Path
import json
import re
import unittest

ROOT = Path(__file__).resolve().parents[1]

class ReleaseHardeningTests(unittest.TestCase):
    def read(self, relative):
        return (ROOT / relative).read_text(encoding="utf-8")

    def test_only_connected_android_minecraft_renderers_are_selectable(self):
        html = self.read("app/src/main/assets/index.html")
        options = re.search(r'<select id="renderer-choice"[^>]*>(.*?)</select>', html, re.S)
        self.assertIsNotNone(options)
        values = re.findall(r'<option value="([^"]+)"', options.group(1))
        self.assertEqual(values, ["auto", "mobileglues", "gl4es"])
        backend = self.read("app/src/main/java/com/imzyyaxis/launcher/AxisBackend.java")
        self.assertIn('value.matches("auto|mobileglues|gl4es")', backend)
        spec = self.read("app/src/main/java/com/imzyyaxis/launcher/MinecraftLaunchSpecBuilder.java")
        self.assertIn('cleanRenderer.matches("auto|mobileglues|gl4es")', spec)

    def test_lwjgl2_and_non_pinned_glfw_backends_are_blocked_before_launch(self):
        backend = self.read("app/src/main/java/com/imzyyaxis/launcher/AxisBackend.java")
        self.assertIn("lwjglMajor != 3", backend)
        self.assertIn('"3.3.3".equals(lwjglVersion)', backend)
        self.assertIn("Android LWJGL 2 bindings/native modules are not integrated", backend)
        self.assertIn("An exact matching Android backend is required before launch", backend)

    def test_launch_status_does_not_claim_world_or_mod_success(self):
        bootstrap = self.read("axis-runtime-bridge/src/main/java/com/imzyyaxis/runtime/AxisGameBootstrap.java")
        host = self.read("app/src/main/java/com/imzyyaxis/launcher/AxisEmbeddedGameHost.java")
        backend = self.read("app/src/main/java/com/imzyyaxis/launcher/AxisBackend.java")
        self.assertIn('"minecraft-main-invoked"', bootstrap)
        self.assertIn('"minecraft-main-invoked".equals(stage)', host)
        self.assertIn('started.put("worldRenderVerified", false)', backend)
        self.assertIn('started.put("modsVerified", false)', backend)
        self.assertIn('started.put("shaderCompileVerified", false)', backend)
        self.assertIn('started.put("frameTimeVerified", false)', backend)
        js = self.read("app/src/main/assets/axis.js")
        self.assertIn("result.stage === 'minecraft-main-invoked'", js)

    def test_render_scale_is_not_advertised_as_active_framebuffer_scaling(self):
        html = self.read("app/src/main/assets/index.html")
        self.assertIn("Render scale (saved preference only)", html)
        self.assertIn("belum mengubah framebuffer Minecraft", html)

    def test_release_metadata_is_consistent(self):
        gradle = self.read("app/build.gradle")
        stack = json.loads(self.read("native-stack/STACK_LOCK.json"))
        self.assertRegex(gradle, r"versionCode\s+52")
        self.assertIn("1.40.0-bedrock-hub-landscape", gradle)
        self.assertEqual(stack["versionCode"], 52)
        self.assertEqual(stack["projectVersion"], "1.40.0-bedrock-hub-landscape")

if __name__ == "__main__":
    unittest.main()
