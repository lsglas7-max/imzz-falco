# Termux commands — v1.30.0

Download `IMZYY-AXIS-LAUNCHER-LITE-v1.30.0-RUNTIME-LIFECYCLE-SOURCE-FIXED.zip` to `~/storage/downloads/` first. These commands use the existing repository folder `~/imzz-falco` and repository `lsglas7-max/imzz-falco`.

```bash
cd ~/imzz-falco
sha256sum -c ~/storage/downloads/IMZYY-AXIS-LAUNCHER-LITE-v1.30.0-RUNTIME-LIFECYCLE-SOURCE-FIXED.zip.sha256
unzip -o ~/storage/downloads/IMZYY-AXIS-LAUNCHER-LITE-v1.30.0-RUNTIME-LIFECYCLE-SOURCE-FIXED.zip -d .
python3 scripts/clean_legacy_gameturbo.py --fix
python3 scripts/clean_format.py --fix
python3 scripts/clean_format.py --check
chmod +x ./gradlew
python scripts/verify_workflow_yaml.py .github/workflows/android.yml
python scripts/verify_project.py
git status --short
git add -A
git commit -m "IMZYY AXIS Launcher Lite v1.30.0 runtime lifecycle"
git push https://ISI_TOKEN@github.com/lsglas7-max/imzz-falco.git main
```

Replace `ISI_TOKEN` with the user's own GitHub personal access token before running the push command. Do not send the token in chat or store it in the project.

Run **Build IMZYY AXIS Launcher Lite v1.30.0 APK** from GitHub Actions. Download the debug APK only after the workflow is green. A successful APK build verifies packaging, not real Minecraft gameplay on a physical device.
