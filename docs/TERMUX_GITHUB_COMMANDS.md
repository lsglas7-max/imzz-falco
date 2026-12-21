# Termux commands — AXIS v1.39.4

Download `IMZYY-AXIS-LAUNCHER-LITE-v1.39.4-FORGE-NEOFORGE-INSTALLER-SOURCE.zip` and its `.sha256` sidecar into `~/storage/downloads/`. This updates the source tree in `~/imzz-falco`, verifies the archive and runs local checks before push.

```bash
cd ~/imzz-falco
ZIP="$HOME/storage/downloads/IMZYY-AXIS-LAUNCHER-LITE-v1.39.4-FORGE-NEOFORGE-INSTALLER-SOURCE.zip"
(cd "$(dirname "$ZIP")" && sha256sum -c "$(basename "$ZIP").sha256") || exit 1
unzip -o "$ZIP" -d .
bash scripts/verify_source_checksums.sh
python3 -c 'import yaml' 2>/dev/null || python3 -m pip install --user PyYAML
python3 scripts/clean_format.py --check
python3 scripts/verify_workflow_yaml.py .github/workflows/android.yml
python3 scripts/verify_gradle_bootstrap.py
python3 scripts/verify_project.py
python3 scripts/verify_engine_components.py
python3 scripts/verify_amethyst_backend.py --source-only
python3 -m unittest tests.test_amethyst_backend_packager tests.test_engine_component_integration tests.test_native_stack_claims tests.test_child_process_lifecycle tests.test_clean_format tests.test_audit_android_native_stack tests.test_gradle_bootstrap tests.test_android_lwjgl_bundle_packager tests.test_runtime_bootstrap tests.test_loader_installer_pipeline -v
git diff --check
git status --short
git add -A
git commit -m "Connect ART bridge and Bionic linker to Minecraft native launch"
git push https://lsglas7-max:ISI_TOKEN@github.com/lsglas7-max/imzz-falco.git HEAD
```

Replace `ISI_TOKEN` locally with a fresh GitHub token that has repository write access. Do not paste the token into chat or commit it to the repository. The source checks do not run the hosted Android NDK APK build; inspect the GitHub Actions result after the push.
