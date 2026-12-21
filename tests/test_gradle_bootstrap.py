"""Regression tests for the locked Gradle bootstrap scripts."""

from __future__ import annotations

import importlib.util
import shutil
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SPEC = importlib.util.spec_from_file_location("verify_gradle_bootstrap", ROOT / "scripts/verify_gradle_bootstrap.py")
assert SPEC is not None and SPEC.loader is not None
MODULE = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(MODULE)

class GradleBootstrapTests(unittest.TestCase):
    def copy_build_inputs(self, destination: Path) -> None:
        for relative in (
            "gradle/wrapper/gradle-wrapper.properties",
            "gradlew",
            "gradlew.bat",
            "build.gradle",
            "app/build.gradle",
            ".github/workflows/android.yml",
        ):
            target = destination / relative
            target.parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(ROOT / relative, target)

    def test_current_bootstraps_match_official_distribution_pin(self) -> None:
        version, agp, checksum = MODULE.validate_project(ROOT)
        self.assertEqual(version, "9.9.3")
        self.assertEqual(agp, "9.5.0")
        self.assertEqual(checksum, "4f2135b741f272acc88c168a52202a0a63fceee0cd61ee753da79694cd2b1e4b")

    def test_rejects_windows_version_drift(self) -> None:
        with tempfile.TemporaryDirectory(prefix="axis-gradle-test-") as temp:
            root = Path(temp)
            self.copy_build_inputs(root)
            windows = root / "gradlew.bat"
            content = windows.read_text(encoding="utf-8").replace("GRADLE_VERSION=9.9.3", "GRADLE_VERSION=9.9.2", 1)
            windows.write_text(content, encoding="utf-8")
            with self.assertRaisesRegex(ValueError, "Windows Gradle bootstrap"):
                MODULE.validate_project(root)

    def test_rejects_distribution_checksum_drift(self) -> None:
        with tempfile.TemporaryDirectory(prefix="axis-gradle-test-") as temp:
            root = Path(temp)
            self.copy_build_inputs(root)
            properties = root / "gradle/wrapper/gradle-wrapper.properties"
            content = properties.read_text(encoding="utf-8").replace(
                "4f2135b741f272acc88c168a52202a0a63fceee0cd61ee753da79694cd2b1e4b",
                "0" * 64,
                1,
            )
            properties.write_text(content, encoding="utf-8")
            with self.assertRaisesRegex(ValueError, "Unix Gradle bootstrap"):
                MODULE.validate_project(root)

    def test_rejects_gradle_below_agp_compatibility_floor(self) -> None:
        with tempfile.TemporaryDirectory(prefix="axis-gradle-test-") as temp:
            root = Path(temp)
            self.copy_build_inputs(root)
            properties = root / "gradle/wrapper/gradle-wrapper.properties"
            content = properties.read_text(encoding="utf-8").replace("gradle-9.9.3-bin.zip", "gradle-9.5.0-bin.zip", 1)
            properties.write_text(content, encoding="utf-8")
            unix = root / "gradlew"
            content = unix.read_text(encoding="utf-8").replace('GRADLE_VERSION="9.9.3"', 'GRADLE_VERSION="9.5.0"', 1)
            unix.write_text(content, encoding="utf-8")
            windows = root / "gradlew.bat"
            content = windows.read_text(encoding="utf-8").replace("GRADLE_VERSION=9.9.3", "GRADLE_VERSION=9.5.0", 1)
            windows.write_text(content, encoding="utf-8")
            with self.assertRaisesRegex(ValueError, "below the AGP"):
                MODULE.validate_project(root)

if __name__ == "__main__":
    unittest.main()
