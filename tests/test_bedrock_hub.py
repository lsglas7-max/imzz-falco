from pathlib import Path
import json
import re
import unittest

ROOT = Path(__file__).resolve().parents[1]

class BedrockHubReleaseTests(unittest.TestCase):
    def read(self, relative):
        return (ROOT / relative).read_text(encoding="utf-8")

    def test_landscape_orientation_is_applied_to_launcher_and_game_surface(self):
        manifest = self.read("app/src/main/AndroidManifest.xml")
        self.assertIn('android:name=".MainActivity"', manifest)
        self.assertIn('android:name=".AxisGameSurfaceActivity"', manifest)
        self.assertGreaterEqual(manifest.count('android:screenOrientation="sensorLandscape"'), 2)

    def test_bedrock_package_visibility_and_scoped_export_provider(self):
        manifest = self.read("app/src/main/AndroidManifest.xml")
        self.assertIn('android:name="com.mojang.minecraftpe"', manifest)
        self.assertIn('android:name="com.mojang.minecraftpe.preview"', manifest)
        self.assertIn('android:exported="false"', manifest)
        provider = self.read("app/src/main/java/com/imzyyaxis/launcher/AxisBedrockFileProvider.java")
        self.assertIn('"r".equals(mode)', provider)
        self.assertIn('getCanonicalFile()', provider)
        self.assertIn('bedrock-export', provider)

    def test_zip_to_mcpack_staging_is_unique_bounded_and_cleans_partial_files(self):
        manager = self.read("app/src/main/java/com/imzyyaxis/launcher/BedrockContentManager.java")
        method = manager.split("private static Uri copyZipAsMcpack", 1)[1].split("private static String findInstalledMinecraft", 1)[0]
        self.assertIn("openInputStream(uri)", method)
        self.assertIn("if (source == null)", method)
        self.assertIn('File.createTempFile(safe + "-", ".mcpack", directory)', method)
        self.assertIn("512L * 1024L * 1024L", method)
        self.assertIn("if (!complete && target.exists() && !target.delete())", method)
        self.assertIn("target.deleteOnExit()", method)
        self.assertIn("if (target.exists() && !target.delete())", method)

    def test_bedrock_handoff_is_explicitly_to_official_separate_app(self):
        manager = self.read("app/src/main/java/com/imzyyaxis/launcher/BedrockContentManager.java")
        self.assertIn('PACKAGE_STABLE = "com.mojang.minecraftpe"', manager)
        self.assertIn('Intent.ACTION_VIEW', manager)
        self.assertIn('intent.setPackage(packageName)', manager)
        self.assertIn('OFFICIAL_APP_HANDOFF', manager)
        self.assertIn('"imported", false', manager)
        ui = self.read("app/src/main/assets/index.html")
        self.assertIn('Minecraft Bedrock resmi tetap berjalan di proses aplikasinya sendiri', ui)

    def test_imports_cover_bedrock_pack_addon_world_and_template_extensions(self):
        validator = self.read("app/src/main/java/com/imzyyaxis/launcher/BedrockPackValidator.java")
        for extension in (".mcpack", ".mcaddon", ".mcworld", ".mctemplate"):
            self.assertIn(extension, validator)
        self.assertIn('normalized.equals("level.dat")', validator)
        self.assertIn('normalized.startsWith("db/")', validator)
        self.assertIn('hasTraversal(name)', validator)
        self.assertIn('hasValidUuidField(module)', validator)
        self.assertIn('hasVersionField(module)', validator)
        self.assertIn('validate(nestedInput, nestedName, temporaryDirectory)', validator)
        self.assertIn('MAX_NESTED_ARCHIVE_BYTES', validator)

    def test_twelve_quick_actions_are_present_and_mayfly_is_education_only(self):
        generator = self.read("app/src/main/java/com/imzyyaxis/launcher/BedrockQuickActionsPackGenerator.java")
        self.assertEqual(generator.count('new Action('), 12)
        self.assertIn('mayfly (Education)', generator)
        self.assertIn('Education feature', generator)
        self.assertIn('functions/axis/', generator)
        ui = self.read("app/src/main/assets/index.html")
        self.assertIn('12 QUICK ACTIONS', ui)
        self.assertIn('Mayfly (Education)', ui)
        self.assertIn('bukan free-look analog', ui)
        self.assertIn('free-look analog', ui.lower())

    def test_shader_template_is_pbr_capable_but_does_not_claim_glsl_translation(self):
        converter = self.read("app/src/main/java/com/imzyyaxis/launcher/BedrockShaderTemplateConverter.java")
        self.assertIn('capabilities', converter)
        self.assertIn('pbr', converter)
        self.assertIn('1, 21, 120', converter)
        self.assertIn('axis_pbr_sample.texture_set.json', converter)
        self.assertIn('axis_pbr_sample_mer.png', converter)
        self.assertIn('GLSL', converter)
        self.assertIn('NOT converted', converter)
        ui = self.read("app/src/main/assets/index.html")
        self.assertIn('Program GLSL Java', ui)
        self.assertIn('tidak dapat dijalankan langsung', ui)
        self.assertIn("isValidImage(lower, imageBytes)", converter)
        self.assertIn("readUnsignedInt(data, 16)", converter)
        self.assertIn("imageType == 2 || imageType == 3 || imageType == 10 || imageType == 11", converter)

    def test_bedrock_game_fps_is_not_faked_from_display_refresh(self):
        manager = self.read("app/src/main/java/com/imzyyaxis/launcher/BedrockContentManager.java")
        self.assertIn('bedrockFpsAvailable", false', manager)
        self.assertIn('displayRefreshHz', manager)
        self.assertIn('bukan FPS game', manager)
        ui = self.read("app/src/main/assets/index.html")
        self.assertIn('Refresh rate layar, bukan FPS game', ui)
        self.assertIn('FPS proses Bedrock tidak tersedia', ui)

    def test_bedrock_actions_are_clipboard_commands_not_cross_process_input_injection(self):
        js = self.read("app/src/main/assets/axis.js")
        self.assertIn("call('copyText', '/' + command)", js)
        ui = self.read("app/src/main/assets/index.html")
        self.assertIn('COPY FUNCTION TO CHAT', ui)
        self.assertIn('NO FAKE INPUT', ui)

    def test_release_version_consistent(self):
        gradle = self.read("app/build.gradle")
        workflow = self.read(".github/workflows/android.yml")
        stack = json.loads(self.read("native-stack/STACK_LOCK.json"))
        self.assertIn("versionCode 52", gradle)
        self.assertIn("1.40.0-bedrock-hub-landscape", gradle)
        self.assertIn("v1.40.0", workflow)
        self.assertIn("versionCode='52'", workflow)
        self.assertEqual(stack["versionCode"], 52)

if __name__ == "__main__":
    unittest.main()
