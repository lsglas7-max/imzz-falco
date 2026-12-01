#!/usr/bin/env python3
"""Verify the Android/Bionic LWJGL bundle is embedded in a built AXIS APK."""
from __future__ import annotations

import argparse
import hashlib
import io
import json
import re
import struct
import sys
import zipfile
from pathlib import Path
from typing import Any

APK_ASSET = "assets/runtime/axis-lwjgl-android-3.3.3-arm64.zip"
BUNDLE_MANIFEST = "axis-lwjgl-android.json"
EXPECTED_FORMAT = "AXIS_ANDROID_LWJGL_NATIVE_BUNDLE"
EXPECTED_VERSION = "3.3.3"
EXPECTED_ABI = "arm64-v8a"
REQUIRED_MODULES = {"core", "opengl"}
REQUIRED_PLATFORM_LIBRARIES = {"libfreetype.so", "libshaderc.so"}
MAX_BUNDLE_BYTES = 512 * 1024 * 1024
MAX_LIBRARY_BYTES = 128 * 1024 * 1024

class BundleVerificationError(ValueError):
    """Raised when the APK does not contain a complete, verified LWJGL bundle."""

def _require(condition: bool, message: str) -> None:
    if not condition:
        raise BundleVerificationError(message)

def _sha256(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()

def _validate_arm64_elf(data: bytes, name: str) -> None:
    _require(len(data) >= 64, f"ELF header terpotong: {name}")
    _require(data[:4] == b"\x7fELF", f"Bukan ELF: {name}")
    _require(data[4] == 2 and data[5] == 1, f"Harus ELF64 little-endian: {name}")
    elf_type, machine = struct.unpack_from("<HH", data, 16)
    _require(elf_type == 3 and machine == 183,
             f"Harus ELF ET_DYN AArch64/ARM64: {name} (type={elf_type}, machine={machine})")

def verify_bundle_bytes(bundle_bytes: bytes, expected_version: str = EXPECTED_VERSION) -> dict[str, Any]:
    _require(0 < len(bundle_bytes) <= MAX_BUNDLE_BYTES, "Ukuran ZIP LWJGL tidak valid.")
    try:
        bundle = zipfile.ZipFile(io.BytesIO(bundle_bytes))
    except zipfile.BadZipFile as error:
        raise BundleVerificationError(f"Bundle LWJGL bukan ZIP yang valid: {error}") from error

    with bundle:
        bad_entry = bundle.testzip()
        _require(bad_entry is None, f"CRC ZIP LWJGL gagal pada: {bad_entry}")
        names = bundle.namelist()
        _require(names.count(BUNDLE_MANIFEST) == 1,
                 f"Manifest {BUNDLE_MANIFEST} harus ada tepat satu kali di root ZIP.")
        try:
            manifest = json.loads(bundle.read(BUNDLE_MANIFEST).decode("utf-8"))
        except (UnicodeDecodeError, json.JSONDecodeError, KeyError) as error:
            raise BundleVerificationError(f"Manifest LWJGL tidak dapat dibaca: {error}") from error

        _require(manifest.get("format") == EXPECTED_FORMAT, "Format manifest LWJGL tidak cocok.")
        _require(manifest.get("platform") == "android-bionic", "Bundle bukan target Android/Bionic.")
        _require(manifest.get("abi") == EXPECTED_ABI, "Bundle bukan ARM64 arm64-v8a.")
        _require(manifest.get("lwjglMajor") == 3, "Bundle bukan LWJGL major 3.")
        _require(manifest.get("lwjglVersion") == expected_version,
                 f"Versi bundle harus {expected_version}, ditemukan {manifest.get('lwjglVersion')}.")
        _require(isinstance(manifest.get("minAndroidApi"), int)
                 and 26 <= manifest["minAndroidApi"] <= 100,
                 "minAndroidApi pada manifest tidak valid.")

        libraries = manifest.get("libraries")
        _require(isinstance(libraries, list) and 1 <= len(libraries) <= 64,
                 "Daftar library native kosong atau terlalu besar.")
        roles: set[str] = set()
        basenames: set[str] = set()
        for item in libraries:
            _require(isinstance(item, dict), "Entri library native bukan objek JSON.")
            module = item.get("module")
            relative = item.get("path")
            digest = item.get("sha256")
            size = item.get("size")
            _require(isinstance(module, str) and re.fullmatch(r"[a-z0-9_-]{1,32}", module) is not None,
                     "Module role LWJGL tidak valid.")
            _require(module not in roles, f"Module role duplikat: {module}")
            roles.add(module)
            _require(isinstance(relative, str)
                     and relative.startswith("lib/arm64-v8a/")
                     and relative.endswith(".so")
                     and ".." not in Path(relative).parts,
                     f"Path library native tidak valid: {relative}")
            basename = relative.rsplit("/", 1)[-1]
            expected_name = "liblwjgl.so" if module == "core" else f"liblwjgl_{module}.so"
            _require(basename == expected_name,
                     f"Nama file module {module} harus {expected_name}, ditemukan {basename}.")
            _require(basename not in basenames, f"Nama library duplikat: {basename}")
            basenames.add(basename)
            _require(isinstance(size, int) and 0 < size <= MAX_LIBRARY_BYTES,
                     f"Ukuran library tidak valid: {basename}")
            _require(isinstance(digest, str) and re.fullmatch(r"[0-9a-f]{64}", digest) is not None,
                     f"SHA-256 manifest tidak valid: {basename}")
            _require(names.count(relative) == 1, f"Library tidak ada/duplikat di ZIP: {relative}")
            content = bundle.read(relative)
            _require(len(content) == size, f"Ukuran library tidak cocok: {basename}")
            _require(_sha256(content) == digest, f"SHA-256 library tidak cocok: {basename}")
            _validate_arm64_elf(content, basename)

        declared = manifest.get("modules")
        _require(isinstance(declared, list) and len(declared) == len(roles)
                 and set(declared) == roles,
                 "Daftar modules manifest tidak cocok dengan library native yang dikemas.")
        missing = REQUIRED_MODULES - roles
        _require(not missing, "Bundle tidak lengkap; modul wajib hilang: " + ", ".join(sorted(missing)))

        platform_libraries = manifest.get("platformLibraries", [])
        _require(isinstance(platform_libraries, list) and len(platform_libraries) <= 64,
                 "Daftar platformLibraries tidak valid.")
        platform_names: set[str] = set()
        for item in platform_libraries:
            _require(isinstance(item, dict), "Entri platform library bukan objek JSON.")
            name = item.get("name")
            relative = item.get("path")
            digest = item.get("sha256")
            size = item.get("size")
            _require(isinstance(name, str)
                     and re.fullmatch(r"lib[A-Za-z0-9_.+-]{1,88}\.so", name) is not None,
                     "Nama platform library tidak valid.")
            _require(name not in platform_names and name not in basenames,
                     f"Nama platform library duplikat/bentrok: {name}")
            platform_names.add(name)
            _require(relative == f"lib/arm64-v8a/{name}",
                     f"Path platform library tidak valid: {relative}")
            _require(isinstance(size, int) and 0 < size <= MAX_LIBRARY_BYTES,
                     f"Ukuran platform library tidak valid: {name}")
            _require(isinstance(digest, str) and re.fullmatch(r"[0-9a-f]{64}", digest) is not None,
                     f"SHA-256 platform library tidak valid: {name}")
            _require(names.count(relative) == 1,
                     f"Platform library tidak ada/duplikat di ZIP: {relative}")
            content = bundle.read(relative)
            _require(len(content) == size, f"Ukuran platform library tidak cocok: {name}")
            _require(_sha256(content) == digest, f"SHA-256 platform library tidak cocok: {name}")
            _validate_arm64_elf(content, name)

        missing_platform = REQUIRED_PLATFORM_LIBRARIES - platform_names
        _require(not missing_platform,
                 "Bundle Android LWJGL 3.3.3 kehilangan platform dependency: "
                 + ", ".join(sorted(missing_platform)))
        return {
            "abi": EXPECTED_ABI,
            "lwjglVersion": expected_version,
            "modules": sorted(roles),
            "libraryCount": len(libraries),
            "platformLibraries": sorted(platform_names),
            "bundleSha256": _sha256(bundle_bytes),
        }

def verify_apk(apk_path: Path, expected_version: str = EXPECTED_VERSION) -> dict[str, Any]:
    _require(apk_path.is_file() and apk_path.stat().st_size > 0,
             f"APK tidak ditemukan atau kosong: {apk_path}")
    try:
        with zipfile.ZipFile(apk_path) as apk:
            names = apk.namelist()
            _require(names.count(APK_ASSET) == 1,
                     "APK tidak menyertakan asset bawaan " + APK_ASSET
                     + ". Build APK diblokir agar pengguna tidak perlu import bundle manual.")
            bundle_bytes = apk.read(APK_ASSET)
    except zipfile.BadZipFile as error:
        raise BundleVerificationError(f"APK bukan ZIP yang valid: {error}") from error
    result = verify_bundle_bytes(bundle_bytes, expected_version)
    result["apkAsset"] = APK_ASSET
    return result

def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apk", required=True, type=Path)
    parser.add_argument("--lwjgl-version", default=EXPECTED_VERSION)
    args = parser.parse_args()
    try:
        result = verify_apk(args.apk, args.lwjgl_version)
    except (BundleVerificationError, OSError) as error:
        print(f"ERROR: {error}", file=sys.stderr)
        return 1
    print("Embedded Android/Bionic LWJGL bundle in APK: PASS")
    print(json.dumps(result, indent=2, sort_keys=True))
    return 0

if __name__ == "__main__":
    raise SystemExit(main())
