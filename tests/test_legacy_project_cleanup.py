from __future__ import annotations

import tempfile
import unittest
from pathlib import Path

from scripts.clean_legacy_gameturbo import clean_legacy_paths

class LegacyProjectCleanupTests(unittest.TestCase):
    def make_axis_workspace(self, root: Path) -> None:
        app_dir = root / "app"
        app_dir.mkdir(parents=True)
        (app_dir / "build.gradle").write_text(
            "android { defaultConfig { applicationId 'com.imzyyaxis.launcher' } }\n",
            encoding="utf-8",
        )
        (app_dir / "src/main").mkdir(parents=True)
        (app_dir / "src/main/AndroidManifest.xml").write_text(
            '<manifest><application android:label="IMZYY AXIS LAUNCHER LITE" /></manifest>\n',
            encoding="utf-8",
        )

    def test_removes_only_allow_listed_legacy_paths(self) -> None:
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            self.make_axis_workspace(root)
            old_package = root / "app/src/main/java/com/imzyyknox/gameturbo"
            old_package.mkdir(parents=True)
            (old_package / "FloatingService.java").write_text("legacy", encoding="utf-8")
            unrelated = root / "app/src/main/java/com/example/Keep.java"
            unrelated.parent.mkdir(parents=True)
            unrelated.write_text("keep", encoding="utf-8")
            for relative in (
                "RECOVERY-V10-CHANGELOG.md",
                "scripts/prepare-imzyy.py",
                "scripts/test-integration.py",
            ):
                path = root / relative
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_text("legacy", encoding="utf-8")

            self.assertEqual(clean_legacy_paths(root, apply=False), 1)
            self.assertEqual(clean_legacy_paths(root, apply=True), 0)
            self.assertFalse(old_package.exists())
            self.assertFalse((root / "RECOVERY-V10-CHANGELOG.md").exists())
            self.assertFalse((root / "scripts/prepare-imzyy.py").exists())
            self.assertFalse((root / "scripts/test-integration.py").exists())
            self.assertEqual(unrelated.read_text(encoding="utf-8"), "keep")

    def test_refuses_non_axis_workspace_without_deleting_files(self) -> None:
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            self.make_axis_workspace(root)
            gradle_file = root / "app/build.gradle"
            gradle_file.write_text("android { defaultConfig { applicationId 'com.example.other' } }\n", encoding="utf-8")
            stale = root / "RECOVERY-V10-CHANGELOG.md"
            stale.write_text("legacy", encoding="utf-8")

            with self.assertRaises(RuntimeError):
                clean_legacy_paths(root, apply=True)
            self.assertTrue(stale.exists())

if __name__ == "__main__":
    unittest.main()
