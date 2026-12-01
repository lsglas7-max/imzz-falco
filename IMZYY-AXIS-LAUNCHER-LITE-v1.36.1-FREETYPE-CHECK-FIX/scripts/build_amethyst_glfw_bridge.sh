#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
UPSTREAM="${1:-$ROOT/third_party/Amethyst-Android}"
EXPECTED_COMMIT="9423d60"
UPSTREAM_LICENSE="LGPL-3.0"
NDK="${ANDROID_NDK_HOME:-${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}/ndk/27.3.13750724}"
READELF="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-readelf"

if [[ ! -d "$UPSTREAM/.git" ]]; then
  echo "Pinned Amethyst source checkout is missing: $UPSTREAM" >&2
  exit 2
fi
ACTUAL_COMMIT="$(git -C "$UPSTREAM" rev-parse HEAD)"
if [[ "$ACTUAL_COMMIT" != "$EXPECTED_COMMIT"* ]]; then
  echo "Amethyst source pin mismatch: expected $EXPECTED_COMMIT, got $ACTUAL_COMMIT" >&2
  exit 3
fi
if [[ ! -x "$READELF" ]]; then
  echo "Android NDK 27.3.13750724 llvm-readelf is missing: $READELF" >&2
  exit 4
fi

chmod +x "$UPSTREAM/gradlew"
(
  cd "$UPSTREAM"
  ./gradlew --no-daemon --max-workers=2 --stacktrace --warning-mode=all --console=plain \
    :jre_lwjgl3glfw:build :app_pojavlauncher:assembleDebug
)

APK="$(find "$UPSTREAM/app_pojavlauncher/build/outputs/apk/debug" -maxdepth 1 -type f -name '*.apk' -print | sort | head -n 1)"
if [[ -z "$APK" || ! -s "$APK" ]]; then
  echo "Amethyst debug APK was not produced in app_pojavlauncher/build/outputs/apk/debug" >&2
  exit 5
fi

python3 "$ROOT/scripts/import_amethyst_glfw_bridge.py" \
  --upstream "$UPSTREAM" \
  --apk "$APK" \
  --readelf "$READELF" \
  --commit "$EXPECTED_COMMIT" \
  --repo-root "$ROOT"

# Fail closed if the import produced an incomplete package.
for version in 3.3.3 3.4.1; do
  test -s "$ROOT/app/src/main/assets/runtime/axis-game-bridge/lwjgl-$version-merged-modules.jar"
done
test -s "$ROOT/app/src/main/assets/runtime/axis-game-bridge/manifest.json"
test -s "$ROOT/app/src/main/jniLibs/arm64-v8a/libpojavexec.so"
test -s "$ROOT/app/src/main/assets/third_party_licenses/AMETHYST-ANDROID-LGPL-3.0.txt"
python3 "$ROOT/scripts/verify_axis_game_bridge.py" --require-generated --root "$ROOT"
echo "AXIS selective Amethyst LWJGL/GLFW/EGL bridge import: PASS"
