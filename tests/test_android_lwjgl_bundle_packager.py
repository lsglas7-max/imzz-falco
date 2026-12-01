from __future__ import annotations

import hashlib
import json
import struct
import subprocess
import sys
import tempfile
import unittest
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SCRIPT = ROOT / "scripts" / "package_android_lwjgl_bundle.py"

def fake_arm64_shared_object() -> bytes:
    header = bytearray(128)
    header[0:4] = b"\x7fELF"
    header[4] = 2  # ELFCLASS64
    header[5] = 1  # little endian
    struct.pack_into("<HH", header, 16, 3, 183)  # ET_DYN, EM_AARCH64
    return bytes(header)

class AndroidLwjglBundlePackagerTests(unittest.TestCase):
    def setUp(self) -> None:
        self.temp = tempfile.TemporaryDirectory()
        self.root = Path(self.temp.name)
        self.libs = {}
        for module, name in (
            ("core", "liblwjgl.so"),
            ("glfw", "liblwjgl_glfw.so"),
            ("opengl", "liblwjgl_opengl.so"),
            ("jemalloc", "liblwjgl_jemalloc.so"),
        ):
            path = self.root / name
            path.write_bytes(fake_arm64_shared_object())
            self.libs[module] = path
        self.dependencies = {}
        for name in ("libfreetype.so", "libshaderc.so"):
            path = self.root / name
            path.write_bytes(fake_arm64_shared_object())
            self.dependencies[name] = path

    def tearDown(self) -> None:
        self.temp.cleanup()

    def command(self, output: Path, extra: list[str] | None = None) -> list[str]:
        command = [
            sys.executable, str(SCRIPT),
            "--output", str(output),
            "--lwjgl-major", "3",
            "--lwjgl-version", "3.3.3",
            "--min-android-api", "26",
        ]
        for module, path in self.libs.items():
            command += ["--library", f"{module}={path}"]
        for path in self.dependencies.values():
            command += ["--dependency", str(path)]
        if extra:
            command += extra
        return command

    def test_packages_valid_manifest_and_hashes(self) -> None:
        output = self.root / "native-bundle.zip"
        result = subprocess.run(self.command(output), text=True, capture_output=True)
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertTrue(output.is_file())
        with zipfile.ZipFile(output) as archive:
            self.assertIsNone(archive.testzip())
            manifest = json.loads(archive.read("axis-lwjgl-android.json"))
            self.assertEqual(manifest["format"], "AXIS_ANDROID_LWJGL_NATIVE_BUNDLE")
            self.assertEqual(manifest["abi"], "arm64-v8a")
            self.assertEqual(set(manifest["modules"]), {"core", "glfw", "opengl", "jemalloc"})
            self.assertEqual({item["name"] for item in manifest["platformLibraries"]},
                             {"libfreetype.so", "libshaderc.so"})
            for item in manifest["libraries"]:
                content = archive.read(item["path"])
                self.assertEqual(len(content), item["size"])
                self.assertEqual(hashlib.sha256(content).hexdigest(), item["sha256"])

    def test_packages_platform_glfw_dependency_separately(self) -> None:
        dependency = self.root / "libglfw.so"
        dependency.write_bytes(fake_arm64_shared_object())
        output = self.root / "bundle-with-platform-glfw.zip"
        result = subprocess.run(
            self.command(output, ["--dependency", str(dependency)]),
            text=True,
            capture_output=True,
        )
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        with zipfile.ZipFile(output) as archive:
            manifest = json.loads(archive.read("axis-lwjgl-android.json"))
            platform = {item["name"]: item for item in manifest["platformLibraries"]}
            self.assertIn("libglfw.so", platform)
            item = platform["libglfw.so"]
            self.assertEqual(item["path"], "lib/arm64-v8a/libglfw.so")
            content = archive.read(item["path"])
            self.assertEqual(len(content), item["size"])
            self.assertEqual(hashlib.sha256(content).hexdigest(), item["sha256"])

    def test_rejects_platform_dependency_that_overrides_android_system_library(self) -> None:
        dependency = self.root / "libEGL.so"
        dependency.write_bytes(fake_arm64_shared_object())
        output = self.root / "system-override.zip"
        result = subprocess.run(
            self.command(output, ["--dependency", str(dependency)]),
            text=True,
            capture_output=True,
        )
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("Android system library", result.stderr + result.stdout)
        self.assertFalse(output.exists())

    def test_rejects_dependency_name_collision_with_lwjgl_module(self) -> None:
        dependency = self.root / "liblwjgl.so"
        dependency.write_bytes(fake_arm64_shared_object())
        output = self.root / "dependency-collision.zip"
        result = subprocess.run(
            self.command(output, ["--dependency", str(dependency)]),
            text=True,
            capture_output=True,
        )
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("bentrok", result.stderr + result.stdout)
        self.assertFalse(output.exists())

    def test_rejects_non_arm64_shared_object(self) -> None:
        path = self.libs["glfw"]
        content = bytearray(path.read_bytes())
        struct.pack_into("<H", content, 18, 62)  # EM_X86_64
        path.write_bytes(content)
        output = self.root / "invalid.zip"
        result = subprocess.run(self.command(output), text=True, capture_output=True)
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("AArch64", result.stderr + result.stdout)
        self.assertFalse(output.exists())

    def test_rejects_extra_module_with_wrong_lwjgl3_filename(self) -> None:
        extra = self.root / "libextra.so"
        extra.write_bytes(fake_arm64_shared_object())
        output = self.root / "wrong-extra-name.zip"
        result = subprocess.run(
            self.command(output, ["--library", f"extra={extra}"]),
            text=True,
            capture_output=True,
        )
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("liblwjgl_extra.so", result.stderr + result.stdout)
        self.assertFalse(output.exists())

    def test_rejects_wrong_lwjgl3_shared_object_name(self) -> None:
        path = self.libs["glfw"]
        replacement = self.root / "libglfw.so"
        path.rename(replacement)
        self.libs["glfw"] = replacement
        output = self.root / "wrong-name.zip"
        result = subprocess.run(self.command(output), text=True, capture_output=True)
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("liblwjgl_glfw.so", result.stderr + result.stdout)
        self.assertFalse(output.exists())

    def test_rejects_duplicate_module_role(self) -> None:
        output = self.root / "duplicate-module.zip"
        result = subprocess.run(
            self.command(output, ["--library", f"core={self.libs['core']}"]),
            text=True,
            capture_output=True,
        )
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("Module role diduplikasi", result.stderr + result.stdout)
        self.assertFalse(output.exists())

    def test_rejects_mismatched_lwjgl_major_and_version(self) -> None:
        output = self.root / "wrong-major.zip"
        command = self.command(output)
        command[command.index("3.3.3")] = "2.9.4"
        result = subprocess.run(command, text=True, capture_output=True)
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("major", result.stderr + result.stdout)
        self.assertFalse(output.exists())

    def test_openal_soft_is_not_a_lwjgl_native_module(self) -> None:
        openal = self.root / "liblwjgl_openal.so"
        openal.write_bytes(fake_arm64_shared_object())
        output = self.root / "wrong-openal-role.zip"
        result = subprocess.run(
            self.command(output, ["--library", f"openal={openal}"]),
            text=True,
            capture_output=True,
        )
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("OpenAL Soft", result.stderr + result.stdout)
        self.assertFalse(output.exists())

    def test_rejects_missing_required_opengl_module(self) -> None:
        self.libs.pop("opengl")
        output = self.root / "missing.zip"
        result = subprocess.run(self.command(output), text=True, capture_output=True)
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("opengl", result.stderr + result.stdout)
        self.assertFalse(output.exists())
        self.assertFalse(output.with_suffix(output.suffix + ".part").exists())

if __name__ == "__main__":
    unittest.main()
