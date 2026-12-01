#!/usr/bin/env python3
"""Audit the ARM64 Android ELF dependency closure inside an APK."""

from __future__ import annotations

import argparse
import hashlib
import json
import re
import subprocess
import sys
import tempfile
import zipfile
from pathlib import Path

SYSTEM_LIBRARIES = {
    "libandroid.so", "liblog.so", "libc.so", "libm.so", "libdl.so", "libz.so",
    "libEGL.so", "libGLESv1_CM.so", "libGLESv2.so", "libOpenSLES.so", "libvulkan.so",
    "libjnigraphics.so", "libmediandk.so", "libaaudio.so", "libnativewindow.so",
    "libcamera2ndk.so", "libatomic.so", "libsync.so", "libhardware.so",
    "libbinder_ndk.so", "libc++_shared.so",
    # Public NDK platform libraries that ship in every Android 18+ system image.
    "libGLESv3.so", "libstdc++.so",
}
REQUIRED_LIBRARIES = {
    "libaxisengine.so", "libopenal.so", "libng_gl4es.so", "libmobileglues.so", "libglfw.so", "libmojoexec.so", "liblinkerhook.so", "libfopenhook.so", "libc++_shared.so"
}

def fail(message: str) -> None:
    raise SystemExit(f"ERROR: {message}")

def run_readelf(readelf: str, args: list[str], file: Path) -> str:
    proc = subprocess.run([readelf, *args, str(file)], text=True, stdout=subprocess.PIPE,
                          stderr=subprocess.STDOUT, check=False)
    if proc.returncode != 0:
        fail(f"llvm-readelf failed for {file.name}: {proc.stdout.strip()}")
    return proc.stdout

def audit(apk: Path, readelf: str) -> dict[str, object]:
    if not apk.is_file():
        fail(f"APK not found: {apk}")
    with tempfile.TemporaryDirectory(prefix="axis-native-audit-") as temp:
        root = Path(temp)
        with zipfile.ZipFile(apk) as archive:
            entries = archive.infolist()
            names = [entry.filename for entry in entries]
            duplicate_paths = sorted({name for name in names if names.count(name) > 1})
            if duplicate_paths:
                fail("APK contains duplicate ZIP entries: " + ", ".join(duplicate_paths))
            unsupported_abis = sorted({
                match.group(1)
                for name in names
                if (match := re.match(r"^lib/([^/]+)/[^/]+\.so$", name))
                and match.group(1) != "arm64-v8a"
            })
            if unsupported_abis:
                fail("APK contains native libraries for unsupported ABIs: " + ", ".join(unsupported_abis))
            so_entries = sorted(name for name in names if name.startswith("lib/arm64-v8a/") and name.endswith(".so"))
            if not so_entries:
                fail("APK has no lib/arm64-v8a shared libraries")
            extracted: dict[str, Path] = {}
            for entry in so_entries:
                name = Path(entry).name
                if name in extracted:
                    fail(f"Duplicate native library basename in APK: {name}")
                path = root / name
                path.write_bytes(archive.read(entry))
                extracted[name] = path

        missing_required = sorted(REQUIRED_LIBRARIES - set(extracted))
        if missing_required:
            fail("Required ARM64 native libraries are missing: " + ", ".join(missing_required))

        rows: list[dict[str, object]] = []
        bundled = set(extracted)
        for name, path in sorted(extracted.items()):
            header = run_readelf(readelf, ["-h"], path)
            if "Class:                             ELF64" not in header:
                fail(f"{name} is not ELF64")
            if "Data:                              2's complement, little endian" not in header:
                fail(f"{name} is not little-endian ELF")
            if "Machine:                           AArch64" not in header:
                fail(f"{name} is not AArch64/ARM64")
            dynamic = run_readelf(readelf, ["-d"], path)
            needed = sorted(set(re.findall(r"\(NEEDED\).*?Shared library: \[(.*?)\]", dynamic)))
            unresolved = sorted(dep for dep in needed if dep not in bundled and dep not in SYSTEM_LIBRARIES)
            if unresolved:
                fail(f"{name} has unresolved DT_NEEDED dependencies: " + ", ".join(unresolved))
            if "(RPATH)" in dynamic or "(RUNPATH)" in dynamic:
                fail(f"{name} contains RPATH/RUNPATH; Android loader paths must be controlled by AXIS")
            symbols = run_readelf(readelf, ["--dyn-syms"], path)
            if re.search(r"\bGLIBC_[0-9]", symbols):
                fail(f"{name} references glibc symbol versions and is not Android/Bionic-safe")
            digest = hashlib.sha256(path.read_bytes()).hexdigest()
            rows.append({"name": name, "sha256": digest, "needed": needed})

        return {
            "schemaVersion": 1,
            "apk": apk.name,
            "abi": "arm64-v8a",
            "nativeLibraryCount": len(rows),
            "systemLibrariesAllowed": sorted(SYSTEM_LIBRARIES),
            "libraries": rows,
            "result": "PASS",
        }

def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--apk", required=True, type=Path)
    parser.add_argument("--readelf", required=True)
    parser.add_argument("--output", required=True, type=Path)
    args = parser.parse_args()
    report = audit(args.apk.resolve(), args.readelf)
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")
    print(f"Android native audit: PASS ({report['nativeLibraryCount']} ARM64 libraries)")
    return 0

if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except (OSError, zipfile.BadZipFile, json.JSONDecodeError) as error:
        fail(str(error))
