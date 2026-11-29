# Termux commands — v1.33.0

Download `IMZYY-AXIS-LAUNCHER-LITE-v1.33.0-AUTO-FPS-CI-FIX-SOURCE.zip` and its `.sha256` file to `~/storage/downloads/` first. These commands use the existing repository folder `~/imzz-falco` and repository `lsglas7-max/imzz-falco`.

```bash
cd ~/imzz-falco
sha256sum -c ~/storage/downloads/IMZYY-AXIS-LAUNCHER-LITE-v1.33.0-AUTO-FPS-CI-FIX-SOURCE.zip.sha256
unzip -o ~/storage/downloads/IMZYY-AXIS-LAUNCHER-LITE-v1.33.0-AUTO-FPS-CI-FIX-SOURCE.zip -d .
chmod +x ./gradlew
./scripts/verify_source_checksums.sh
python scripts/clean_format.py --check
python scripts/verify_workflow_yaml.py .github/workflows/android.yml
python scripts/verify_project.py
python3 -m unittest discover -s tests -p 'test_*.py'
git status --short
git add -A
git commit -m "Fix LWJGL CI and add adaptive Minecraft FPS profiles"
git push https://ISI_TOKEN@github.com/lsglas7-max/imzz-falco.git main
```

Replace `ISI_TOKEN` with the user's own GitHub personal access token before running the push command. Do not send the token in chat or store it in the project.

Run **Build IMZYY AXIS Launcher Lite v1.33.0 APK** from GitHub Actions. Download the debug APK only after the workflow is green. A successful APK build verifies packaging, not real Minecraft gameplay on a physical device.
