#!/usr/bin/env python3
"""Package already-built Android/Bionic ARM64 LWJGL native modules for AXIS."""
from __future__ import annotations

import argparse
import hashlib
import json
import re
import struct
import sys
import zipfile
from pathlib import Path

FORMAT = "AXIS_ANDROID_LWJGL_NATIVE_BUNDLE"
REQUIRED = {
    2: {"core", "lwjgl2-gl", "lwjgl2-input"},
    3: {"core", "opengl"},
}
EXPECTED_LWJGL3_FILES = {
    "core": "liblwjgl.so",
    "glfw": "liblwjgl_glfw.so",
    "opengl": "liblwjgl_opengl.so",
}
PLATFORM_LIBRARY_DENYLIST = {
    "libc.so", "libm.so", "libdl.so", "liblog.so", "libandroid.so",
    "libEGL.so", "libGLESv1_CM.so", "libGLESv2.so", "libvulkan.so",
}

def fail(message: str) -> "NoReturn":
    raise ValueError(message)

def sha256(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as source:
        for chunk in iter(lambda: source.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()

def validate_elf(path: Path) -> None:
    with path.open("rb") as source:
        data = source.read(64)
    if len(data) != 64 or data[:4] != b"\x7fELF" or data[4] != 2 or data[5] != 1:
        fail(f"{path.name} bukan ELF64 little-endian")
    elf_type, machine = struct.unpack_from("<HH", data, 16)
    if elf_type != 3 or machine != 183:
        fail(f"{path.name} harus ELF ET_DYN AArch64 (ditemukan type={elf_type}, machine={machine})")

def parse_library(value: str) -> tuple[str, Path]:
    if "=" not in value:
        fail("--library harus berbentuk module=/path/ke/file.so")
    module, raw_path = value.split("=", 1)
    if not re.fullmatch(r"[a-z0-9_-]{1,32}", module):
        fail(f"Nama module tidak valid: {module}")
    path = Path(raw_path).expanduser().resolve()
    if not path.is_file() or path.suffix != ".so":
        fail(f"File native .so tidak ditemukan: {path}")
    if path.stat().st_size <= 0 or path.stat().st_size > 128 * 1024 * 1024:
        fail(f"Ukuran library tidak valid: {path.name}")
    validate_elf(path)
    return module, path

def parse_platform_dependency(value: str) -> Path:
    path = Path(value).expanduser().resolve()
    if not path.is_file() or path.suffix != ".so":
        fail(f"Platform dependency harus berupa file .so: {path}")
    if not re.fullmatch(r"lib[A-Za-z0-9_.+-]{1,88}\.so", path.name):
        fail(f"Nama platform dependency tidak valid: {path.name}")
    if path.name in PLATFORM_LIBRARY_DENYLIST:
        fail(f"Platform dependency tidak boleh menimpa Android system library: {path.name}")
    if path.stat().st_size <= 0 or path.stat().st_size > 128 * 1024 * 1024:
        fail(f"Ukuran platform dependency tidak valid: {path.name}")
    validate_elf(path)
    return path

def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output", required=True, type=Path)
    parser.add_argument("--lwjgl-major", required=True, type=int, choices=(2, 3))
    parser.add_argument("--lwjgl-version", required=True)
    parser.add_argument("--min-android-api", type=int, default=26)
    parser.add_argument("--library", action="append", default=[], help="module=/path/to/library.so; repeat per module/file")
    parser.add_argument("--dependency", action="append", default=[], help="additional Android/Bionic dependency .so such as libglfw.so; repeat per file")
    args = parser.parse_args()

    if not re.fullmatch(r"[0-9]+\.[0-9]+(?:\.[0-9]+)?(?:[-+][A-Za-z0-9.-]+)?", args.lwjgl_version):
        fail("Versi LWJGL tidak valid")
    if not 26 <= args.min_android_api <= 100:
        fail("min Android API harus berada pada rentang 26..100")
    if (args.lwjgl_major == 2) != args.lwjgl_version.startswith("2."):
        fail("LWJGL major dan versi yang diberikan tidak cocok")
    if not args.library:
        fail("Tidak ada library yang diberikan")

    libraries: list[dict[str, object]] = []
    modules: set[str] = set()
    names: set[str] = set()
    platform_dependencies: list[dict[str, object]] = []
    for raw in args.library:
        module, path = parse_library(raw)
        if module in modules:
            fail(f"Module role diduplikasi: {module}")
        if args.lwjgl_major == 2 and module not in REQUIRED[2]:
            fail(f"Module role tidak didukung untuk LWJGL 2: {module}")
        if args.lwjgl_major == 3:
            if module == "openal":
                fail("OpenAL Soft harus dipaketkan sebagai platform libopenal.so oleh APK, bukan module liblwjgl_openal.so")
            expected_name = EXPECTED_LWJGL3_FILES.get(module, f"liblwjgl_{module}.so")
            if path.name != expected_name:
                fail(f"LWJGL 3 module {module} harus memakai nama {expected_name} (ditemukan {path.name})")
        if path.name in names:
            fail(f"Nama file .so duplikat: {path.name}")
        names.add(path.name)
        modules.add(module)
        relative = f"lib/arm64-v8a/{path.name}"
        libraries.append({
            "module": module,
            "path": relative,
            "size": path.stat().st_size,
            "sha256": sha256(path),
            "sourceFile": path,
        })

    for raw in args.dependency:
        path = parse_platform_dependency(raw)
        if path.name in names:
            fail(f"Nama platform dependency bentrok dengan LWJGL module: {path.name}")
        if any(item["name"] == path.name for item in platform_dependencies):
            fail(f"Nama platform dependency diduplikasi: {path.name}")
        names.add(path.name)
        platform_dependencies.append({
            "name": path.name,
            "path": f"lib/arm64-v8a/{path.name}",
            "size": path.stat().st_size,
            "sha256": sha256(path),
            "sourceFile": path,
        })

    missing = REQUIRED[args.lwjgl_major] - modules
    if missing:
        fail("Modul wajib tidak ditemukan: " + ", ".join(sorted(missing)))

    manifest = {
        "format": FORMAT,
        "schemaVersion": 1,
        "platform": "android-bionic",
        "abi": "arm64-v8a",
        "lwjglMajor": args.lwjgl_major,
        "lwjglVersion": args.lwjgl_version,
        "minAndroidApi": args.min_android_api,
        "modules": sorted(modules),
        "libraries": [
            {key: value for key, value in item.items() if key != "sourceFile"}
            for item in libraries
        ],
        "platformLibraries": [
            {key: value for key, value in item.items() if key != "sourceFile"}
            for item in platform_dependencies
        ],
    }

    output = args.output.expanduser().resolve()
    output.parent.mkdir(parents=True, exist_ok=True)
    temporary = output.with_suffix(output.suffix + ".part")
    try:
        with zipfile.ZipFile(temporary, "w", compression=zipfile.ZIP_DEFLATED, compresslevel=6) as archive:
            archive.writestr("axis-lwjgl-android.json", json.dumps(manifest, indent=2, sort_keys=True) + "\n")
            for item in libraries:
                archive.write(item["sourceFile"], item["path"])
            for item in platform_dependencies:
                archive.write(item["sourceFile"], item["path"])
        with zipfile.ZipFile(temporary, "r") as archive:
            bad = archive.testzip()
            if bad is not None:
                fail(f"ZIP integrity check failed at {bad}")
            for item in libraries:
                archived = archive.read(item["path"])
                if len(archived) != item["size"] or hashlib.sha256(archived).hexdigest() != item["sha256"]:
                    fail(f"Native file changed during packaging: {item['path']}")
            for item in platform_dependencies:
                archived = archive.read(item["path"])
                if len(archived) != item["size"] or hashlib.sha256(archived).hexdigest() != item["sha256"]:
                    fail(f"Platform dependency changed during packaging: {item['path']}")
        temporary.replace(output)
    except Exception:
        temporary.unlink(missing_ok=True)
        raise

    print(f"Created: {output}")
    print(f"LWJGL: {args.lwjgl_major} / {args.lwjgl_version}")
    print(f"Modules: {', '.join(sorted(modules))}")
    print(f"Platform dependencies: {', '.join(sorted(item['name'] for item in platform_dependencies)) or '(none)'}")
    print(f"SHA-256: {sha256(output)}")
    return 0

if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except (OSError, ValueError, zipfile.BadZipFile, json.JSONDecodeError) as error:
        print(f"ERROR: {error}", file=sys.stderr)
        raise SystemExit(1)
