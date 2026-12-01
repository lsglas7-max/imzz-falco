# Termux commands — AXIS v1.35.2 GLFW JNI ABI correction

Put this ZIP and its `.zip.sha256` sidecar in `~/storage/downloads/` first. Repository: `lsglas7-max/imzz-falco`; working tree: `~/imzz-falco`.

Replace `ISI_TOKEN` with a **new** GitHub PAT that has `Contents: Read and write` access to the repository. Never reuse a token previously exposed in chat or screenshots. The push helper passes the token through an environment variable and temporary askpass file; it does not embed the token in the remote URL.

```bash
cd ~/imzz-falco
set -euo pipefail

ZIP="$HOME/storage/downloads/IMZYY-AXIS-LAUNCHER-LITE-v1.35.2-GLFW-JNI-ABI-CORRECTION-SOURCE.zip"
WORK_TMP="$(mktemp -d)"
ASKPASS="$WORK_TMP/git-askpass.sh"
trap 'rm -rf "$WORK_TMP"; unset ISI_TOKEN' EXIT

# Verify the complete archive before changing the repository.
(cd "$(dirname "$ZIP")" && sha256sum -c "$(basename "$ZIP").sha256")

# Remove tracked files absent from the ZIP, then extract the source.
unzip -Z1 "$ZIP" | sort > "$WORK_TMP/zip.txt"
git ls-files | sort > "$WORK_TMP/repo.txt"
while IFS= read -r file; do
  [ -n "$file" ] || continue
  git rm -f --ignore-unmatch -- "$file"
done < <(comm -13 "$WORK_TMP/zip.txt" "$WORK_TMP/repo.txt")
unzip -o "$ZIP" -d .

# Verify source integrity and the complete offline test/validation set.
bash scripts/verify_source_checksums.sh
python3 -m unittest discover -s tests -p 'test_*.py' -v
python3 scripts/clean_format.py --check
python3 scripts/verify_workflow_yaml.py .github/workflows/android.yml
python3 scripts/verify_release_metadata.py
python3 scripts/verify_gradle_bootstrap.py
python3 scripts/verify_engine_components.py
python3 scripts/verify_axis_game_bridge.py
python3 scripts/verify_project.py
git diff --check

# Review and commit.
git status --short
git diff --stat
git add -A
git commit -m "Fix Amethyst GLFW JNI ABI and bridge integrity checks"

# Fill in a NEW PAT. Do not use the old exposed token.
ISI_TOKEN="ISI_TOKEN"
export ISI_TOKEN
cat > "$ASKPASS" <<'ASKPASS_EOF'
#!/usr/bin/env sh
case "$1" in
  *Username*) printf '%s\\n' 'x-access-token' ;;
  *Password*) printf '%s\\n' "$ISI_TOKEN" ;;
  *) exit 1 ;;
esac
ASKPASS_EOF
chmod 700 "$ASKPASS"

BRANCH="$(git branch --show-current)"
GIT_ASKPASS="$ASKPASS" GIT_TERMINAL_PROMPT=0 \\
  git push -u "https://github.com/lsglas7-max/imzz-falco.git" "HEAD:$BRANCH"

unset ISI_TOKEN
printf '\\nPush selesai. Buka GitHub Actions dan periksa job Verify source and build Android APK.\\n'
```

This is a source-level JNI ABI and integrity correction. The GitHub Actions workflow must still build the generated bridge and APK; real Minecraft rendering, audio and input must still pass the device acceptance steps in `GLFW_JNI_ABI_CORRECTION_V1_35.2.md` before the launcher can be called playable.
