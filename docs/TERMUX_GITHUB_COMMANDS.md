# Termux commands — v1.34.0

Download `IMZYY-AXIS-LAUNCHER-LITE-v1.34.0-OPENAL-SKIN-STUDIO-SOURCE.zip` and its `.sha256` file to `~/storage/downloads/` first. These commands use `~/imzz-falco` and repository `lsglas7-max/imzz-falco`.

```bash
cd ~/imzz-falco
ZIP="$HOME/storage/downloads/IMZYY-AXIS-LAUNCHER-LITE-v1.34.0-OPENAL-SKIN-STUDIO-SOURCE.zip"
(cd "$(dirname "$ZIP")" && sha256sum -c "$(basename "$ZIP").sha256")
unzip -Z1 "$ZIP" | sort > "$TMPDIR/zip.txt"
git ls-files | sort > "$TMPDIR/repo.txt"
comm -13 "$TMPDIR/zip.txt" "$TMPDIR/repo.txt" | xargs -r -d '\n' git rm -f --ignore-unmatch --
unzip -o "$ZIP" -d .
./scripts/verify_source_checksums.sh
python3 -m unittest discover -s tests -p 'test_*.py' -v
python3 scripts/clean_format.py --check
python3 scripts/verify_workflow_yaml.py .github/workflows/android.yml
python3 scripts/verify_project.py
git diff --check
git status --short
git add -A
git commit -m "Fix LWJGL OpenAL packaging and improve skin studio"
git push https://github.com/lsglas7-max/imzz-falco.git HEAD
```

At the Git password prompt, enter your GitHub username `lsglas7-max`, then paste a newly-created token as the password (the input is hidden). Revoke any token previously exposed in a terminal screenshot. After pushing, open **Actions** and run **Build IMZYY AXIS Launcher Lite v1.34.0 APK**. A green build verifies APK packaging; Minecraft world rendering, input and audio still require device testing.
