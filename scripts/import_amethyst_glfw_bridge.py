#!/usr/bin/env python3
"""Import only Amethyst's Android LWJGL GLFW/EGL compatibility layer into AXIS."""
from __future__ import annotations

import argparse
import hashlib
import json
import re
import shutil
import struct
import subprocess
import sys
import zipfile
from pathlib import Path

UPSTREAM = "AngelAuraMC/Amethyst-Android"
VERSIONS = ("3.3.3", "3.4.1")
PLATFORM_LIBS = {
    "libandroid.so", "liblog.so", "libm.so", "libdl.so", "libc.so", "libz.so",
    "libEGL.so", "libGLESv1_CM.so", "libGLESv2.so", "libGLESv3.so",
    "libOpenSLES.so", "libaaudio.so", "libjnigraphics.so", "libvulkan.so",
    "libnativewindow.so", "libmediandk.so", "libsync.so", "libcamera2ndk.so",
    "libbinder_ndk.so", "libbase.so", "libutils.so",
}
# These are supplied by the AXIS APK itself (or Android's own C++ runtime).
AXIS_SUPPLIED_LIBS = {
    "libc++_shared.so", "libaxisengine.so", "libopenal.so", "libmobileglues.so",
    "libGL.so", "liblwjgl.so", "liblwjgl_opengl.so",
}

def sha256(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(block)
    return digest.hexdigest()

def run_readelf(readelf: Path, path: Path, *args: str) -> str:
    result = subprocess.run([str(readelf), *args, str(path)], check=False,
                            stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
    if result.returncode:
        raise RuntimeError(f"llvm-readelf failed for {path.name}: {result.stdout[-2000:]}")
    return result.stdout

def elf_header_identity(path: Path) -> tuple[int, int, int, int]:
    """Return (class, data_encoding, type, machine) from the ELF header itself."""
    try:
        with path.open("rb") as stream:
            header = stream.read(64)
    except OSError as error:
        raise RuntimeError(f"Cannot read native library {path}: {error}") from error
    if len(header) < 64 or header[:4] != b"\x7fELF":
        preview = header[:16].hex(" ") or "<empty>"
        raise RuntimeError(
            f"{path.name} is not an ELF file (size={path.stat().st_size if path.exists() else 'missing'}, "
            f"first_bytes={preview})"
        )
    elf_class = header[4]
    data_encoding = header[5]
    if data_encoding not in (1, 2):
        raise RuntimeError(f"{path.name} has invalid ELF data encoding {data_encoding}")
    endian = "<" if data_encoding == 1 else ">"
    elf_type, machine = struct.unpack_from(endian + "HH", header, 16)
    return elf_class, data_encoding, elf_type, machine

def verify_arm64(path: Path) -> None:
    """Verify a real little-endian ELF64 ET_DYN for Android arm64-v8a."""
    elf_class, data_encoding, elf_type, machine = elf_header_identity(path)
    problems = []
    if elf_class != 2:
        problems.append(f"class={elf_class} (expected ELF64)")
    if data_encoding != 1:
        problems.append(f"data_encoding={data_encoding} (expected little-endian)")
    if elf_type != 3:
        problems.append(f"type={elf_type} (expected ET_DYN/shared object)")
    if machine != 183:
        problems.append(f"machine={machine} (expected EM_AARCH64=183)")
    if problems:
        raise RuntimeError(
            f"{path.name} is not a valid ELF64/AArch64 shared library: " + "; ".join(problems)
        )

def find_built_arm64_library(upstream: Path, name: str) -> Path | None:
    """Find the real ARM64 NDK build output when APK packaging selected a bad copy."""
    app_root = upstream / "app_pojavlauncher"
    search_roots = [app_root / "build", app_root / "src" / "main" / "jniLibs"]
    candidates = [
        path
        for search_root in search_roots if search_root.is_dir()
        for path in search_root.rglob(name)
        if "arm64-v8a" in path.parts and path.is_file()
    ]
    # Prefer the raw ndk-build object output, then AGP's merged/packaged copies.
    candidates.sort(key=lambda path: (
        0 if "obj" in path.parts and "local" in path.parts else 1,
        len(path.parts),
        str(path),
    ))
    for candidate in candidates:
        try:
            verify_arm64(candidate)
        except RuntimeError:
            continue
        return candidate
    return None

def needed_libraries(readelf: Path, path: Path) -> set[str]:
    dynamic = run_readelf(readelf, path, "--dynamic", "--wide")
    return set(re.findall(r"Shared library:\s*\[([^\]]+)\]", dynamic))

def extract_arm64_libraries(apk: Path, temp: Path) -> dict[str, Path]:
    result: dict[str, Path] = {}
    with zipfile.ZipFile(apk) as archive:
        bad = archive.testzip()
        if bad:
            raise RuntimeError(f"Amethyst debug APK ZIP integrity failed at {bad}")
        for info in archive.infolist():
            if info.is_dir() or not info.filename.startswith("lib/arm64-v8a/") or not info.filename.endswith(".so"):
                continue
            name = Path(info.filename).name
            if name in result:
                raise RuntimeError(f"Duplicate ARM64 native library name in upstream APK: {name}")
            target = temp / name
            with archive.open(info) as source, target.open("wb") as output:
                shutil.copyfileobj(source, output)
            result[name] = target
    if "libpojavexec.so" not in result:
        raise RuntimeError("Upstream debug APK does not contain lib/arm64-v8a/libpojavexec.so")
    return result

def copy_native_closure(readelf: Path, candidates: dict[str, Path], destination: Path,
                        existing_axis_libs: set[str]) -> list[str]:
    selected: set[str] = set()
    # libglfw.so is included when the upstream APK ships it: some Amethyst
    # revisions keep the LWJGL Android window JNI in a separate GLFW DSO.
    roots = ["libpojavexec.so"]
    if "libglfw.so" in candidates:
        roots.append("libglfw.so")
    pending = list(roots)
    while pending:
        current = pending.pop()
        if current in selected:
            continue
        # Keep AXIS-owned runtime libraries (especially libc++_shared, OpenAL,
        # MobileGlues and GL4ES) instead of silently replacing them with a copy
        # from the upstream launcher APK.
        if current in PLATFORM_LIBS or current in AXIS_SUPPLIED_LIBS:
            continue
        source = candidates.get(current)
        if current in existing_axis_libs:
            if source is None:
                continue
            raise RuntimeError(
                f"Amethyst bridge library {current} collides with an AXIS JNI library. "
                "Rename or remove the AXIS diagnostic copy; never overwrite it silently."
            )
        if source is None:
            if current in existing_axis_libs:
                continue
            raise RuntimeError(f"Unresolved non-system dependency from Amethyst bridge: {current}")
        verify_arm64(source)
        selected.add(current)
        for dependency in sorted(needed_libraries(readelf, source)):
            if dependency in PLATFORM_LIBS or dependency in AXIS_SUPPLIED_LIBS:
                continue
            pending.append(dependency)
    if "libpojavexec.so" not in selected:
        raise RuntimeError("libpojavexec.so was not selected for import")
    destination.mkdir(parents=True, exist_ok=True)
    for name in sorted(selected):
        target = destination / name
        shutil.copy2(candidates[name], target)
        target.chmod(0o644)
    return sorted(selected)

def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--upstream", required=True, type=Path)
    parser.add_argument("--apk", required=True, type=Path)
    parser.add_argument("--readelf", required=True, type=Path)
    parser.add_argument("--commit", required=True)
    parser.add_argument("--repo-root", type=Path, default=Path(__file__).resolve().parents[1])
    args = parser.parse_args()

    root = args.repo_root.resolve()
    upstream = args.upstream.resolve()
    apk = args.apk.resolve()
    readelf = args.readelf.resolve()
    if not (upstream / ".git").is_dir() or not apk.is_file() or not readelf.is_file():
        raise RuntimeError("Upstream checkout, debug APK, or llvm-readelf is missing")
    actual_commit = subprocess.check_output(["git", "-C", str(upstream), "rev-parse", "HEAD"], text=True).strip()
    if not actual_commit.startswith(args.commit) or len(actual_commit) != 40:
        raise RuntimeError(f"Amethyst commit mismatch: expected {args.commit}, found {actual_commit}")

    asset_dir = root / "app/src/main/assets/runtime/axis-game-bridge"
    native_dir = root / "app/src/main/jniLibs/arm64-v8a"
    asset_dir.mkdir(parents=True, exist_ok=True)
    native_dir.mkdir(parents=True, exist_ok=True)
    existing = {path.name for path in native_dir.glob("*.so")}
    temp = root / "build/axis-amethyst-import-tmp"
    if temp.exists():
        shutil.rmtree(temp)
    temp.mkdir(parents=True)
    try:
        native_candidates = extract_arm64_libraries(apk, temp)
        # Validate the APK's copy first. If Android packaging included an invalid
        # or stale copy, prefer the matching ARM64 library emitted by ndk-build.
        try:
            verify_arm64(native_candidates["libpojavexec.so"])
        except RuntimeError as apk_error:
            built_native = find_built_arm64_library(upstream, "libpojavexec.so")
            if built_native is None:
                raise RuntimeError(
                    f"APK contains an invalid libpojavexec.so ({apk_error}); "
                    "no valid arm64-v8a NDK build output was found under "
                    "app_pojavlauncher/build/**/arm64-v8a/"
                ) from apk_error
            print(
                "APK libpojavexec.so was invalid; using verified ARM64 NDK output: "
                f"{built_native.relative_to(upstream)}"
            )
            native_candidates["libpojavexec.so"] = built_native

        native_libraries = copy_native_closure(readelf, native_candidates, native_dir, existing)

        jar_manifest: dict[str, dict[str, object]] = {}
        for version in VERSIONS:
            jar = upstream / "app_pojavlauncher/src/main/assets/components/lwjgl3" / version / f"lwjgl-{version}-merged-modules.jar"
            if not jar.is_file() or jar.stat().st_size < 1024:
                raise RuntimeError(f"Amethyst LWJGL {version} merged bridge JAR is missing: {jar}")
            with zipfile.ZipFile(jar) as archive:
                bad = archive.testzip()
                if bad:
                    raise RuntimeError(f"LWJGL {version} JAR integrity failed at {bad}")
                entries = set(archive.namelist())
                required = {
                    "org/lwjgl/glfw/GLFW.class",
                    "org/lwjgl/glfw/CallbackBridge.class",
                    "org/lwjgl/opengl/GL.class",
                }
                missing = required - entries
                if missing:
                    raise RuntimeError(f"LWJGL {version} merged JAR misses classes: {sorted(missing)}")
                # The upstream merged JAR intentionally excludes LWJGL core.
                if "org/lwjgl/system/MemoryUtil.class" in entries:
                    raise RuntimeError("Unexpected LWJGL core classes in Amethyst merged JAR; classpath merge contract changed")
            asset_name = f"lwjgl-{version}-merged-modules.jar"
            destination = asset_dir / asset_name
            shutil.copy2(jar, destination)
            jar_manifest[version] = {
                "asset": f"runtime/axis-game-bridge/{asset_name}",
                "size": destination.stat().st_size,
                "sha256": sha256(destination),
            }

        license_source = upstream / "LICENSE"
        if not license_source.is_file():
            raise RuntimeError("Amethyst upstream LICENSE file is missing")
        license_dir = root / "app/src/main/assets/third_party_licenses"
        license_dir.mkdir(parents=True, exist_ok=True)
        shutil.copy2(license_source, license_dir / "AMETHYST-ANDROID-LGPL-3.0.txt")

        manifest = {
            "format": "AXIS_ANDROID_LWJGL_GLFW_BRIDGE",
            "schemaVersion": 1,
            "upstream": UPSTREAM,
            "upstreamCommit": actual_commit,
            "upstreamLicense": "LGPL-3.0",
            "abi": "arm64-v8a",
            "nativeLibraries": native_libraries,
            "nativeSha256": {name: sha256(native_dir / name) for name in native_libraries},
            "jars": jar_manifest,
        }
        manifest_path = asset_dir / "manifest.json"
        manifest_path.write_text(json.dumps(manifest, indent=2, sort_keys=True) + "\n", encoding="utf-8")

        revision_path = asset_dir / "REVISION.txt"
        revision_path.write_text(
            f"upstream={UPSTREAM}\ncommit={actual_commit}\nlicense=LGPL-3.0\n"
            f"nativeLibraries={','.join(native_libraries)}\n"
            f"lwjglVersions={','.join(VERSIONS)}\n",
            encoding="utf-8",
        )
        print(json.dumps({"ok": True, "commit": actual_commit,
                          "nativeLibraries": native_libraries,
                          "jars": {version: data["sha256"] for version, data in jar_manifest.items()}}, indent=2))
    finally:
        shutil.rmtree(temp, ignore_errors=True)
    return 0

if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except (OSError, RuntimeError, subprocess.CalledProcessError, zipfile.BadZipFile) as error:
        print(f"ERROR: {error}", file=sys.stderr)
        raise SystemExit(1)
