#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
cd "$ROOT"
mkdir -p "$TMP/classes"
javac --release 17 -Xlint:all,-options -Werror -d "$TMP/classes" \
  tests/mojang_installer_stubs/org/json/JSONObject.java \
  tests/mojang_installer_stubs/org/json/JSONArray.java \
  tests/mojang_installer_stubs/com/imzyyaxis/launcher/MinecraftRuntimeProfile.java \
  tests/mojang_installer_stubs/com/imzyyaxis/launcher/MinecraftLaunchSpecBuilder.java \
  app/src/main/java/com/imzyyaxis/launcher/MojangGameInstaller.java \
  tests/mojang_installer/MojangRangeResumeIntegrationTest.java \
  tests/mojang_installer/MojangInstallEstimatePartialCacheTest.java
java -cp "$TMP/classes" com.imzyyaxis.launcher.MojangRangeResumeIntegrationTest
java -cp "$TMP/classes" com.imzyyaxis.launcher.MojangInstallEstimatePartialCacheTest
