#!/usr/bin/env python3
"""Package only Amethyst's Android GLFW/JRE bridge artifacts into AXIS.

The upstream launcher/APK is never copied. This script consumes the pinned
Amethyst source checkout and emits the 3.3.3 GLFW compatibility JAR plus the
minimal ARM64 native bridge libraries used by AXIS's existing UI and JLI host.
"""
from __future__ import annotations

import argparse
import hashlib
import json
import shutil
import struct
import subprocess
import sys
import zipfile
from pathlib import Path

PINNED_REVISION = "7eea3d49dd1e1e0ac577e5606ab5d95f2e3f42fc"
LWJGL_VERSION = "3.3.3"
JAR_NAME = "lwjgl-3.3.3-merged-modules.jar"
REQUIRED_NATIVE = (
    "libpojavexec.so",
    "libandroidnsbypass.so",
    "libbytehook.so",
    "libexithook.so",
)
# Libraries that the AXIS CMake build already produces (MojoExec liblinkerhook.so,
# libfopenhook.so, libmojoexec.so and the AXIS engine/renderer/GLFW/OpenAL stack).
# AGP's mergeDebugNativeLibs fails with DuplicateRelativeFileException when the same
# lib/arm64-v8a/<name>.so exists both in jniLibs and in the CMake output, so Amethyst
# copies of these names must never be packaged into app/src/main/jniLibs.
CMAKE_OWNED_NATIVE = frozenset({
    "libaxisengine.so", "libopenal.so", "libng_gl4es.so", "libmobileglues.so",
    "libglfw.so", "libmojoexec.so", "liblinkerhook.so", "libfopenhook.so",
    "libc++_shared.so",
})
OPTIONAL_NATIVE = (
    "libglxshim.so",
    "libpojavexec_awt.so",
    "libawt_xawt.so",
)

def sha256(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as source:
        for chunk in iter(lambda: source.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()

def is_arm64_shared_object(path: Path) -> bool:
    """Check ELF64 little-endian AArch64 ET_DYN (not just the file suffix)."""
    with path.open("rb") as source:
        header = source.read(64)
    if len(header) < 64 or header[:4] != b"\x7fELF":
        return False
    if header[4] != 2 or header[5] != 1:
        return False
    elf_type, machine = struct.unpack_from("<HH", header, 16)
    return elf_type == 3 and machine == 183

def locate_native_directory(upstream: Path) -> Path:
    candidates = []
    build_root = upstream / "app_pojavlauncher" / "build"
    for path in build_root.rglob("libpojavexec.so"):
        if path.parent.name != "arm64-v8a":
            continue
        names = {child.name for child in path.parent.glob("*.so")}
        if set(REQUIRED_NATIVE).issubset(names):
            score = 0
            text = path.as_posix()
            if "merged_native_libs" in text:
                score += 100
            if "debug" in text:
                score += 10
            candidates.append((score, path.parent))
    if not candidates:
        raise RuntimeError(
            "Amethyst ARM64 native output was not found. Build "
            ":app_pojavlauncher:externalNativeBuildDebug and "
            ":app_pojavlauncher:mergeDebugNativeLibs first."
        )
    candidates.sort(key=lambda item: item[0], reverse=True)
    return candidates[0][1]

def package(upstream: Path, project: Path) -> dict:
    upstream = upstream.resolve()
    project = project.resolve()
    revision = subprocess.run(
        ["git", "-C", str(upstream), "rev-parse", "HEAD"],
        check=True, text=True, capture_output=True,
    ).stdout.strip()
    if revision != PINNED_REVISION:
        raise RuntimeError(f"Unexpected Amethyst revision {revision}; expected exactly {PINNED_REVISION}")

    jar_source = upstream / "app_pojavlauncher/src/main/assets/components/lwjgl3/3.3.3" / JAR_NAME
    if not jar_source.is_file():
        raise RuntimeError(f"Pinned LWJGL GLFW stub JAR is missing: {jar_source}")
    with zipfile.ZipFile(jar_source) as archive:
        bad = archive.testzip()
        if bad:
            raise RuntimeError(f"GLFW stub JAR has a corrupt entry: {bad}")
        entries = set(archive.namelist())
        required_classes = {
            "org/lwjgl/glfw/GLFW.class",
            "org/lwjgl/glfw/CallbackBridge.class",
        }
        missing = required_classes - entries
        if missing:
            raise RuntimeError(f"GLFW stub JAR is missing classes: {sorted(missing)}")

    native_source = locate_native_directory(upstream)
    native_names = set(REQUIRED_NATIVE)
    native_names.update(name for name in OPTIONAL_NATIVE if (native_source / name).is_file())
    native_names.difference_update(CMAKE_OWNED_NATIVE)
    if CMAKE_OWNED_NATIVE.intersection(REQUIRED_NATIVE):
        raise RuntimeError("A required Amethyst native bridge collides with an AXIS CMake library")
    for name in sorted(native_names):
        path = native_source / name
        if not path.is_file() or not is_arm64_shared_object(path):
            raise RuntimeError(f"Native bridge is not an ARM64 ELF shared object: {path}")

    assets = project / "app/src/main/assets/runtime/axis-amethyst"
    jar_target = assets / "lwjgl/3.3.3" / JAR_NAME
    jar_target.parent.mkdir(parents=True, exist_ok=True)
    shutil.copy2(jar_source, jar_target)

    jni_target = project / "app/src/main/jniLibs/arm64-v8a"
    jni_target.mkdir(parents=True, exist_ok=True)
    native_manifest = []
    for name in sorted(native_names):
        source = native_source / name
        target = jni_target / name
        shutil.copy2(source, target)
        native_manifest.append({
            "file": name,
            "size": target.stat().st_size,
            "sha256": sha256(target),
            "required": name in REQUIRED_NATIVE,
        })

    license_source = upstream / "LICENSE"
    if not license_source.is_file():
        raise RuntimeError("Amethyst upstream LICENSE file is missing")
    license_target = project / "app/src/main/assets/third_party_licenses/AMETHYST-LGPL-3.0.txt"
    license_target.parent.mkdir(parents=True, exist_ok=True)
    shutil.copy2(license_source, license_target)

    manifest = {
        "format": "AXIS_AMETHYST_ANDROID_BACKEND_V1",
        "upstream": "AngelAuraMC/Amethyst-Android",
        "upstreamCommit": revision,
        "license": "LGPL-3.0-or-later; retain source notices",
        "abi": "arm64-v8a",
        "lwjglVersion": LWJGL_VERSION,
        "glfwStubJar": {
            "path": "runtime/axis-amethyst/lwjgl/3.3.3/" + JAR_NAME,
            "size": jar_target.stat().st_size,
            "sha256": sha256(jar_target),
            "classes": [
                "org.lwjgl.glfw.GLFW",
                "org.lwjgl.glfw.CallbackBridge",
            ],
        },
        "nativeLibraries": native_manifest,
        "requiredNativeLibraries": list(REQUIRED_NATIVE),
        "rendererEnvironment": {
            "mobileglues": "opengles_mobileglues",
            "gl4es": "opengles2",
        },
    }
    manifest_path = assets / "backend-manifest.json"
    manifest_path.write_text(json.dumps(manifest, indent=2, sort_keys=True) + "\n", encoding="utf-8")
    return manifest

def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--upstream", type=Path, required=True)
    parser.add_argument("--project-root", type=Path, default=Path(__file__).resolve().parents[1])
    args = parser.parse_args()
    try:
        manifest = package(args.upstream, args.project_root)
    except Exception as error:
        print(f"Amethyst backend packaging failed: {error}", file=sys.stderr)
        return 2
    print(json.dumps({
        "upstreamCommit": manifest["upstreamCommit"],
        "lwjglVersion": manifest["lwjglVersion"],
        "nativeLibraries": [item["file"] for item in manifest["nativeLibraries"]],
        "glfwStubSha256": manifest["glfwStubJar"]["sha256"],
    }, indent=2))
    return 0

if __name__ == "__main__":
    raise SystemExit(main())
