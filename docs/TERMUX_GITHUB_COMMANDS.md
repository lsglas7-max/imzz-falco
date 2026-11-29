# Termux commands — v1.35.1

Download `IMZYY-AXIS-LAUNCHER-LITE-v1.35.1-NATIVE-MODULE-FIX-SOURCE.zip` and its `.zip.sha256` sidecar to `~/storage/downloads/` first. These commands use `~/imzz-falco` and repository `lsglas7-max/imzz-falco`.

```bash
cd ~/imzz-falco
ZIP="$HOME/storage/downloads/IMZYY-AXIS-LAUNCHER-LITE-v1.35.1-NATIVE-MODULE-FIX-SOURCE.zip"
(cd "$(dirname "$ZIP")" && sha256sum -c "$(basename "$ZIP").sha256")
unzip -Z1 "$ZIP" | sort > "$TMPDIR/zip.txt"
git ls-files | sort > "$TMPDIR/repo.txt"
comm -13 "$TMPDIR/zip.txt" "$TMPDIR/repo.txt" | xargs -r -d '\n' git rm -f --ignore-unmatch --
unzip -o "$ZIP" -d .
./scripts/verify_source_checksums.sh
python3 -m unittest discover -s tests -p 'test_*.py' -v
python3 scripts/clean_format.py --check
python3 scripts/verify_workflow_yaml.py .github/workflows/android.yml
python3 scripts/verify_gradle_bootstrap.py
python3 scripts/verify_project.py
python3 scripts/verify_engine_components.py
git diff --check
git status --short
git add -A
git commit -m "Fix LWJGL logical module mapping and retain platform GLFW split"
git push https://github.com/lsglas7-max/imzz-falco.git HEAD
```

GitHub will prompt for credentials. Enter username `lsglas7-max`, then paste a newly-created GitHub token as the password. Do not put the token in the command or share it in chat/screenshots. Revoke any token previously exposed in a terminal screenshot. After pushing, open **Actions** and confirm the **Verify source and build Android APK** workflow runs through the APK packaging step.
