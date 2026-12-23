#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
MAIN="$ROOT/app/src/main/java/com/netro/launcher/MainActivity.kt"
HUD="$ROOT/app/src/main/java/com/netro/launcher/NetroAccessibilityService.kt"
PROFILES="$ROOT/app/src/main/java/com/netro/launcher/NetroProfileStore.kt"
MANIFEST="$ROOT/app/src/main/AndroidManifest.xml"
SERVICE_XML="$ROOT/app/src/main/res/xml/netro_accessibility_service.xml"
ICON="$ROOT/app/src/main/res/drawable/ic_netro_launcher.xml"
GRADLE="$ROOT/app/build.gradle.kts"

fail() { printf 'FAIL: %s\n' "$1" >&2; exit 1; }
pass() { printf 'PASS: %s\n' "$1"; }

for file in "$MAIN" "$HUD" "$PROFILES" "$MANIFEST" "$SERVICE_XML" "$ICON"; do
  [[ -f "$file" ]] || fail "required source file missing: $file"
done
pass "required Android source, icon and service files exist"

grep -q 'versionCode = 6' "$GRADLE" || fail "versionCode is not 6"
grep -q 'versionName = "1.4.0"' "$GRADLE" || fail "versionName is not 1.4.0"
grep -q 'Developer By Imzyy' "$MAIN" || fail "Developer By Imzyy credit missing"
grep -q 'android:icon="@drawable/ic_netro_launcher"' "$MANIFEST" || fail "launcher icon not assigned"
pass "v1.4.0 metadata, app icon and Imzyy developer credit are present"

grep -q 'private fun isIndonesian()' "$MAIN" || fail "language selector missing"
grep -q 'private fun toggleLanguage()' "$MAIN" || fail "language toggle missing"
grep -q 'getString(languageKey, "id")' "$MAIN" || fail "Indonesian default missing"
grep -q 'private fun pageGuide()' "$MAIN" || fail "in-app guide missing"
pass "Indonesian default, English toggle and feature guide are present"

grep -q 'android:canPerformGestures="true"' "$SERVICE_XML" || fail "gesture capability missing"
grep -q 'android:canRetrieveWindowContent="false"' "$SERVICE_XML" || fail "window-content retrieval must remain disabled"
grep -q 'android:accessibilityEventTypes="typeWindowStateChanged"' "$SERVICE_XML" || fail "accessibility event filter should avoid self-triggered windowsChanged events"
grep -q 'android:name=".NetroAccessibilityService"' "$MANIFEST" || fail "accessibility service not registered"
grep -q 'private fun addUtilityPanel()' "$HUD" || fail "floating game utility panel missing"
grep -q 'private fun toggleUtilityPanel()' "$HUD" || fail "utility panel toggle missing"
grep -q 'TYPE_WINDOW_STATE_CHANGED' "$HUD" || fail "game foreground detection missing"
grep -q 'val utilityControls = NetroControls.allItems(prefs)' "$HUD" || fail "custom skill controls missing from floating utility"
grep -q 'fpsStatusText' "$HUD" || fail "display refresh / FPS status missing"
pass "Minecraft foreground utility panel, 12 calibrated actions and display refresh label are present"

for id in offhand freelook camera drop inventory jump sneak sprint swap chat hotbar_prev hotbar_next; do
  grep -q "Control(\"$id\"" "$HUD" || fail "base control id $id missing"
done
grep -q 'fun addCustomControl(' "$HUD" || fail "custom skill button builder missing"
grep -q 'fun allItems(' "$HUD" || fail "dynamic control list missing"
grep -q 'NetroControls.allItems(prefs)' "$PROFILES" || fail "custom buttons are not saved in profiles"
pass "12 base controls, custom skill buttons and profile persistence are present"

grep -q 'createMcaddonScaffold' "$MAIN" || fail "Java-to-Bedrock starter add-on generator missing"
grep -q 'terrain_texture.json' "$MAIN" || fail "Java block texture atlas generation missing"
grep -q 'item_texture.json' "$MAIN" || fail "Java item texture atlas generation missing"
grep -q 'NETRO-SKILL-PORTING-GUIDE.txt' "$MAIN" || fail "Bedrock skill porting guide missing"
grep -q 'shader GLSL' "$MAIN" || fail "shader conversion limitation report missing"
pass "Java PNG extraction, Bedrock texture atlases and honest behavior-pack scaffolding are present"

grep -q 'inspectPackFile' "$MAIN" || fail "pack manifest inspection missing"
grep -q 'computeSha256' "$MAIN" || fail "SHA-256 verification missing"
grep -q 'duplicateUuids' "$MAIN" || fail "duplicate UUID validation missing"
grep -q 'pack_import_history' "$MAIN" || fail "pack history missing"
grep -q 'queryIntentActivities' "$MAIN" || fail "Minecraft package discovery missing"
if grep -q 'QUERY_ALL_PACKAGES' "$MANIFEST"; then fail "broad installed-app permission must not be requested"; fi
pass "pack inspection, SHA-256, import history and scoped game discovery remain present"

python - "$MANIFEST" "$SERVICE_XML" "$ICON" <<'PY'
import sys
import xml.etree.ElementTree as ET
for path in sys.argv[1:]:
    ET.parse(path)
print("PASS: AndroidManifest.xml, accessibility XML and launcher icon vector are well-formed")
PY

printf '\nNetro Launcher Bedrock v1.4.0 source checks passed.\n'
