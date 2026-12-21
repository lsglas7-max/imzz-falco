#!/usr/bin/env bash
set -euo pipefail

GRADLE_VERSION="9.9.3"
GRADLE_SHA256="4f2135b741f272acc88c168a52202a0a63fceee0cd61ee753da79694cd2b1e4b"
GRADLE_ROOT="${GRADLE_USER_HOME:-$HOME/.gradle}/imzyy-distributions"
GRADLE_HOME_DIR="${GRADLE_ROOT}/gradle-${GRADLE_VERSION}"
GRADLE_BIN="${GRADLE_HOME_DIR}/bin/gradle"
GRADLE_URL="https://services.gradle.org/distributions/gradle-${GRADLE_VERSION}-bin.zip"

GRADLE_STAGING_DIR=""
cleanup_gradle_staging() {
  if [[ -n "$GRADLE_STAGING_DIR" && -d "$GRADLE_STAGING_DIR" ]]; then
    rm -rf "$GRADLE_STAGING_DIR"
  fi
}

install_gradle() {
  mkdir -p "$GRADLE_ROOT"
  local zip_file actual_sha256
  GRADLE_STAGING_DIR="$(mktemp -d "${GRADLE_ROOT}/.gradle-${GRADLE_VERSION}.XXXXXX")"
  trap cleanup_gradle_staging EXIT
  zip_file="${GRADLE_STAGING_DIR}/gradle-${GRADLE_VERSION}-bin.zip"

  echo "Downloading official Gradle ${GRADLE_VERSION}..."
  if command -v curl >/dev/null 2>&1; then
    curl --fail --location --retry 3 --retry-all-errors --retry-delay 2 \
      --connect-timeout 30 --max-time 1800 "$GRADLE_URL" --output "$zip_file"
  elif command -v wget >/dev/null 2>&1; then
    wget --tries=4 --timeout=30 --output-document="$zip_file" "$GRADLE_URL"
  else
    echo "ERROR: curl or wget is required to install Gradle." >&2
    return 1
  fi

  actual_sha256="$(sha256sum "$zip_file" | cut -d' ' -f1)"
  if [[ "$actual_sha256" != "$GRADLE_SHA256" ]]; then
    echo "ERROR: Gradle distribution SHA-256 mismatch." >&2
    return 1
  fi

  unzip -q "$zip_file" -d "$GRADLE_STAGING_DIR"
  if [[ ! -x "${GRADLE_STAGING_DIR}/gradle-${GRADLE_VERSION}/bin/gradle" ]]; then
    echo "ERROR: Gradle archive does not contain the expected executable." >&2
    return 1
  fi

  # Replace an interrupted/partial previous extraction only after the new
  # archive has passed its checksum and contains the expected Gradle launcher.
  rm -rf "$GRADLE_HOME_DIR"
  mv "${GRADLE_STAGING_DIR}/gradle-${GRADLE_VERSION}" "$GRADLE_HOME_DIR"
  rm -rf "$GRADLE_STAGING_DIR"
  GRADLE_STAGING_DIR=""
  trap - EXIT
}

if [[ ! -x "$GRADLE_BIN" ]]; then
  install_gradle
fi

if [[ ! -x "$GRADLE_BIN" ]]; then
  echo "ERROR: Gradle ${GRADLE_VERSION} was not installed correctly." >&2
  exit 1
fi

exec "$GRADLE_BIN" "$@"
