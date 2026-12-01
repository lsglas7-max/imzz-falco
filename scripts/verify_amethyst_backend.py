#!/usr/bin/env python3
"""Verify the selectively packaged Amethyst Android GLFW/JNI backend."""
from __future__ import annotations

import argparse
import hashlib
import json
import struct
import sys
import zipfile
from pathlib import Path

PINNED_REVISION = "7eea3d49dd1e1e0ac577e5606ab5d95f2e3f42fc"
EXPECTED_JAR = "runtime/axis-amethyst/lwjgl/3.3.3/lwjgl-3.3.3-merged-modules.jar"
REQUIRED_NATIVE = {
    "libpojavexec.so",
    "libandroidnsbypass.so",
    "libbytehook.so",
    "libexithook.so",
}
# Built by app/src/main/cpp/CMakeLists.txt; the same name in jniLibs breaks mergeDebugNativeLibs.
CMAKE_OWNED_NATIVE = {
    "libaxisengine.so", "libopenal.so", "libng_gl4es.so", "libmobileglues.so",
    "libglfw.so", "libmojoexec.so", "liblinkerhook.so", "libfopenhook.so",
    "libc++_shared.so",
}
REQUIRED_CLASSES = {
    "org/lwjgl/glfw/GLFW.class",
    "org/lwjgl/glfw/CallbackBridge.class",
}

def sha256(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()

def valid_arm64_elf(path: Path) -> bool:
    try:
        header = path.read_bytes()[:64]
        if len(header) != 64 or header[:4] != b"\x7fELF" or header[4:6] != b"\x02\x01":
            return False
        elf_type, machine = struct.unpack_from("<HH", header, 16)
        return elf_type == 3 and machine == 183
    except OSError:
        return False

def verify(root: Path, require_built_artifacts: bool = True) -> list[str]:
    root = root.resolve()
    errors: list[str] = []
    asset_root = root / "app/src/main/assets"
    manifest_path = asset_root / "runtime/axis-amethyst/backend-manifest.json"
    manifest = None
    if manifest_path.is_file():
        try:
            manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
        except (OSError, UnicodeError, json.JSONDecodeError) as error:
            errors.append(f"Invalid Amethyst backend manifest: {error}")
    elif require_built_artifacts:
        errors.append(f"Amethyst backend manifest missing: {manifest_path.relative_to(root)}")

    # The source ZIP intentionally omits generated upstream binaries. Termux can
    # verify the AXIS call-chain and ownership without pretending those artifacts
    # exist; hosted CI uses the strict default and requires their complete manifest.
    if manifest is not None:
        checks = {
            "format": "AXIS_AMETHYST_ANDROID_BACKEND_V1",
            "upstream": "AngelAuraMC/Amethyst-Android",
            "abi": "arm64-v8a",
            "lwjglVersion": "3.3.3",
        }
        for key, expected in checks.items():
            if manifest.get(key) != expected:
                errors.append(f"Manifest {key} must be {expected!r}")
        if manifest.get("upstreamCommit") != PINNED_REVISION:
            errors.append(f"Amethyst source commit must equal the pinned revision {PINNED_REVISION}")

        jar_info = manifest.get("glfwStubJar")
        if not isinstance(jar_info, dict) or jar_info.get("path") != EXPECTED_JAR:
            errors.append("GLFW compatibility JAR path does not match the pinned 3.3.3 location")
        else:
            jar_path = asset_root / EXPECTED_JAR
            if not jar_path.is_file():
                errors.append("Packaged Amethyst GLFW stub JAR is missing")
            else:
                try:
                    if jar_path.stat().st_size != int(jar_info.get("size", -1)):
                        errors.append("GLFW stub JAR size does not match manifest")
                    if sha256(jar_path) != str(jar_info.get("sha256", "")):
                        errors.append("GLFW stub JAR SHA-256 does not match manifest")
                    with zipfile.ZipFile(jar_path) as archive:
                        if archive.testzip() is not None:
                            errors.append("GLFW stub JAR has a corrupt ZIP entry")
                        missing_classes = REQUIRED_CLASSES - set(archive.namelist())
                        if missing_classes:
                            errors.append("GLFW stub JAR is missing: " + ", ".join(sorted(missing_classes)))
                except (OSError, ValueError, zipfile.BadZipFile) as error:
                    errors.append(f"Unable to inspect GLFW stub JAR: {error}")

        native_entries = manifest.get("nativeLibraries")
        if not isinstance(native_entries, list):
            errors.append("Manifest nativeLibraries must be an array")
            native_entries = []
        seen: set[str] = set()
        packaged: set[str] = set()
        jni_root = root / "app/src/main/jniLibs/arm64-v8a"
        for entry in native_entries:
            if not isinstance(entry, dict):
                errors.append("Invalid nativeLibraries manifest entry")
                continue
            name = str(entry.get("file", ""))
            if not name.endswith(".so") or "/" in name or "\\" in name or name in (".", ".."):
                errors.append(f"Unsafe native library filename: {name!r}")
                continue
            if name in seen:
                errors.append(f"Duplicate native library in manifest: {name}")
                continue
            seen.add(name)
            path = jni_root / name
            if not path.is_file():
                errors.append(f"Required packaged native bridge is missing: {name}")
                continue
            if path.stat().st_size != int(entry.get("size", -1)):
                errors.append(f"Native library size mismatch: {name}")
            if sha256(path) != str(entry.get("sha256", "")):
                errors.append(f"Native library SHA-256 mismatch: {name}")
            if not valid_arm64_elf(path):
                errors.append(f"Native library is not ELF64/AArch64 ET_DYN: {name}")
            packaged.add(name)
        duplicated = sorted(
            child.name for child in jni_root.glob("*.so") if child.name in CMAKE_OWNED_NATIVE
        ) if jni_root.is_dir() else []
        if duplicated:
            errors.append(
                "jniLibs contains libraries already produced by AXIS CMake (duplicate APK entries): "
                + ", ".join(duplicated)
            )
        if not REQUIRED_NATIVE.issubset(packaged):
            errors.append("Manifest is missing required native bridge entries: " + ", ".join(sorted(REQUIRED_NATIVE - packaged)))
        if set(manifest.get("requiredNativeLibraries", [])) != REQUIRED_NATIVE:
            errors.append("requiredNativeLibraries does not match the verified bridge contract")

        license_path = asset_root / "third_party_licenses/AMETHYST-LGPL-3.0.txt"
        if not license_path.is_file() or license_path.stat().st_size < 1000:
            errors.append("Amethyst LGPL-3.0 license notice is missing or unexpectedly small")

    # Confirm all runtime stages are actually referenced by AXIS source, not just staged.
    axis_backend = (root / "app/src/main/java/com/imzyyaxis/launcher/AxisBackend.java").read_text(encoding="utf-8")
    launch_builder = (root / "app/src/main/java/com/imzyyaxis/launcher/MinecraftLaunchSpecBuilder.java").read_text(encoding="utf-8")
    game_activity = (root / "app/src/main/java/com/imzyyaxis/launcher/AxisGameSurfaceActivity.java").read_text(encoding="utf-8")
    jvm_host = (root / "app/src/main/java/com/imzyyaxis/launcher/AxisJvmHost.java").read_text(encoding="utf-8")
    session_host = (root / "app/src/main/java/com/imzyyaxis/launcher/AxisEmbeddedGameHost.java").read_text(encoding="utf-8")
    game_bootstrap = (root / "axis-runtime-bridge/src/main/java/com/imzyyaxis/runtime/AxisGameBootstrap.java").read_text(encoding="utf-8")
    native_host = (root / "app/src/main/cpp/axis_embedded_jvm.cpp").read_text(encoding="utf-8")
    for marker in ("AxisAmethystBackendInstaller.installGlfwStub", "AxisAmethystBackendInstaller.verifyNativeLibraries", "amethystGlfwStubJar", "AxisJvmHost.resolveRenderer", "AxisJvmHost.buildEmbeddedGameArguments"):
        if marker not in axis_backend:
            errors.append(f"AXIS launch preflight is not connected to the Amethyst bridge: {marker}")
    for marker in ("androidGlfwStubJar", "org/lwjgl/glfw/GLFW.class", "classpathEntries.add(androidGlfwStubJar.getCanonicalPath())"):
        if marker not in launch_builder:
            errors.append(f"Minecraft JLI classpath does not include the Android GLFW stub: {marker}")
    jre_utils = (root / "app/src/main/java/net/kdt/pojavlaunch/utils/JREUtils.java").read_text(encoding="utf-8")
    if 'System.loadLibrary("exithook")' not in jre_utils or jre_utils.index('System.loadLibrary("exithook")') > jre_utils.index("CallbackBridge.ensureLoaded()"):
        raise RuntimeError("Amethyst exit hook must load before the PojavExec GLFW bridge")
    for marker in ("CallbackBridge.ensureLoaded()", "JREUtils.setLdLibraryPath(buildNativeLinkerSearchPath(nativeDir, runtimeRoot))", "JREUtils.setupBridgeWindow(surface)", "AxisNativeEngine.launchEmbeddedJvm", "AxisAmethystBackendInstaller.verifyGameRuntimeLibraries(nativeDir, renderer)", '.put("stage", "jvm-starting")'):
        if marker not in game_activity:
            errors.append(f"Android Surface/JNI/JLI lifecycle is not connected: {marker}")
    for marker in ("createSession(Context context)", "writeRequest(SessionFiles files", "files.status.getAbsolutePath()"):
        if marker not in session_host:
            errors.append(f"Game launch status cannot be passed into the child-JVM bootstrap: {marker}")
    for marker in ("static String resolveRenderer(", "static String[] buildEmbeddedGameArguments(", '"com.imzyyaxis.runtime.AxisGameBootstrap"', "axis.game.statusFile="):
        if marker not in jvm_host:
            errors.append(f"Minecraft JLI argument construction is missing the integrated bootstrap: {marker}")
    for marker in ('System.load(requireNative(nativeDirectory, "liblwjgl.so")', 'System.load(requireNative(nativeDirectory, "liblwjgl_opengl.so")', 'System.load(requireNative(nativeDirectory, "libopenal.so")', 'Class.forName("org.lwjgl.glfw.CallbackBridge", true, loader)', 'Class.forName(args[0], true, loader)'):
        if marker not in game_bootstrap:
            errors.append(f"Minecraft bootstrap does not initialize the native runtime and GLFW bridge: {marker}")
    for marker in ('"AMETHYST_RENDERER", "opengles_mobileglues"', '"AMETHYST_RENDERER", "opengles2"', 'dlopen(rendererPath.c_str(), RTLD_NOW | RTLD_GLOBAL)'):
        if marker not in native_host:
            errors.append(f"JLI native renderer environment/loader is missing: {marker}")

    # Branding/UI must remain AXIS-owned; no upstream launcher Activity is merged.
    html = (root / "app/src/main/assets/index.html").read_text(encoding="utf-8")
    if "AXIS" not in html or "Amethyst Launcher" in html or "PojavLauncher" in html:
        errors.append("Launcher UI branding changed or upstream launcher UI text was imported")
    return errors

def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--project-root", type=Path, default=Path(__file__).resolve().parents[1])
    parser.add_argument(
        "--source-only",
        action="store_true",
        help="verify AXIS source wiring/branding without CI-generated upstream JAR/.so artifacts",
    )
    args = parser.parse_args()
    errors = verify(args.project_root, require_built_artifacts=not args.source_only)
    if errors:
        for error in errors:
            print(f"ERROR: {error}", file=sys.stderr)
        return 1
    print("Amethyst Android GLFW/JNI backend package and AXIS launch wiring: PASS")
    return 0

if __name__ == "__main__":
    raise SystemExit(main())
