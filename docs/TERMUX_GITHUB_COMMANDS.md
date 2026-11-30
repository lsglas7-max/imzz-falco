# Termux commands — AXIS Java Core embedded JLI correction

Put this ZIP and its `.zip.sha256` sidecar in `~/storage/downloads/` first. Repository: `lsglas7-max/imzz-falco`; working tree: `~/imzz-falco`.

```bash
cd ~/imzz-falco
set -euo pipefail

ZIP="$HOME/storage/downloads/IMZYY-AXIS-LAUNCHER-LITE-v1_35_2-JVM-JLI-FIX.zip"
(cd "$(dirname "$ZIP")" && sha256sum -c "$(basename "$ZIP").sha256")
unzip -o "$ZIP" -d .

# Verify source integrity, project structure, CI workflow, and JVM regression tests.
bash scripts/verify_source_checksums.sh
python3 scripts/verify_project.py
python3 scripts/verify_workflow_yaml.py .github/workflows/android.yml
python3 scripts/verify_gradle_bootstrap.py
python3 scripts/verify_engine_components.py
python3 scripts/verify_release_metadata.py
python3 scripts/clean_format.py --check
python3 -m unittest tests/test_runtime_bootstrap.py tests/test_child_process_lifecycle.py -v
git diff --check

git status --short
git add -A
git commit -m "Fix Axis Java Core JVM permission denied with embedded JLI"

# Replace ISI_TOKEN locally with a NEW GitHub PAT that has repository Contents: Read and write.
# Do not paste the real token into chat. This URL form can remain in shell history.
git push https://lsglas7-max:ISI_TOKEN@github.com/lsglas7-max/imzz-falco.git HEAD
```

After pushing, open GitHub Actions and inspect the `Verify source and build Android APK` job. Local source checks are not a substitute for the hosted Android SDK/NDK APK build or a real-device Test JVM run.
