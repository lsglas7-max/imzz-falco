#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
LEGACY="$ROOT/app/src/main/java/com/imzyyknox/gameturbo/PixelRenderEngine.java"

if [ -f "$LEGACY" ]; then
  rm -f "$LEGACY"
  echo "Removed obsolete PixelRenderEngine.java"
else
  echo "No obsolete PixelRenderEngine.java found"
fi

if find "$ROOT/app/src/main/java" -type f -name 'PixelRenderEngine.java' -print -quit | grep -q .; then
  echo "ERROR: obsolete PixelRenderEngine.java still exists" >&2
  exit 1
fi

echo "Legacy pixel renderer cleanup complete."
