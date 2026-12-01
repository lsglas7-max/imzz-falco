from __future__ import annotations

import sys
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "scripts"))
from verify_axis_game_bridge import collect_errors  # noqa: E402

class AxisGameBridgeContractTests(unittest.TestCase):
    def test_axis_owned_runtime_and_selective_amethyst_bridge_contract(self):
        self.assertEqual(collect_errors(ROOT), [])

    def test_bridge_uses_pinned_amethyst_source_and_separate_core_jar(self):
        importer = (ROOT / "scripts/import_amethyst_glfw_bridge.py").read_text(encoding="utf-8")
        builder = (ROOT / "app/src/main/java/com/imzyyaxis/launcher/MinecraftLaunchSpecBuilder.java").read_text(encoding="utf-8")
        self.assertIn('"AngelAuraMC/Amethyst-Android"', importer)
        jre_utils = (ROOT / "app/src/main/java/net/kdt/pojavlaunch/utils/JREUtils.java").read_text(encoding="utf-8")
        self.assertIn("setupBridgeWindow(Object surface)", jre_utils)
        self.assertNotIn("setupBridgeWindow(Surface surface)", jre_utils)
        self.assertIn('"org/lwjgl/system/MemoryUtil.class"', importer)
        selector = builder.split("private static boolean isReplacedLwjglApiArtifact", 1)[1].split("static Set<String> requiredLwjglModules", 1)[0]
        self.assertIn('"lwjgl-glfw".equals(artifact)', selector)
        self.assertIn('"lwjgl-opengl".equals(artifact)', selector)
        self.assertNotIn('"lwjgl".equals(artifact)', selector)

if __name__ == "__main__":
    unittest.main(verbosity=2)
