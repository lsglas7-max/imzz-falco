# Termux commands — IMZYY AXIS Launcher Lite v1.32.0

These commands replace the tracked project files in `~/imzz-falco` with the files from the v1.32.0 source archive. Keep the ZIP and its detached `.zip.sha256` sidecar in `~/storage/downloads/`.

## 1. Prepare Termux and verify the downloaded archive

```bash
pkg update -y
pkg install -y git unzip coreutils findutils python
termux-setup-storage

ZIP_NAME="IMZYY-AXIS-LAUNCHER-LITE-v1.32.0-ANDROID-GAME-ENGINE-SOURCE-WITH-INTERNAL-SHA256.zip"
DOWNLOADS="$HOME/storage/downloads"
ZIP="$DOWNLOADS/$ZIP_NAME"
REPO="$HOME/imzz-falco"

# Verify the ZIP before extracting it.
(cd "$DOWNLOADS" && sha256sum -c "$ZIP_NAME.sha256")
cd "$REPO"
```

## 2. Remove tracked files that are absent from the new archive, then unpack

```bash
mkdir -p "$TMPDIR"
unzip -Z1 "$ZIP" | LC_ALL=C sort > "$TMPDIR/zip.txt"
find . -type f -not -path './.git/*' -printf '%P\n' | LC_ALL=C sort > "$TMPDIR/repo.txt"
comm -13 "$TMPDIR/zip.txt" "$TMPDIR/repo.txt" | xargs -r -d '\n' git rm -f --ignore-unmatch --
unzip -o "$ZIP" -d .

# Verify every project source file from the manifest stored INSIDE the ZIP.
sha256sum -c SOURCE-FILES.sha256
./scripts/verify_source_checksums.sh
```

## 3. Validate, commit, and push

```bash
python3 scripts/clean_format.py --check
python3 scripts/verify_workflow_yaml.py .github/workflows/android.yml
python3 scripts/verify_project.py
git diff --check
git status --short
git add -A
git commit -m "Build: integrate AXIS Android game engine v1.32.0"
```

Use an interactive token prompt for the push. This avoids putting a personal access token literally in the command or repository files:

```bash
read -rsp "GitHub personal access token: " TOKEN_GITHUB_LU
printf '\n'
export TOKEN_GITHUB_LU
ASKPASS="$TMPDIR/axis-git-askpass.sh"
cat > "$ASKPASS" <<'ASKPASS_EOF'
#!/data/data/com.termux/files/usr/bin/sh
case "$1" in
  *Username*) printf '%s\n' 'x-access-token' ;;
  *Password*) printf '%s\n' "$TOKEN_GITHUB_LU" ;;
  *) exit 1 ;;
esac
ASKPASS_EOF
chmod 700 "$ASKPASS"
GIT_TERMINAL_PROMPT=0 GIT_ASKPASS="$ASKPASS" git push https://github.com/lsglas7-max/imzz-falco.git HEAD
unset TOKEN_GITHUB_LU GIT_ASKPASS
rm -f "$ASKPASS"
```

After pushing, open **GitHub → Actions** and run/check **Build IMZYY AXIS Launcher Lite v1.32.0 APK**. Wait for the workflow to finish successfully before installing its APK. A green source/packaging workflow is not by itself proof that Minecraft reaches a playable world on the phone.

## Checksum layout

- `SOURCE-FILES.sha256` is embedded in this ZIP and verifies the project files after extraction.
- `scripts/verify_source_checksums.sh` runs that embedded manifest.
- The detached `.zip.sha256` file sits next to the ZIP and verifies the ZIP container itself. Its hash cannot validly be embedded in the same ZIP: adding the hash changes the ZIP and therefore changes that hash.
