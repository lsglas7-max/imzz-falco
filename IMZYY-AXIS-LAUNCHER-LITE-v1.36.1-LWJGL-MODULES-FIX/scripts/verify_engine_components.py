#!/usr/bin/env python3
"""Verify AXIS's selectively adopted native engine source pins and CMake wiring."""
from __future__ import annotations

import json
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
CMAKE = (ROOT / "app/src/main/cpp/CMakeLists.txt").read_text(encoding="utf-8")
LOCK = json.loads((ROOT / "native-stack/STACK_LOCK.json").read_text(encoding="utf-8"))
EXPECTED = {
    "mojoexec-android-driver-loader": "9ec4b836e93900135bad823eaac16ebc81cf6b98",
    "glfw-android-reference": "7a6c6ceb51f20cd0db84dec2914ac1a0237051f6",
}

for component_id, commit in EXPECTED.items():
    item = next((row for row in LOCK["components"] if row.get("id") == component_id), None)
    if (
        item is None
        or item.get("pin") != commit
        or item.get("pinType") != "git-commit"
        or not item.get("buildFromSource")
    ):
        raise SystemExit(f"Native engine lock is missing immutable source pin: {component_id}")
    if commit not in CMAKE:
        raise SystemExit(f"CMake does not fetch locked native engine component: {component_id}")

for marker in (
    "FetchContent_Declare(axis_mojoexec_source",
    "FetchContent_Declare(axis_android_glfw_source",
    "GLFW_BUILD_ANDROID ON",
    "GLFW_BUILD_X11 OFF",
    "GLFW_BUILD_WAYLAND OFF",
    "target_link_libraries(glfw PRIVATE android log mojoexec dl m)",
    "OUTPUT_NAME axis_mojo_glfw",
    "add_dependencies(axisengine mobileglues GL mojoexec glfw linkerhook fopenhook)",
    "axis-mojoexec-source-revision.txt",
    "axis-android-glfw-source-revision.txt",
):
    if marker not in CMAKE:
        raise SystemExit("Missing native engine CMake integration marker: " + marker)

for forbidden in ("Amethyst-Android", "FlameLauncher"):
    if forbidden.lower() in CMAKE.lower():
        raise SystemExit("A prohibited full launcher dependency was added: " + forbidden)

shim = ROOT / "app/src/main/cpp/mojoexec-compat/paths.h"
if not shim.is_file() or "declares no API" not in shim.read_text(encoding="utf-8"):
    raise SystemExit("MojoExec legacy include compatibility shim is missing or unexpected")

mojo_java = (ROOT / "app/src/main/java/git/artdeell/mojoexec/MojoExec.java").read_text(encoding="utf-8")
glfw_java = (ROOT / "app/src/main/java/git/artdeell/dnbootstrap/glfw/GLFW.java").read_text(encoding="utf-8")
glfw_cursor = ROOT / "app/src/main/java/git/artdeell/dnbootstrap/glfw/GLFWCursor.java"
for marker in ("native boolean prepareEgl", "native void configureCustomVulkanDriver", "native void preloadVulkan", "native void setUseBigCoreAffinity"):
    if marker not in mojo_java:
        raise SystemExit("MojoExec JNI Java binding is missing: " + marker)
for marker in ("native void initialize()", "native void nativeSurfaceCreated(Surface surface)", "native void nativeSurfaceDestroyed()", "native boolean sendRawKeyEvent", "native void nativeNotifyGamepadConnected()"):
    if marker not in glfw_java:
        raise SystemExit("Android GLFW JNI Java binding is missing: " + marker)
if not glfw_cursor.is_file():
    raise SystemExit("Android GLFW cursor bridge type is missing")
licenses = ROOT / "app/src/main/assets/third_party_licenses"
mojo_license = (licenses / "MOJOEXEC-MIT.txt").read_text(encoding="utf-8")
glfw_license = (licenses / "GLFW-ZLIB.txt").read_text(encoding="utf-8")
if "Copyright (c) 2026 Maksim Belov" not in mojo_license or "permission notice shall be included" not in mojo_license.lower():
    raise SystemExit("MojoExec MIT license notice is incomplete")
if "Copyright (c) 2002-2006 Marcus Geelnard" not in glfw_license or "Camilla Löwy" not in glfw_license:
    raise SystemExit("GLFW zlib license notice is incomplete")

if 'System.loadLibrary("axis_mojo_glfw")' not in glfw_java:
    raise SystemExit("AXIS diagnostic GLFW Java adapter does not load the collision-safe native library")

print("AXIS native engine components: PASS (pinned MojoExec + isolated diagnostic GLFW source wiring)")
