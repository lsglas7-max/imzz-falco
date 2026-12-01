from __future__ import annotations

import importlib.util
import json
import struct
import tempfile
import unittest
import zipfile
from pathlib import Path
from types import SimpleNamespace
from unittest.mock import patch

ROOT = Path(__file__).resolve().parents[1]
SPEC = importlib.util.spec_from_file_location("axis_amethyst_packager", ROOT / "scripts/package_amethyst_android_backend.py")
PACKAGER = importlib.util.module_from_spec(SPEC)
assert SPEC and SPEC.loader
SPEC.loader.exec_module(PACKAGER)

def fake_arm64_elf(path: Path) -> None:
    header = bytearray(64)
    header[:4] = b"\x7fELF"
    header[4:6] = b"\x02\x01"
    struct.pack_into("<HH", header, 16, 3, 183)
    path.write_bytes(header + b"AXIS_TEST_ELF_BODY" * 512)

class AmethystBackendPackagerTest(unittest.TestCase):
    def setUp(self) -> None:
        self.temp = tempfile.TemporaryDirectory()
        self.root = Path(self.temp.name)
        self.upstream = self.root / "upstream"
        self.project = self.root / "axis"
        jar_path = self.upstream / "app_pojavlauncher/src/main/assets/components/lwjgl3/3.3.3/lwjgl-3.3.3-merged-modules.jar"
        jar_path.parent.mkdir(parents=True)
        with zipfile.ZipFile(jar_path, "w") as jar:
            jar.writestr("org/lwjgl/glfw/GLFW.class", b"fake-class")
            jar.writestr("org/lwjgl/glfw/CallbackBridge.class", b"fake-class")
        self.native = self.upstream / "app_pojavlauncher/build/intermediates/merged_native_libs/debug/mergeDebugNativeLibs/out/lib/arm64-v8a"
        self.native.mkdir(parents=True)
        for name in PACKAGER.REQUIRED_NATIVE:
            fake_arm64_elf(self.native / name)
        (self.upstream / "LICENSE").write_text("GNU LESSER GENERAL PUBLIC LICENSE\n" + ("license text " * 300), encoding="utf-8")
        (self.project / "app/src/main").mkdir(parents=True)

    def tearDown(self) -> None:
        self.temp.cleanup()

    def _run_package(self):
        fake_run = SimpleNamespace(stdout=PACKAGER.PINNED_REVISION + "\n")
        with patch.object(PACKAGER.subprocess, "run", return_value=fake_run):
            return PACKAGER.package(self.upstream, self.project)

    def test_packages_only_stub_and_required_arm64_native_files_with_hashes(self):
        manifest = self._run_package()
        self.assertEqual(manifest["abi"], "arm64-v8a")
        self.assertEqual(manifest["lwjglVersion"], "3.3.3")
        jar = self.project / "app/src/main/assets/runtime/axis-amethyst/lwjgl/3.3.3/lwjgl-3.3.3-merged-modules.jar"
        self.assertTrue(jar.is_file())
        self.assertEqual(manifest["glfwStubJar"]["sha256"], PACKAGER.sha256(jar))
        for name in PACKAGER.REQUIRED_NATIVE:
            target = self.project / "app/src/main/jniLibs/arm64-v8a" / name
            self.assertTrue(target.is_file())
            self.assertEqual(PACKAGER.sha256(target), next(row["sha256"] for row in manifest["nativeLibraries"] if row["file"] == name))
        self.assertTrue((self.project / "app/src/main/assets/third_party_licenses/AMETHYST-LGPL-3.0.txt").is_file())

    def test_never_packages_libraries_that_axis_cmake_already_builds(self):
        # Regression: AGP mergeDebugNativeLibs failed with 2 files for lib/arm64-v8a/liblinkerhook.so
        for name in sorted(PACKAGER.CMAKE_OWNED_NATIVE):
            fake_arm64_elf(self.native / name)
        manifest = self._run_package()
        jni = self.project / "app/src/main/jniLibs/arm64-v8a"
        for name in PACKAGER.CMAKE_OWNED_NATIVE:
            self.assertFalse((jni / name).exists(), name)
        self.assertFalse(PACKAGER.CMAKE_OWNED_NATIVE.intersection(PACKAGER.REQUIRED_NATIVE))
        packaged = {row["file"] for row in manifest["nativeLibraries"]}
        self.assertFalse(PACKAGER.CMAKE_OWNED_NATIVE.intersection(packaged))
        self.assertTrue(set(PACKAGER.REQUIRED_NATIVE).issubset(packaged))

    def test_pin_is_a_full_immutable_commit_sha(self):
        self.assertRegex(PACKAGER.PINNED_REVISION, r"^[0-9a-f]{40}$")
        workflow = (ROOT / ".github/workflows/android.yml").read_text(encoding="utf-8")
        self.assertIn(f"ref: {PACKAGER.PINNED_REVISION}", workflow)
        self.assertIn("submodules: false", workflow)
        self.assertIn("git submodule update --init --recursive --jobs 4", workflow)
        self.assertNotIn("ref: 9423d60", workflow)

    def test_rejects_unpinned_upstream_revision(self):
        fake_run = SimpleNamespace(stdout="deadbeef" + "0" * 32)
        with patch.object(PACKAGER.subprocess, "run", return_value=fake_run):
            with self.assertRaisesRegex(RuntimeError, "Unexpected Amethyst revision"):
                PACKAGER.package(self.upstream, self.project)

    def test_rejects_non_arm64_native_library(self):
        (self.native / "libbytehook.so").write_bytes(b"not an ELF")
        with self.assertRaisesRegex(RuntimeError, "not an ARM64 ELF"):
            self._run_package()

    def test_rejects_stub_without_required_glfw_classes(self):
        jar_path = self.upstream / "app_pojavlauncher/src/main/assets/components/lwjgl3/3.3.3/lwjgl-3.3.3-merged-modules.jar"
        with zipfile.ZipFile(jar_path, "w") as jar:
            jar.writestr("org/lwjgl/glfw/GLFW.class", b"fake-class")
        with self.assertRaisesRegex(RuntimeError, "missing classes"):
            self._run_package()

if __name__ == "__main__":
    unittest.main()
