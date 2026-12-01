#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
SOURCE_DIR="${1:-$ROOT/third_party/lwjgl3-android}"
EXPECTED_COMMIT="6a564a8b4b1438699e9d7ccb42548e4ba454fd30"
LWJGL_VERSION="3.3.3"
SHADERC_RELEASE="0.0.2"
SHADERC_ARCHIVE_SHA256="2ce2607ef50315fd9864c3774709bcfdf58a7b82fd12e9d13c6775209dd767cf"
FREETYPE_VERSION="2.13.2"
FREETYPE_ARCHIVE_SHA256="1ac27e16c134a7f2ccea177faba19801131116fd682efc1f5737037c5db224b5"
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

# Pin the prebuilt Shaderc asset used by the pinned Android LWJGL source. The
# upstream script currently points at a mutable `releases/latest` URL, so
# rewrite that one exact download line in the disposable CI checkout and
# verify the downloaded archive before trusting the generated libshaderc.so.
UPSTREAM_BUILD="$SOURCE_DIR/ci_build_android.bash"
python3 - "$UPSTREAM_BUILD" "$SHADERC_RELEASE" "$FREETYPE_ARCHIVE_SHA256" <<'PYSHADERC'
from pathlib import Path
import sys

script = Path(sys.argv[1])
release = sys.argv[2]
freetype_sha256 = sys.argv[3]
text = script.read_text(encoding="utf-8")
old_shaderc = 'wget -nc "https://github.com/AngelAuraMC/shaderc/releases/latest/download/libshaderc-$NDK_ABI.zip"'
new_shaderc = f'wget -nc "https://github.com/AngelAuraMC/shaderc/releases/download/{release}/libshaderc-$NDK_ABI.zip"'
old_freetype = '  wget https://downloads.sourceforge.net/project/freetype/freetype2/$BUILD_FREETYPE_VERSION/freetype-$BUILD_FREETYPE_VERSION.tar.gz'
new_freetype = old_freetype + f"\n  printf '%s  %s\n' '{freetype_sha256}' 'freetype-$BUILD_FREETYPE_VERSION.tar.gz' | sha256sum --check --status || {{ echo 'FreeType 2.13.2 source SHA-256 mismatch.' >&2; exit 1; }}"
# libffi is configured in its source directory. Its --prefix is an install
# destination, not a separate build directory, so do not assume a triplet path.
old_libffi_copy = '  cp libffi/$NDK_TARGET-linux-android$NDK_SUFFIX/.libs/libffi.a $LWJGL_NATIVE/'
new_libffi_copy = "\n".join([
    "  LIBFFI_ARCHIVE=\"$(find libffi -type f -path '*/.libs/libffi.a' -print -quit)\"",
    "  if [ -z \"$LIBFFI_ARCHIVE\" ]; then",
    "    echo \"Android libffi build did not produce a static libffi.a archive.\" >&2",
    "    find libffi -type f -name libffi.a -print >&2",
    "    exit 1",
    "  fi",
    "  cp \"$LIBFFI_ARCHIVE\" \"$LWJGL_NATIVE/\"",
])
if text.count(old_shaderc) != 1:
    raise SystemExit("Pinned LWJGL build script changed: expected exactly one mutable Shaderc latest URL")
if text.count(old_freetype) != 1:
    raise SystemExit("Pinned LWJGL build script changed: expected exactly one FreeType 2.13.2 download line")
if text.count(old_libffi_copy) != 1:
    raise SystemExit("Pinned LWJGL build script changed: expected exactly one libffi archive copy line")
if text.count("  export BUILD_FREETYPE_VERSION=2.13.2") != 1:
    raise SystemExit("Pinned LWJGL build script changed: FreeType must remain exactly 2.13.2")
script.write_text(
    text.replace(old_shaderc, new_shaderc)
        .replace(old_freetype, new_freetype)
        .replace(old_libffi_copy, new_libffi_copy),
    encoding="utf-8",
)
PYSHADERC

# The upstream script downloads these archives into the source checkout root.
SHADERC_ARCHIVE="$SOURCE_DIR/libshaderc-arm64-v8a.zip"

# The upstream script uses `yes | ant`; coreutils can print a harmless Broken pipe
# after Ant finishes reading. Keep that noise out of CI without changing the pinned source.
YES_WRAPPER="$(mktemp -d)"
trap 'rm -rf "$YES_WRAPPER"' EXIT
cat > "$YES_WRAPPER/yes" <<'YES_EOF'
#!/usr/bin/env bash
exec /usr/bin/yes "$@" 2>/dev/null
YES_EOF
chmod 700 "$YES_WRAPPER/yes"
pushd "$SOURCE_DIR" >/dev/null
PATH="$YES_WRAPPER:$PATH" bash ci_build_android.bash
popd >/dev/null

if [[ ! -s "$SHADERC_ARCHIVE" ]]; then
  echo "Pinned Shaderc $SHADERC_RELEASE archive is missing: $SHADERC_ARCHIVE" >&2
  exit 12
fi
printf '%s  %s\n' "$SHADERC_ARCHIVE_SHA256" "$SHADERC_ARCHIVE" | sha256sum --check --status || {
  echo "Pinned Shaderc $SHADERC_RELEASE archive SHA-256 mismatch." >&2
  exit 13
}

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

# Amethyst's pinned LWJGL Android build intentionally keeps these platform
# dependencies outside the JNI module set. Package them beside the LWJGL
# modules so the child JVM can load the exact Bionic libraries it expects.
FREETYPE="$(find_one libfreetype.so)"
SHADERC="$(find_one libshaderc.so)"
[[ -n "$FREETYPE" ]] || { echo "Missing required Android/Bionic dependency: libfreetype.so" >&2; exit 10; }
[[ -n "$SHADERC" ]] || { echo "Missing required Android/Bionic dependency: libshaderc.so" >&2; exit 11; }
ARGS+=(--dependency "$FREETYPE" --dependency "$SHADERC")

mkdir -p "$(dirname "$OUTPUT")"
python3 "$ROOT/scripts/package_android_lwjgl_bundle.py" "${ARGS[@]}"
sha256sum "$OUTPUT"
echo "Packaged Android/Bionic ARM64 LWJGL $LWJGL_VERSION bundle: $OUTPUT"
