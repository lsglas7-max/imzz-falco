#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
LEGACY="$ROOT/app/src/main/res/xml/accessibility_config.xml"
if [[ -f "$LEGACY" ]]; then
  rm -f "$LEGACY"
  echo "Removed obsolete Accessibility resource: app/src/main/res/xml/accessibility_config.xml"
else
  echo "No obsolete Accessibility resource found."
fi
XML_DIR="$ROOT/app/src/main/res/xml"
if [[ -d "$XML_DIR" ]] && [[ -z "$(find "$XML_DIR" -maxdepth 1 -type f -print -quit)" ]]; then
  rmdir "$XML_DIR" 2>/dev/null || true
fi
