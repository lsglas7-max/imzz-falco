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

# The pinned upstream script verifies the FreeType source tarball with a file name that still
# contains the literal text $BUILD_FREETYPE_VERSION, so sha256sum cannot find the file and the
# script reports "FreeType source SHA-256 mismatch". This wrapper expands that one variable in
# sha256sum arguments and checksum lists. Every hash comparison still runs against the real
# sha256sum; no check is skipped and no other call is altered.
cat > "$YES_WRAPPER/sha256sum" <<'SHA_EOF'
#!/usr/bin/env bash
REAL=/usr/bin/sha256sum
[[ -x "$REAL" ]] || REAL=/bin/sha256sum
VERSION="${BUILD_FREETYPE_VERSION:-2.13.2}"
expand_text() {
  local text="$1"
  text="${text//'$BUILD_FREETYPE_VERSION'/$VERSION}"
  text="${text//'${BUILD_FREETYPE_VERSION}'/$VERSION}"
  printf '%s' "$text"
}
check=0
args=()
temp_files=()
trap 'rm -f "${temp_files[@]}"' EXIT
for arg in "$@"; do
  case "$arg" in
    --check|-c|-[!-]*c*) check=1 ;;
  esac
done
for arg in "$@"; do
  arg="$(expand_text "$arg")"
  if [[ "$check" == 1 && "$arg" != -* && -f "$arg" ]]; then
    expanded="$(mktemp)"
    temp_files+=("$expanded")
    while IFS= read -r line || [[ -n "$line" ]]; do
      printf '%s\n' "$(expand_text "$line")"
    done < "$arg" > "$expanded"
    arg="$expanded"
  fi
  args+=("$arg")
done
if [[ "$check" == 1 ]]; then
  has_file=0
  for arg in "${args[@]}"; do
    [[ "$arg" != -* && -f "$arg" ]] && has_file=1
  done
  if [[ "$has_file" == 0 ]]; then
    expanded="$(mktemp)"
    temp_files+=("$expanded")
    while IFS= read -r line || [[ -n "$line" ]]; do
      printf '%s\n' "$(expand_text "$line")"
    done > "$expanded"
    "$REAL" "${args[@]}" < "$expanded"
    exit $?
  fi
fi
"$REAL" "${args[@]}"
exit $?
SHA_EOF
chmod 700 "$YES_WRAPPER/sha256sum"

export BUILD_FREETYPE_VERSION="${BUILD_FREETYPE_VERSION:-2.13.2}"
BUILD_LOG="${AXIS_LWJGL_BUILD_LOG:-${RUNNER_TEMP:-${TMPDIR:-/tmp}}/axis-lwjgl-build.log}"
mkdir -p "$(dirname "$BUILD_LOG")"
pushd "$SOURCE_DIR" >/dev/null
# Keep the full build log as a CI artifact so a failure can be read without copying it from the screen.
set +e
PATH="$YES_WRAPPER:$PATH" bash ci_build_android.bash 2>&1 | tee "$BUILD_LOG"
BUILD_STATUS="${PIPESTATUS[0]}"
set -e
popd >/dev/null
if [[ "$BUILD_STATUS" -ne 0 ]]; then
  echo "LWJGL Android build failed with exit code $BUILD_STATUS. Last lines of $BUILD_LOG:" >&2
  tail -n 40 "$BUILD_LOG" >&2 || true
  exit "$BUILD_STATUS"
fi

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

echo "LWJGL JNI libraries emitted by the pinned Android build:"
find "$OUTPUT_DIR" -type f -name 'liblwjgl*.so' -printf '  %f\n' | sort
# Minecraft needs stb natives to load textures; jemalloc/tinyfd are optional for AXIS.
for WANT in stb jemalloc tinyfd; do
  if [[ -z "$(find_one "liblwjgl_${WANT}.so")" ]]; then
    echo "::warning::Pinned LWJGL build did not emit liblwjgl_${WANT}.so"
  fi
done

mkdir -p "$(dirname "$OUTPUT")"
python3 "$ROOT/scripts/package_android_lwjgl_bundle.py" "${ARGS[@]}"
sha256sum "$OUTPUT"
echo "Packaged Android/Bionic ARM64 LWJGL $LWJGL_VERSION bundle: $OUTPUT"
