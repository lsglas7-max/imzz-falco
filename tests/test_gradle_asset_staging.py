from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[1]

class GradleAssetStagingTests(unittest.TestCase):
    def test_bridge_jar_uses_standard_sync_task_and_generated_assets_directory(self):
        gradle = (ROOT / "app/build.gradle").read_text(encoding="utf-8")
        self.assertIn("layout.buildDirectory.dir('generated/axis-runtime-assets')", gradle)
        self.assertIn("android.sourceSets.main.assets.srcDir(axisRuntimeAssetsDir)", gradle)
        self.assertIn("tasks.register('prepareAxisRuntimeBridgeAssets', Sync)", gradle)
        self.assertIn("dependsOn ':axis-runtime-bridge:jar'", gradle)
        self.assertIn("rename { 'axis-runtime-bridge.jar' }", gradle)
        self.assertIn("candidate.dependsOn(prepareAxisRuntimeBridgeAssets)", gradle)

    def test_obsolete_custom_variant_task_is_not_used(self):
        gradle = (ROOT / "app/build.gradle").read_text(encoding="utf-8")
        self.assertNotIn("PrepareAxisRuntimeBridgeAssets", gradle)
        self.assertNotIn("androidComponents {", gradle)
        self.assertNotIn("addGeneratedSourceDirectory", gradle)

if __name__ == "__main__":
    unittest.main()
