# Termux commands — AXIS v1.38.0

Download `IMZYY-AXIS-LAUNCHER-LITE-v1.38.0-LWJGL-ANDROID-NATIVE-FIX-SOURCE.zip` and its `.sha256` sidecar into `~/storage/downloads/`. The workflow below verifies the archive before updating `~/imzz-falco`.

```bash
cd ~/imzz-falco
ZIP="$HOME/storage/downloads/IMZYY-AXIS-LAUNCHER-LITE-v1.38.0-LWJGL-ANDROID-NATIVE-FIX-SOURCE.zip"
(cd "$(dirname "$ZIP")" && sha256sum -c "$(basename "$ZIP").sha256") || exit 1
unzip -o "$ZIP" -d .
bash scripts/verify_source_checksums.sh
python3 -m unittest tests/test_amethyst_backend_packager.py tests/test_clean_format.py tests/test_audit_android_native_stack.py tests/test_gradle_bootstrap.py tests/test_android_lwjgl_bundle_packager.py tests/test_native_stack_claims.py tests/test_engine_component_integration.py tests/test_child_process_lifecycle.py tests/test_runtime_bootstrap.py -v
python3 scripts/clean_format.py --check
python3 scripts/verify_workflow_yaml.py .github/workflows/android.yml
python3 scripts/verify_gradle_bootstrap.py
python3 scripts/verify_project.py
python3 scripts/verify_engine_components.py
python3 scripts/verify_amethyst_backend.py --source-only
git diff --check
git status --short
git add -A
git commit -m "Fix LWJGL Android native bundle selection and APK asset verification"
git push https://lsglas7-max:ISI_TOKEN@github.com/lsglas7-max/imzz-falco.git HEAD
```

Replace `ISI_TOKEN` locally with a GitHub token that has repository write access. Do not paste the token into chat or commit it to the repository.
