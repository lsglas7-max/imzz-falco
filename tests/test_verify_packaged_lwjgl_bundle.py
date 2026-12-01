from __future__ import annotations

import hashlib
import json
import struct
import sys
import tempfile
import unittest
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "scripts"))
from verify_packaged_lwjgl_bundle import (  # noqa: E402
    APK_ASSET,
    BundleVerificationError,
    verify_apk,
    verify_bundle_bytes,
)

def fake_arm64_elf() -> bytes:
    data = bytearray(64)
    data[:4] = b"\x7fELF"
    data[4] = 2  # ELFCLASS64
    data[5] = 1  # little endian
    struct.pack_into("<HH", data, 16, 3, 183)  # ET_DYN, EM_AARCH64
    return bytes(data)

def make_bundle(version: str = "3.3.3", include_opengl: bool = True,
                include_platform_dependencies: bool = True) -> bytes:
    libraries = []
    contents = {"core": fake_arm64_elf()}
    if include_opengl:
        contents["opengl"] = fake_arm64_elf()
    for module, content in contents.items():
        name = "liblwjgl.so" if module == "core" else f"liblwjgl_{module}.so"
        libraries.append({
            "module": module,
            "path": f"lib/arm64-v8a/{name}",
            "size": len(content),
            "sha256": hashlib.sha256(content).hexdigest(),
        })
    platform_libraries = []
    platform_contents = {}
    if include_platform_dependencies:
        for name in ("libfreetype.so", "libshaderc.so"):
            content = fake_arm64_elf()
            path = f"lib/arm64-v8a/{name}"
            platform_contents[name] = content
            platform_libraries.append({
                "name": name,
                "path": path,
                "size": len(content),
                "sha256": hashlib.sha256(content).hexdigest(),
            })
    manifest = {
        "format": "AXIS_ANDROID_LWJGL_NATIVE_BUNDLE",
        "schemaVersion": 1,
        "platform": "android-bionic",
        "abi": "arm64-v8a",
        "lwjglMajor": 3,
        "lwjglVersion": version,
        "minAndroidApi": 26,
        "modules": [item["module"] for item in libraries],
        "libraries": libraries,
        "platformLibraries": platform_libraries,
    }
    from io import BytesIO
    stream = BytesIO()
    with zipfile.ZipFile(stream, "w", compression=zipfile.ZIP_STORED) as archive:
        archive.writestr("axis-lwjgl-android.json", json.dumps(manifest))
        for item in libraries:
            archive.writestr(item["path"], contents[item["module"]])
        for item in platform_libraries:
            archive.writestr(item["path"], platform_contents[item["name"]])
    return stream.getvalue()

def make_apk(bundle: bytes, path: Path) -> None:
    with zipfile.ZipFile(path, "w", compression=zipfile.ZIP_STORED) as apk:
        apk.writestr(APK_ASSET, bundle)

class VerifyPackagedLwjglBundleTests(unittest.TestCase):
    def test_accepts_complete_embedded_arm64_bundle(self):
        result = verify_bundle_bytes(make_bundle())
        self.assertEqual(result["lwjglVersion"], "3.3.3")
        self.assertEqual(result["modules"], ["core", "opengl"])
        self.assertEqual(result["platformLibraries"], ["libfreetype.so", "libshaderc.so"])

    def test_rejects_bundle_without_required_opengl_module(self):
        with self.assertRaisesRegex(BundleVerificationError, "opengl"):
            verify_bundle_bytes(make_bundle(include_opengl=False))

    def test_rejects_bundle_missing_freetype_or_shaderc_platform_dependency(self):
        with self.assertRaisesRegex(BundleVerificationError, "platform dependency"):
            verify_bundle_bytes(make_bundle(include_platform_dependencies=False))

    def test_rejects_wrong_bundle_version(self):
        with self.assertRaisesRegex(BundleVerificationError, "harus 3.3.3"):
            verify_bundle_bytes(make_bundle("3.4.1"))

    def test_rejects_tampered_native_library(self):
        from io import BytesIO
        data = BytesIO()
        bundle = make_bundle()
        with zipfile.ZipFile(BytesIO(bundle)) as source, zipfile.ZipFile(data, "w") as target:
            for name in source.namelist():
                content = source.read(name)
                if name.endswith("liblwjgl.so"):
                    content = content[:-1] + b"X"
                target.writestr(name, content)
        with self.assertRaisesRegex(BundleVerificationError, "Ukuran library tidak cocok|SHA-256"):
            verify_bundle_bytes(data.getvalue())

    def test_rejects_apk_that_does_not_embed_bundle_asset(self):
        with tempfile.TemporaryDirectory() as temporary:
            apk_path = Path(temporary) / "missing.apk"
            with zipfile.ZipFile(apk_path, "w") as apk:
                apk.writestr("classes.dex", b"dex")
            with self.assertRaisesRegex(BundleVerificationError, "tidak menyertakan asset bawaan"):
                verify_apk(apk_path)

    def test_accepts_apk_with_verified_embedded_bundle(self):
        with tempfile.TemporaryDirectory() as temporary:
            apk_path = Path(temporary) / "axis.apk"
            make_apk(make_bundle(), apk_path)
            result = verify_apk(apk_path)
            self.assertEqual(result["apkAsset"], APK_ASSET)

if __name__ == "__main__":
    unittest.main()
