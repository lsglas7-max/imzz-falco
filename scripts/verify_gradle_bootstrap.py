#!/usr/bin/env python3
"""Check that both custom Gradle bootstraps match the locked Android toolchain."""

from __future__ import annotations

import re
import sys
from pathlib import Path

# Minimum Gradle versions documented by Android Gradle Plugin release notes.
AGP_MIN_GRADLE = {
    "9.5": (9, 6, 0),
    "9.4": (9, 6, 0),
    "9.3": (9, 5, 0),
    "9.2": (9, 4, 1),
    "9.1": (9, 3, 1),
    "9.0": (9, 1, 0),
}

def fail(message: str) -> None:
    raise ValueError(message)

def version_tuple(value: str) -> tuple[int, int, int]:
    match = re.fullmatch(r"(\d+)\.(\d+)\.(\d+)", value.strip())
    if not match:
        fail(f"Invalid semantic version: {value!r}")
    return tuple(int(part) for part in match.groups())

def parse_properties(source: str) -> dict[str, str]:
    values: dict[str, str] = {}
    for line in source.splitlines():
        line = line.strip()
        if not line or line.startswith(("#", "!")) or "=" not in line:
            continue
        key, value = line.split("=", 1)
        values[key.strip()] = value.strip()
    return values

def validate_project(root: Path) -> tuple[str, str, str]:
    def read(relative: str) -> str:
        path = root / relative
        if not path.is_file():
            fail(f"Required build file is missing: {relative}")
        return path.read_text(encoding="utf-8")

    properties = parse_properties(read("gradle/wrapper/gradle-wrapper.properties"))
    distribution_url = properties.get("distributionUrl", "").replace("\\:", ":")
    checksum = properties.get("distributionSha256Sum", "").lower()
    version_match = re.search(r"/gradle-(\d+\.\d+\.\d+)-bin\.zip$", distribution_url)
    if not distribution_url.startswith("https://services.gradle.org/distributions/") or not version_match:
        fail("Gradle distribution URL must point to a pinned official binary distribution")
    gradle_version = version_match.group(1)
    if not re.fullmatch(r"[0-9a-f]{64}", checksum):
        fail("Gradle distribution SHA-256 must contain exactly 64 lowercase hexadecimal characters")

    unix = read("gradlew")
    unix_version = re.search(r'^GRADLE_VERSION="([0-9.]+)"$', unix, re.MULTILINE)
    unix_checksum = re.search(r'^GRADLE_SHA256="([0-9a-f]{64})"$', unix, re.MULTILINE)
    if not unix_version or not unix_checksum:
        fail("Unix Gradle bootstrap does not declare a version and SHA-256 pin")
    if unix_version.group(1) != gradle_version or unix_checksum.group(1) != checksum:
        fail("Unix Gradle bootstrap does not match gradle-wrapper.properties")
    for marker in ("--fail", "--location", "--retry-all-errors", "sha256sum", "unzip -q", "bin/gradle", "trap cleanup_gradle_staging EXIT"):
        if marker not in unix:
            fail(f"Unix Gradle bootstrap is missing a safety check: {marker}")

    windows = read("gradlew.bat")
    windows_version = re.search(r'^set "GRADLE_VERSION=([0-9.]+)"$', windows, re.MULTILINE | re.IGNORECASE)
    windows_checksum = re.search(r'^set "GRADLE_SHA256=([0-9a-f]{64})"$', windows, re.MULTILINE | re.IGNORECASE)
    if not windows_version or not windows_checksum:
        fail("Windows Gradle bootstrap does not declare a version and SHA-256 pin")
    if windows_version.group(1) != gradle_version or windows_checksum.group(1).lower() != checksum:
        fail("Windows Gradle bootstrap does not match gradle-wrapper.properties")
    for marker in ("Get-FileHash -Algorithm SHA256", "Expand-Archive", "gradle.bat", "finally"):
        if marker not in windows:
            fail(f"Windows Gradle bootstrap is missing a safety check: {marker}")

    root_gradle = read("build.gradle")
    agp_match = re.search(r"com\.android\.application'\s+version\s+'([0-9.]+)'", root_gradle)
    if not agp_match:
        fail("Android Gradle Plugin version is not pinned in build.gradle")
    agp_version = agp_match.group(1)
    agp_key = ".".join(agp_version.split(".")[:2])
    minimum = AGP_MIN_GRADLE.get(agp_key)
    if minimum is None:
        fail(f"No reviewed Gradle compatibility floor is recorded for AGP {agp_version}")
    if version_tuple(gradle_version) < minimum:
        fail(f"Gradle {gradle_version} is below the AGP {agp_version} minimum {'.'.join(map(str, minimum))}")

    app_gradle = read("app/build.gradle")
    if "JavaVersion.VERSION_17" not in app_gradle:
        fail("Android app Java compatibility must stay on Java 17")
    workflow = read(".github/workflows/android.yml")
    if "java-version: '17'" not in workflow or "./gradlew --no-daemon --version" not in workflow:
        fail("GitHub Actions must install JDK 17 and verify the pinned Gradle distribution")
    return gradle_version, agp_version, checksum

def main() -> int:
    root = Path(__file__).resolve().parents[1]
    try:
        gradle_version, agp_version, checksum = validate_project(root)
    except (OSError, ValueError) as error:
        print(f"Gradle bootstrap verification FAILED: {error}", file=sys.stderr)
        return 1
    print(f"Gradle bootstrap verification OK: Gradle {gradle_version}, AGP {agp_version}")
    print(f"Official distribution SHA-256 pin: {checksum}")
    return 0

if __name__ == "__main__":
    raise SystemExit(main())
