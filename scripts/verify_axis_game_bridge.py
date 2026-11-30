#!/usr/bin/env python3
"""Verify AXIS's selective Amethyst LWJGL/GLFW/EGL bridge contract."""
from __future__ import annotations

import argparse
import hashlib
import json
import re
import sys
from pathlib import Path

UPSTREAM = "AngelAuraMC/Amethyst-Android"
PIN_PREFIX = "9423d60"
VERSIONS = ("3.3.3", "3.4.1")

def read(root: Path, relative: str, errors: list[str]) -> str:
    try:
        return (root / relative).read_text(encoding="utf-8")
    except (OSError, UnicodeError) as error:
        errors.append(f"Cannot read {relative}: {error}")
        return ""

def collect_errors(root: Path, require_generated: bool = False) -> list[str]:
    errors: list[str] = []
    callback = read(root, "app/src/main/java/org/lwjgl/glfw/CallbackBridge.java", errors)
    jre_utils = read(root, "app/src/main/java/net/kdt/pojavlaunch/utils/JREUtils.java", errors)
    activity = read(root, "app/src/main/java/com/imzyyaxis/launcher/AxisGameSurfaceActivity.java", errors)
    loader = read(root, "app/src/main/java/com/imzyyaxis/launcher/AxisAndroidGameBridgeAssets.java", errors)
    builder = read(root, "app/src/main/java/com/imzyyaxis/launcher/MinecraftLaunchSpecBuilder.java", errors)
    cmake = read(root, "app/src/main/cpp/CMakeLists.txt", errors)
    mojo_glfw = read(root, "app/src/main/java/git/artdeell/dnbootstrap/glfw/GLFW.java", errors)
    embedded = read(root, "app/src/main/cpp/axis_embedded_jvm.cpp", errors)
    process_host = read(root, "app/src/main/cpp/axis_process_host.cpp", errors)
    importer = read(root, "scripts/import_amethyst_glfw_bridge.py", errors)
    build = read(root, "scripts/build_amethyst_glfw_bridge.sh", errors)
    workflow = read(root, ".github/workflows/android.yml", errors)

    for marker in (
        'System.loadLibrary("pojavexec")',
        "nativeSetUseInputStackQueue(true)",
        "nativeSendKey(int key, int scancode, int action, int modifiers)",
        "nativeSendCursorPos(float x, float y)",
        "nativeSendMouseButton(int button, int action, int modifiers)",
        "accessAndroidClipboard(int type, String copy)",
        "onGrabStateChanged(boolean value)",
        "getAndroidDPI()",
        "notifyLauncher(int type, int[] action)",
    ):
        if marker not in callback:
            errors.append(f"Android CallbackBridge is missing required Amethyst callback contract: {marker}")
    if "setupBridgeWindow(Object surface)" not in jre_utils or "releaseBridgeWindow()" not in jre_utils:
        errors.append("JREUtils must match Amethyst's exact (Ljava/lang/Object;)V setup/release JNI contract")
    if 'System.loadLibrary("pojavexec")' not in jre_utils:
        errors.append("JREUtils must load the native bridge before invoking setupBridgeWindow")
    for marker in ("CallbackBridge.ensureLoaded()", "JREUtils.setupBridgeWindow(surface)",
                   "JREUtils.releaseBridgeWindow()", "CallbackBridge.sendKey(",
                   "CallbackBridge.sendMouseButton(", "CallbackBridge.sendCursorPos(",
                   "CallbackBridge.sendScroll(", "CallbackBridge.sendCodePoint("):
        if marker not in activity:
            errors.append(f"AXIS game Activity does not route input/Surface through the Amethyst bridge: {marker}")
    if '"lwjgl-glfw".equals(artifact)' not in builder or '"lwjgl-opengl".equals(artifact)' not in builder:
        errors.append("Minecraft classpath builder does not selectively replace LWJGL GLFW/OpenGL modules")
    method = re.search(r"private static boolean isReplacedLwjglApiArtifact\(.*?\n    }", builder, re.S)
    if not method:
        errors.append("Cannot locate the LWJGL API artifact replacement selector")
    else:
        selector = method.group(0)
        if '"lwjgl-glfw".equals(artifact)' not in selector or '"lwjgl-opengl".equals(artifact)' not in selector:
            errors.append("Android bridge selector must replace both lwjgl-glfw and lwjgl-opengl")
        if '"lwjgl".equals(artifact)' in selector:
            errors.append("Android bridge must retain Mojang's version-matched lwjgl core JAR")
    if "OUTPUT_NAME axis_mojo_glfw" not in cmake or 'System.loadLibrary("axis_mojo_glfw")' not in mojo_glfw:
        errors.append("AXIS diagnostic Mojo GLFW must use a collision-safe soname distinct from Amethyst GLFW")
    for marker in ('"AMETHYST_RENDERER", "opengles_mobileglues"',
                   '"POJAVEXEC_EGL", "libmobileglues.so"',
                   '"LIBGL_ES", "3"', '"MG_DIR_PATH"'):
        if marker not in embedded:
            errors.append(f"Embedded JLI MobileGlues environment is incomplete: {marker}")
    for marker in ('"AMETHYST_RENDERER", "opengles2"', '"LIBGL_ES", "2"'):
        if marker not in embedded:
            errors.append(f"Embedded JLI GL4ES fallback environment is incomplete: {marker}")
    if 'axis::resolveRenderer(requestedRenderer, nativePath)' not in process_host or "renderer.empty()" not in process_host:
        errors.append("Child-process host must resolve automatic renderer selection and fail closed when no matching library exists")
    if "nativeSha256" not in loader or "sha256(library)" not in loader:
        errors.append("Android bridge asset loader does not validate imported native SHA-256 digests")
    if "MemoryUtil.class" not in loader:
        errors.append("Android bridge JAR verifier does not ensure that the LWJGL core remains separate")
    for marker in (UPSTREAM, PIN_PREFIX, "libpojavexec.so", "3.3.3", "3.4.1", "LGPL-3.0", "llvm-readelf"):
        if marker not in importer + build:
            errors.append(f"Pinned Amethyst importer is missing its expected source/build marker: {marker}")
    for marker in ("AngelAuraMC/Amethyst-Android", "build_amethyst_glfw_bridge.sh",
                   "verify_axis_game_bridge.py --require-generated"):
        if marker not in workflow:
            errors.append(f"GitHub Actions does not build/verify the Amethyst game bridge: {marker}")

    if require_generated:
        asset_root = root / "app/src/main/assets/runtime/axis-game-bridge"
        manifest_path = asset_root / "manifest.json"
        try:
            manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
        except (OSError, json.JSONDecodeError) as error:
            errors.append(f"Generated Amethyst game bridge manifest is missing/invalid: {error}")
            manifest = {}
        if manifest:
            if manifest.get("format") != "AXIS_ANDROID_LWJGL_GLFW_BRIDGE" or manifest.get("abi") != "arm64-v8a":
                errors.append("Generated Amethyst bridge manifest has an unsupported format or ABI")
            if manifest.get("upstream") != UPSTREAM or not re.fullmatch(r"[0-9a-f]{40}", manifest.get("upstreamCommit", "")):
                errors.append("Generated Amethyst bridge source provenance is invalid")
            if not manifest.get("upstreamCommit", "").startswith(PIN_PREFIX):
                errors.append("Generated Amethyst bridge commit differs from the pinned source revision")
            if manifest.get("upstreamLicense") != "LGPL-3.0":
                errors.append("Generated Amethyst bridge license metadata is unexpected")
            native = manifest.get("nativeLibraries", [])
            native_hashes = manifest.get("nativeSha256", {})
            if "libpojavexec.so" not in native or set(native) != set(native_hashes):
                errors.append("Generated native dependency list/hash map is incomplete")
            for name in native:
                native_path = root / "app/src/main/jniLibs/arm64-v8a" / name
                expected = native_hashes.get(name, "")
                if not re.fullmatch(r"[0-9a-f]{64}", expected) or not native_path.is_file():
                    errors.append(f"Generated native bridge library/hash is missing: {name}")
                elif hashlib.sha256(native_path.read_bytes()).hexdigest() != expected:
                    errors.append(f"Generated native bridge library hash mismatch: {name}")
            jars = manifest.get("jars", {})
            for version in VERSIONS:
                item = jars.get(version, {})
                relative = item.get("asset", "")
                jar = root / "app/src/main/assets" / relative
                if not relative.startswith("runtime/axis-game-bridge/") or not jar.is_file():
                    errors.append(f"Generated LWJGL {version} merged bridge JAR is missing")
                    continue
                if jar.stat().st_size != item.get("size") or hashlib.sha256(jar.read_bytes()).hexdigest() != item.get("sha256"):
                    errors.append(f"Generated LWJGL {version} JAR does not match its manifest hash/size")
        if not (root / "app/src/main/assets/third_party_licenses/AMETHYST-ANDROID-LGPL-3.0.txt").is_file():
            errors.append("Amethyst LGPL license notice is not included in APK assets")

    return errors

def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", type=Path, default=Path(__file__).resolve().parents[1])
    parser.add_argument("--require-generated", action="store_true")
    args = parser.parse_args()
    errors = collect_errors(args.root.resolve(), args.require_generated)
    if errors:
        for error in errors:
            print(f"ERROR: {error}", file=sys.stderr)
        return 1
    print("AXIS selective Android LWJGL/GLFW/EGL bridge contract: PASS")
    return 0

if __name__ == "__main__":
    raise SystemExit(main())
