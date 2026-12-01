"""Regression tests for first-party-only source formatting checks."""

from __future__ import annotations

import importlib.util
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SPEC = importlib.util.spec_from_file_location("clean_format", ROOT / "scripts/clean_format.py")
assert SPEC is not None and SPEC.loader is not None
MODULE = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(MODULE)

class CleanFormatTests(unittest.TestCase):
    def test_excludes_checked_out_third_party_sources_but_keeps_axis_sources(self) -> None:
        with tempfile.TemporaryDirectory(prefix="axis-format-test-") as temporary:
            root = Path(temporary)
            upstream = root / "third_party/lwjgl3-android/modules/samples/Upstream.java"
            project = root / "app/src/main/java/AxisSource.java"
            upstream.parent.mkdir(parents=True)
            project.parent.mkdir(parents=True)
            upstream.write_text("class Upstream {  \n\n\n}\n", encoding="utf-8")
            project.write_text("class AxisSource {}\n", encoding="utf-8")

            collected = MODULE.collect_files(root)

            self.assertEqual(collected, [project])
            self.assertNotIn(upstream, collected)

    def test_excludes_generated_upstream_license_text_but_keeps_axis_sources(self) -> None:
        with tempfile.TemporaryDirectory(prefix="axis-format-license-") as temporary:
            root = Path(temporary)
            upstream_license = (
                root / "app/src/main/assets/third_party_licenses/AMETHYST-ANDROID-LGPL-3.0.txt"
            )
            project_source = root / "app/src/main/assets/axis.js"
            upstream_license.parent.mkdir(parents=True)
            project_source.parent.mkdir(parents=True, exist_ok=True)
            upstream_license.write_text("Upstream license text  \n\n\n", encoding="utf-8")
            project_source.write_text("const axis = true;\n", encoding="utf-8")

            collected = MODULE.collect_files(root)

            self.assertEqual(collected, [project_source])
            self.assertNotIn(upstream_license, collected)

    def test_excludes_generic_vendor_tree(self) -> None:
        with tempfile.TemporaryDirectory(prefix="axis-format-vendor-") as temporary:
            root = Path(temporary)
            vendor = root / "vendor/library/LICENSE.txt"
            vendor.parent.mkdir(parents=True)
            vendor.write_text("vendor text  \n", encoding="utf-8")
            self.assertEqual(MODULE.collect_files(root), [])

if __name__ == "__main__":
    unittest.main()
