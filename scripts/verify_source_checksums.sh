#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
MANIFEST="$ROOT/SOURCE-FILES.sha256"

if [[ ! -s "$MANIFEST" ]]; then
  echo "SOURCE-FILES.sha256 is missing or empty: $MANIFEST" >&2
  exit 2
fi

cd "$ROOT"
sha256sum --check --strict "$MANIFEST"
echo "AXIS source checksum verification: PASS"
