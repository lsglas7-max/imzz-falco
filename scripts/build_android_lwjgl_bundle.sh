#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
SOURCE_DIR="${1:-$ROOT/third_party/lwjgl3-android}"
EXPECTED_COMMIT="6a564a8b4b1438699e9d7ccb42548e4ba454fd30"
LWJGL_VERSION="3.3.3"
OUTPUT="$ROOT/app/src/main/assets/runtime/axis-lwjgl-android-${LWJGL_VERSION}-arm64.zip"

if [[ ! -d "$SOURCE_DIR/.git" ]]; then
  echo "Pinned LWJGL source checkout is missing: $SOURCE_DIR" >&2
  exit 2
fi
ACTUAL_COMMIT="$(git -C "$SOURCE_DIR" rev-parse HEAD)"
if [[ "$ACTUAL_COMMIT" != "$EXPECTED_COMMIT" ]]; then
  echo "LWJGL source pin mismatch: expected $EXPECTED_COMMIT, got $ACTUAL_COMMIT" >&2
  exit 3
fi

: "${ANDROID_NDK_HOME:=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}/ndk/28.2.13676358}"
: "${JAVA8_HOME:=${JAVA_HOME:-}}"
if [[ ! -d "$ANDROID_NDK_HOME" ]]; then
  echo "Android NDK 28.2.13676358 is required: $ANDROID_NDK_HOME" >&2
  exit 4
fi
if [[ -z "$JAVA8_HOME" || ! -x "$JAVA8_HOME/bin/javac" ]]; then
  echo "A Java 8 JDK is required to build the pinned LWJGL Android natives." >&2
  exit 5
fi
JAVA8_VERSION="$("$JAVA8_HOME/bin/javac" -version 2>&1)"
if [[ "$JAVA8_VERSION" != javac\ 1.8.* ]]; then
  echo "The LWJGL Android build requires javac 1.8, found: $JAVA8_VERSION" >&2
  exit 6
fi

export ANDROID_NDK_HOME
export LWJGL_BUILD_ARCH=arm64
export JAVA8_HOME
# The upstream script uses `yes | ant`; coreutils can print a harmless Broken pipe
# after Ant finishes reading. Keep that noise out of CI without changing the pinned source.
YES_WRAPPER="$(mktemp -d)"
trap 'rm -rf "$YES_WRAPPER"' EXIT
cat > "$YES_WRAPPER/yes" <<'YES_EOF'
#!/usr/bin/env bash
exec /usr/bin/yes "$@" 2>/dev/null
YES_EOF
chmod 700 "$YES_WRAPPER/yes"
# The upstream Ant build downloads its Java dependencies (for example jsr305) from
# Maven Central, which sometimes answers 429/5xx to GitHub-hosted runners. Retry only
# those network failures; the last attempt switches to Google's official Maven Central
# mirror (identical artifacts) in case repo.maven.apache.org keeps refusing the runner.
export AXIS_RETRY_BASE_DELAY="${AXIS_RETRY_BASE_DELAY:-30}"
export AXIS_RETRY_FINAL_HOOK='grep -rlE --include=*.xml --include=*.bash --include=*.sh "repo[0-9]*\.maven\.apache\.org/maven2" . | xargs -r sed -i -E "s#https?://repo[0-9]*\.maven\.apache\.org/maven2#https://maven-central.storage-download.googleapis.com/maven2#g"'
pushd "$SOURCE_DIR" >/dev/null
bash "$ROOT/scripts/ci_retry_network.sh" 4 -- \
  env PATH="$YES_WRAPPER:$PATH" bash ci_build_android.bash
popd >/dev/null

OUTPUT_DIR="$SOURCE_DIR/bin/out"
if [[ ! -d "$OUTPUT_DIR" ]]; then
  echo "LWJGL Android build did not create bin/out." >&2
  exit 7
fi

find_one() {
  local name="$1"
  find "$OUTPUT_DIR" -type f -name "$name" -print -quit
}

ARGS=(--output "$OUTPUT" --lwjgl-major 3 --lwjgl-version "$LWJGL_VERSION" --min-android-api 26)
CORE="$(find_one liblwjgl.so)"
[[ -n "$CORE" ]] || { echo "Missing liblwjgl.so from Android build." >&2; exit 8; }
ARGS+=(--library "core=$CORE")

# The pinned LWJGL fork emits core + opengl JNI modules. OpenAL is NOT a
# liblwjgl_openal.so module: LWJGL's Java OpenAL binding loads OpenAL Soft
# directly as libopenal.so, which AXIS builds separately through app CMake.
# GLFW is also a separate Android platform library (libglfw.so), not a
# liblwjgl_glfw.so artifact from this Ant build.
for MODULE in opengl; do
  FILE="$(find_one "liblwjgl_${MODULE}.so")"
  [[ -n "$FILE" ]] || { echo "Missing required Android LWJGL module: liblwjgl_${MODULE}.so" >&2; exit 9; }
  ARGS+=(--library "$MODULE=$FILE")
done
GLFW_JNI="$(find_one liblwjgl_glfw.so)"
if [[ -n "$GLFW_JNI" ]]; then
  ARGS+=(--library "glfw=$GLFW_JNI")
else
  echo "INFO: Android GLFW is a separate platform/stub dependency; no LWJGL GLFW JNI .so was emitted by this pinned build."
fi

while IFS= read -r FILE; do
  BASE="$(basename "$FILE")"
  MODULE="${BASE#liblwjgl_}"
  MODULE="${MODULE%.so}"
  case "$MODULE" in glfw|opengl|openal) continue ;; esac
  if [[ "$MODULE" =~ ^[a-z0-9_-]{1,32}$ ]]; then
    ARGS+=(--library "$MODULE=$FILE")
  fi
done < <(find "$OUTPUT_DIR" -type f -name 'liblwjgl_*.so' | sort)

mkdir -p "$(dirname "$OUTPUT")"
python3 "$ROOT/scripts/package_android_lwjgl_bundle.py" "${ARGS[@]}"
sha256sum "$OUTPUT"
echo "Packaged Android/Bionic ARM64 LWJGL $LWJGL_VERSION bundle: $OUTPUT"
