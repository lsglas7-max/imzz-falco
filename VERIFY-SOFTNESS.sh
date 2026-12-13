#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
if [[ ! -f CHECKSUMS.sha256 ]]; then
  echo "CHECKSUMS.sha256 tidak ditemukan."
  exit 1
fi
sha256sum -c CHECKSUMS.sha256
echo "Source checksum verification: OK"
