#!/usr/bin/env python3
"""Remove known Game Turbo leftovers from the IMZYY AXIS Launcher workspace.

This is deliberately allow-listed: it only removes the legacy package and the
three obsolete files identified in the AXIS build diagnostics. It refuses to
run unless the current workspace identifies itself as IMZYY AXIS Launcher.
"""

from __future__ import annotations

import argparse
import re
import shutil
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
LEGACY_PACKAGE = Path("app/src/main/java/com/imzyyknox/gameturbo")
LEGACY_FILES = (
    Path("RECOVERY-V10-CHANGELOG.md"),
    Path("scripts/prepare-imzyy.py"),
    Path("scripts/test-integration.py"),
)

def validate_axis_workspace(root: Path) -> None:
    gradle_file = root / "app/build.gradle"
    manifest_file = root / "app/src/main/AndroidManifest.xml"
    if not gradle_file.is_file() or not manifest_file.is_file():
        raise RuntimeError("Identitas project tidak valid: app/build.gradle atau AndroidManifest.xml tidak ditemukan.")

    gradle_text = gradle_file.read_text(encoding="utf-8")
    manifest_text = manifest_file.read_text(encoding="utf-8")
    if not re.search(r"\bapplicationId\s+['\"]com\.imzyyaxis\.launcher['\"]", gradle_text):
        raise RuntimeError("Pembersihan dibatalkan: applicationId bukan com.imzyyaxis.launcher.")
    if 'android:label="IMZYY AXIS LAUNCHER LITE"' not in manifest_text:
        raise RuntimeError("Pembersihan dibatalkan: label aplikasi bukan IMZYY AXIS LAUNCHER LITE.")

def find_legacy_paths(root: Path) -> list[Path]:
    candidates = [root / LEGACY_PACKAGE, *(root / rel for rel in LEGACY_FILES)]
    return [path for path in candidates if path.exists()]

def clean_legacy_paths(root: Path, *, apply: bool) -> int:
    validate_axis_workspace(root)
    stale = find_legacy_paths(root)
    if not stale:
        print("Legacy cleanup OK: tidak ada sisa file Game Turbo yang dikenal.")
        return 0

    if not apply:
        for path in stale:
            print("SISA LEGACY:", path.relative_to(root))
        print(f"Pemeriksaan gagal: ditemukan {len(stale)} sisa path legacy. Jalankan dengan --fix.", file=sys.stderr)
        return 1

    for path in stale:
        if path.is_dir():
            shutil.rmtree(path)
        else:
            path.unlink()
        print("DIHAPUS:", path.relative_to(root))

    print("Legacy cleanup OK: hanya sisa path legacy yang diketahui dihapus.")
    return 0

def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    mode = parser.add_mutually_exclusive_group(required=True)
    mode.add_argument("--fix", action="store_true", help="remove the allow-listed legacy paths")
    mode.add_argument("--check", action="store_true", help="fail if an allow-listed legacy path remains")
    args = parser.parse_args()
    try:
        return clean_legacy_paths(ROOT, apply=args.fix)
    except (OSError, RuntimeError) as error:
        print(f"Legacy cleanup error: {error}", file=sys.stderr)
        return 2

if __name__ == "__main__":
    raise SystemExit(main())
