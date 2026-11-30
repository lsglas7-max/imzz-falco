#!/usr/bin/env bash
# Pre-seeds the Java dependencies that the pinned LWJGL Ant build normally fetches
# with its own Java 8 HTTP client (`ant init` -> update-dependencies.xml).
# Ant's <get> failed on Maven Central in CI ("Can't get .../jsr305-3.0.2.jar"), so
# download them with curl (retries + SHA-1 check + mirror fallback), then mark the
# dependency folder up to date so Ant skips its own download. No LWJGL source is edited.
set -euo pipefail

SOURCE_DIR="${1:?usage: prefetch_lwjgl_ant_deps.sh <lwjgl-source-dir>}"
LIB="$SOURCE_DIR/bin/libs"
JAVA_LIB="$LIB/java"
read -r -a MIRRORS <<< "${AXIS_MAVEN_MIRRORS:-https://repo.maven.apache.org/maven2 https://repo1.maven.org/maven2}"

# Versions mirror update-dependencies.xml of the pinned LWJGL commit.
# group artifact version with-sources(1/0)
DEPS=(
  "com/google/code/findbugs jsr305 3.0.2 1"
  "org/testng testng 7.5 1"
  "com/beust jcommander 1.78 0"
  "org/webjars jquery 3.5.1 0"
  "org/slf4j slf4j-api 1.7.36 0"
  "org/slf4j slf4j-jdk14 1.7.36 0"
  "org/joml joml 1.10.5 1"
  "org/openjdk/jmh jmh-core 1.37 1"
  "org/openjdk/jmh jmh-generator-annprocess 1.37 0"
  "net/sf/jopt-simple jopt-simple 5.0.4 0"
  "org/apache/commons commons-math3 3.6.1 0"
)

mkdir -p "$JAVA_LIB"

curl_get() {
  curl --fail --silent --show-error --location \
       --retry 5 --retry-delay 3 --retry-all-errors \
       --connect-timeout 20 --max-time 180 "$@"
}

fetch_verified() {
  local rel="$1" dest="$2" mirror tmp expected actual
  tmp="$(mktemp)"
  for mirror in "${MIRRORS[@]}"; do
    if curl_get -o "$tmp" "$mirror/$rel" \
       && expected="$(curl_get "$mirror/$rel.sha1" | tr -d '[:space:]' | cut -c1-40)" \
       && [[ -n "$expected" ]]; then
      actual="$(sha1sum "$tmp" | cut -d' ' -f1)"
      if [[ "$actual" == "$expected" ]]; then
        mv "$tmp" "$dest"
        echo "OK   $(basename "$dest") <- $mirror"
        return 0
      fi
      echo "WARN SHA-1 mismatch for $rel from $mirror" >&2
    else
      echo "WARN could not download $rel from $mirror" >&2
    fi
  done
  rm -f "$tmp"
  echo "ERROR: unable to fetch a verified copy of $rel from any Maven mirror." >&2
  return 1
}

for entry in "${DEPS[@]}"; do
  read -r group artifact version sources <<< "$entry"
  base="$group/$artifact/$version/$artifact-$version"
  fetch_verified "$base.jar" "$JAVA_LIB/$artifact.jar"
  if [[ "$sources" == "1" ]]; then
    fetch_verified "$base-sources.jar" "$JAVA_LIB/$artifact-sources.jar"
  fi
done

# Everything Ant's -lib-download would fetch is now present: let it skip that target.
touch "$LIB/touch.txt"
echo "LWJGL Ant Java dependencies pre-seeded: PASS"
