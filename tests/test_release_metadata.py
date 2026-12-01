from __future__ import annotations

import sys
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "scripts"))
from verify_release_metadata import collect_errors  # noqa: E402

class ReleaseMetadataTests(unittest.TestCase):
    def test_current_release_metadata_is_synchronized(self):
        self.assertEqual(collect_errors(ROOT), [])

    def test_stale_desktop_module_version_is_rejected(self):
        import tempfile
        import shutil

        with tempfile.TemporaryDirectory() as temporary:
            target = Path(temporary)
            for relative in (
                "app/build.gradle",
                "axis-runtime-bridge/build.gradle",
                "axis-desktop/build.gradle",
                "native-stack/STACK_LOCK.json",
                ".github/workflows/android.yml",
                "app/src/main/assets/index.html",
                "app/src/main/java/com/imzyyaxis/launcher/RuntimeArchiveManager.java",
                "README.md",
                "docs/FEATURE_MATRIX.md",
            ):
                destination = target / relative
                destination.parent.mkdir(parents=True, exist_ok=True)
                shutil.copy2(ROOT / relative, destination)
            desktop = target / "axis-desktop/build.gradle"
            desktop.write_text(desktop.read_text(encoding="utf-8").replace("1.36.0", "1.35.1"), encoding="utf-8")
            errors = collect_errors(target)
            self.assertTrue(any("axis-desktop/build.gradle" in error for error in errors))

    def test_stale_apk_artifact_label_is_rejected(self):
        import tempfile
        import shutil

        with tempfile.TemporaryDirectory() as temporary:
            target = Path(temporary)
            for relative in (
                "app/build.gradle",
                "axis-runtime-bridge/build.gradle",
                "axis-desktop/build.gradle",
                "native-stack/STACK_LOCK.json",
                ".github/workflows/android.yml",
                "app/src/main/assets/index.html",
                "app/src/main/java/com/imzyyaxis/launcher/RuntimeArchiveManager.java",
                "README.md",
                "docs/FEATURE_MATRIX.md",
            ):
                destination = target / relative
                destination.parent.mkdir(parents=True, exist_ok=True)
                shutil.copy2(ROOT / relative, destination)
            workflow = target / ".github/workflows/android.yml"
            workflow.write_text(workflow.read_text(encoding="utf-8").replace(
                "IMZYY-AXIS-LAUNCHER-LITE-v1.36.0-debug-APK",
                "IMZYY-AXIS-LAUNCHER-LITE-v1.35.1-debug-APK"), encoding="utf-8")
            errors = collect_errors(target)
            self.assertTrue(any("debug-APK" in error for error in errors))

if __name__ == "__main__":
    unittest.main()
