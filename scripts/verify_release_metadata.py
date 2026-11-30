#!/usr/bin/env python3
"""Fail closed when AXIS app/module/CI release metadata is out of sync."""
from __future__ import annotations

import argparse
import json
import re
import sys
from pathlib import Path

def read(root: Path, relative: str, errors: list[str]) -> str:
    path = root / relative
    try:
        return path.read_text(encoding="utf-8")
    except (OSError, UnicodeError) as error:
        errors.append(f"Cannot read {relative}: {error}")
        return ""

def collect_errors(root: Path) -> list[str]:
    errors: list[str] = []
    app_gradle = read(root, "app/build.gradle", errors)
    version_code_match = re.search(r"\bversionCode\s+(\d+)", app_gradle)
    version_name_match = re.search(r"\bversionName\s+['\"]([^'\"]+)['\"]", app_gradle)
    if not version_code_match or not version_name_match:
        return errors + ["app/build.gradle is missing versionCode/versionName"]

    version_code = int(version_code_match.group(1))
    version_name = version_name_match.group(1)
    version_match = re.match(r"^(\d+\.\d+\.\d+)-([a-z0-9-]+)$", version_name)
    if not version_match:
        return errors + [f"Unsupported AXIS versionName format: {version_name}"]
    short_version = version_match.group(1)

    for relative in ("axis-runtime-bridge/build.gradle", "axis-desktop/build.gradle"):
        content = read(root, relative, errors)
        found = re.search(r"\bversion\s*=\s*['\"]([^'\"]+)['\"]", content)
        if not found or found.group(1) != short_version:
            errors.append(f"{relative} version must match app version {short_version}")

    stack_text = read(root, "native-stack/STACK_LOCK.json", errors)
    try:
        stack = json.loads(stack_text)
    except json.JSONDecodeError as error:
        errors.append(f"native-stack/STACK_LOCK.json is invalid JSON: {error}")
        stack = {}
    if stack.get("projectVersion") != version_name:
        errors.append("STACK_LOCK projectVersion does not match app versionName")
    if stack.get("versionCode") != version_code:
        errors.append("STACK_LOCK versionCode does not match app versionCode")
    build = stack.get("build", {}) if isinstance(stack, dict) else {}
    if build.get("launcher") != version_name or build.get("versionCode") != version_code:
        errors.append("STACK_LOCK build metadata does not match app version metadata")

    workflow = read(root, ".github/workflows/android.yml", errors)
    expected_workflow_markers = (
        f"Build IMZYY AXIS Launcher Lite v{short_version} APK",
        f"versionCode='{version_code}'",
        f"versionName='{version_name}-debug'",
        f"IMZYY-AXIS-LAUNCHER-LITE-v{short_version}-build-diagnostics",
        f"IMZYY-AXIS-LAUNCHER-LITE-v{short_version}-debug-APK",
        f"axis-desktop-{short_version}.jar",
        f"AXIS version: {version_name} (versionCode {version_code})",
        "python3 scripts/verify_release_metadata.py",
    )
    for marker in expected_workflow_markers:
        if marker not in workflow:
            errors.append(f"GitHub Actions release metadata is missing: {marker}")

    html = read(root, "app/src/main/assets/index.html", errors)
    if f"VERSION {short_version} AXIS MONOCHROME ENGINE EDITION" not in html:
        errors.append("Dashboard hero version label does not match the app release")
    if f"{short_version} <span>•</span> Monochrome Glass Edition" not in html:
        errors.append("Dashboard footer version label does not match the app release")

    runtime_manager = read(root, "app/src/main/java/com/imzyyaxis/launcher/RuntimeArchiveManager.java", errors)
    if f"IMZYY-AXIS-LAUNCHER/{short_version}" not in runtime_manager:
        errors.append("Runtime download User-Agent does not match the app release")

    readme = read(root, "README.md", errors)
    if f"v{short_version}" not in readme:
        errors.append("README does not identify the current app release")
    feature_matrix = read(root, "docs/FEATURE_MATRIX.md", errors)
    if not feature_matrix.startswith(f"# Feature matrix — v{short_version}"):
        errors.append("Feature matrix heading does not match the current app release")
    return errors

def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", type=Path, default=Path(__file__).resolve().parents[1])
    args = parser.parse_args()
    root = args.root.resolve()
    errors = collect_errors(root)
    if errors:
        for error in errors:
            print(f"ERROR: {error}", file=sys.stderr)
        return 1
    print(f"AXIS release metadata synchronized: {root}")
    return 0

if __name__ == "__main__":
    raise SystemExit(main())
