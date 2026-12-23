#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
MAIN="$ROOT/app/src/main/java/com/netro/launcher/MainActivity.kt"
HUD="$ROOT/app/src/main/java/com/netro/launcher/NetroAccessibilityService.kt"
PROFILES="$ROOT/app/src/main/java/com/netro/launcher/NetroProfileStore.kt"
MANIFEST="$ROOT/app/src/main/AndroidManifest.xml"
SERVICE_XML="$ROOT/app/src/main/res/xml/netro_accessibility_service.xml"
GRADLE="$ROOT/app/build.gradle.kts"

fail() { printf 'FAIL: %s\n' "$1" >&2; exit 1; }
pass() { printf 'PASS: %s\n' "$1"; }

for file in "$MAIN" "$HUD" "$PROFILES" "$MANIFEST" "$SERVICE_XML"; do
  [[ -f "$file" ]] || fail "required source file missing: $file"
done
pass "required Android source files exist"

grep -q 'versionCode = 4' "$GRADLE" || fail "versionCode is not 4"
grep -q 'versionName = "1.3.0"' "$GRADLE" || fail "versionName is not 1.3.0"
grep -q 'BUILD 1.3.0' "$MAIN" || fail "launcher build label is not 1.3.0"
grep -q 'Developer By Imzyy' "$MAIN" || fail "developer credit missing"
pass "application metadata, launcher label and Imzyy credit match v1.3.0"

grep -q 'android:canPerformGestures="true"' "$SERVICE_XML" || fail "gesture capability missing"
grep -q 'android:canRetrieveWindowContent="false"' "$SERVICE_XML" || fail "window-content retrieval must remain disabled"
grep -q 'android:name=".NetroAccessibilityService"' "$MANIFEST" || fail "accessibility service not registered"
pass "accessibility bridge is registered without window-content retrieval"

for id in offhand freelook camera drop inventory jump sneak sprint swap chat hotbar_prev hotbar_next; do
  grep -q "Control(\"$id\"" "$HUD" || fail "control id $id missing"
done
grep -q 'dispatchGesture' "$HUD" || fail "tap/gesture dispatch missing"
grep -q 'showCalibration' "$HUD" || fail "touch calibration missing"
grep -q 'dispatchJoystickFlick' "$HUD" || fail "directional joystick gesture missing"
grep -q 'private fun releaseJoystick()' "$HUD" || fail "joystick cleanup method missing"
grep -q 'VirtualJoystickView' "$HUD" || fail "virtual joystick view missing"
grep -q 'startJoystickCalibration' "$HUD" || fail "joystick calibration entry missing"
pass "12 touch controls, calibration and virtual joystick code are present"

for token in 'fun create(' 'fun activate(' 'fun rename(' 'fun delete(' 'fun setLayout(' 'KEY_ACTIVE_PROFILE'; do
  grep -Fq "$token" "$PROFILES" || fail "profile feature missing: $token"
done
for layout in classic compact left_handed split; do
  grep -q "Layout(\"$layout\"" "$PROFILES" || fail "HUD layout missing: $layout"
done
grep -q 'showProfileNameDialog' "$MAIN" || fail "profile management UI missing"
grep -q 'RESET HUD POSITIONS' "$MAIN" || fail "layout reset action missing"
pass "saved profiles, rename/load/delete and four HUD presets are present"

grep -q 'inspectPackFile' "$MAIN" || fail "pack manifest inspection missing"
grep -q 'computeSha256' "$MAIN" || fail "SHA-256 verification missing"
grep -q 'duplicateUuids' "$MAIN" || fail "duplicate UUID validation missing"
grep -q 'dependencies' "$MAIN" || fail "dependency inspection missing"
grep -q 'inspectAndReviewPack' "$MAIN" || fail "pack review UI missing"
grep -q 'pack_import_history' "$MAIN" || fail "pack history missing"
grep -q 'chooseMinecraftApk' "$MAIN" || fail "APK selection missing"
pass "manifest validation, hash, dependency data and pack history are present"

grep -q 'queryIntentActivities' "$MAIN" || fail "launcher app discovery query missing"
grep -q 'minecraftMatchScore' "$MAIN" || fail "Minecraft/Bedrock candidate matching missing"
grep -q 'showGameAppPicker(true)' "$MAIN" || fail "manual installed-app picker missing"
grep -q 'active_minecraft_package' "$MAIN" || fail "selected game package persistence missing"
grep -q 'setPackage(activeGamePackage())' "$MAIN" || fail "pack import does not use selected package"
grep -q 'getInstallSourceInfo' "$MAIN" || fail "installer metadata inspection missing"
grep -q 'ACTION_APPLICATION_DETAILS_SETTINGS' "$MAIN" || fail "selected game app settings shortcut missing"
grep -q 'PERFORMANCE LAB' "$MAIN" || fail "performance lab UI missing"
grep -q 'KEY_HUD_SCALE' "$HUD" || fail "HUD scale tuning missing"
grep -q 'KEY_HUD_OPACITY' "$HUD" || fail "HUD opacity tuning missing"
grep -q 'ACTION_DISPLAY_SETTINGS' "$MAIN" || fail "display settings shortcut missing"
if grep -q 'QUERY_ALL_PACKAGES' "$MANIFEST"; then fail "broad installed-app permission must not be requested"; fi
grep -q 'android.intent.action.MAIN' "$MANIFEST" || fail "launcher intent visibility query missing"
grep -q 'android.intent.category.LAUNCHER' "$MANIFEST" || fail "launcher category visibility query missing"
pass "universal launcher-intent detection, manual picker, source metadata and tuning panel are present"

python - "$MANIFEST" "$SERVICE_XML" <<'PY'
import sys
import xml.etree.ElementTree as ET
for path in sys.argv[1:]:
    ET.parse(path)
print("PASS: AndroidManifest.xml and accessibility XML are well-formed")
PY

if command -v sha256sum >/dev/null 2>&1; then
  (cd "$ROOT" && find app scripts -type f -print0 | sort -z | xargs -0 sha256sum >/dev/null)
  pass "source files are readable for checksum generation"
fi

printf '\nNetro Launcher Bedrock v1.3.0 source checks passed.\n'
