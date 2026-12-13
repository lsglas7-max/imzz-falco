#!/usr/bin/env bash
set -euo pipefail

# Run from the root of ~/imzz-falco after extracting this package.
if [[ ! -f settings.gradle.kts || ! -d app || ! -d softness ]]; then
  echo "ERROR: Jalankan dari root repo imzz-falco setelah ZIP diekstrak."
  exit 1
fi

grep -q 'include(":softness")' settings.gradle.kts || printf '\ninclude(":softness")\n' >> settings.gradle.kts

mkdir -p .github/workflows
if [[ ! -f .github/workflows/build-softness.yml ]]; then
  echo "ERROR: Workflow build-softness.yml tidak ditemukan di paket."
  exit 1
fi

chmod +x INTEGRATE-SOFTNESS.sh
echo "Softness Reboot 1.2.0 terintegrasi sebagai modul terpisah."
echo "Modul app/ (KosmikTurboX) tidak dimodifikasi oleh script ini."
echo "Build lokal: gradle :softness:assembleDebug --no-daemon"
