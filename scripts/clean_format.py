#!/usr/bin/env python3
"""Remove trailing whitespace and collapse repeated blank lines in project sources."""

from __future__ import annotations

import argparse
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SUFFIXES = {
    ".java", ".js", ".css", ".html", ".xml", ".gradle", ".properties",
    ".pro", ".yml", ".yaml", ".py", ".md", ".bat", ".sh",
    ".json", ".cmake", ".txt", ".kts", ".toml",
}
# Do not rewrite or enforce AXIS formatting rules on vendored/upstream sources.
# GitHub Actions checks out pinned LWJGL under third_party/ before this check.
# third_party_licenses holds upstream license texts copied verbatim into the app
# assets (for example Amethyst's LGPL-3.0 LICENSE); they must stay byte-for-byte.
EXCLUDED_PARTS = {".git", ".gradle", "build", "dist", "third_party", "third_party_licenses", "vendor"}

def collect_files(root: Path = ROOT) -> list[Path]:
    files: list[Path] = []
    for path in root.rglob("*"):
        if not path.is_file() or path.suffix.lower() not in SUFFIXES:
            continue
        if any(part in EXCLUDED_PARTS for part in path.relative_to(root).parts):
            continue
        files.append(path)
    return sorted(files)

def normalize(path: Path) -> str:
    original = path.read_text(encoding="utf-8")
    lines = [line.rstrip() for line in original.splitlines()]
    output: list[str] = []
    blank_count = 0
    for line in lines:
        if not line.strip():
            blank_count += 1
            if blank_count <= 1:
                output.append("")
        else:
            blank_count = 0
            output.append(line)
    return "\n".join(output).rstrip() + "\n"

def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    mode = parser.add_mutually_exclusive_group(required=True)
    mode.add_argument("--fix", action="store_true", help="rewrite source files")
    mode.add_argument("--check", action="store_true", help="fail if formatting needs cleanup")
    args = parser.parse_args()

    changed: list[Path] = []
    for path in collect_files():
        before = path.read_text(encoding="utf-8")
        after = normalize(path)
        if before == after:
            continue
        changed.append(path)
        if args.fix:
            path.write_text(after, encoding="utf-8", newline="\n")
            print("DIBERSIHKAN:", path.relative_to(ROOT))
        else:
            print("PERLU DIBERSIHKAN:", path.relative_to(ROOT))

    if args.check and changed:
        print(f"Format check gagal: {len(changed)} file perlu dibersihkan.", file=sys.stderr)
        return 1
    if args.check:
        print("Format check OK: trailing whitespace dan baris kosong berlebih tidak ditemukan.")
    elif not changed:
        print("Tidak ada perubahan format.")
    return 0

if __name__ == "__main__":
    raise SystemExit(main())
