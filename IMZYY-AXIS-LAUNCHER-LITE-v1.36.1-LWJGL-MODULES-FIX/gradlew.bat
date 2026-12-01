@echo off
setlocal
set "GRADLE_VERSION=9.9.3"
set "GRADLE_SHA256=4f2135b741f272acc88c168a52202a0a63fceee0cd61ee753da79694cd2b1e4b"
set "GRADLE_ROOT=%USERPROFILE%\.gradle\imzyy-distributions"
set "GRADLE_HOME_DIR=%GRADLE_ROOT%\gradle-%GRADLE_VERSION%"
set "GRADLE_BIN=%GRADLE_HOME_DIR%\bin\gradle.bat"
set "GRADLE_URL=https://services.gradle.org/distributions/gradle-%GRADLE_VERSION%-bin.zip"

if not exist "%GRADLE_BIN%" (
  if not exist "%GRADLE_ROOT%" mkdir "%GRADLE_ROOT%"
  echo Downloading official Gradle %GRADLE_VERSION%...
  powershell -NoProfile -ExecutionPolicy Bypass -Command "$ErrorActionPreference='Stop'; $root=$env:GRADLE_ROOT; $home=$env:GRADLE_HOME_DIR; $version=$env:GRADLE_VERSION; $expected=$env:GRADLE_SHA256; $stage=Join-Path $root ('.gradle-' + [guid]::NewGuid().ToString('N')); try { New-Item -ItemType Directory -Path $stage | Out-Null; $zip=Join-Path $stage 'gradle.zip'; Invoke-WebRequest -Uri $env:GRADLE_URL -OutFile $zip -TimeoutSec 1800; $actual=(Get-FileHash -Algorithm SHA256 $zip).Hash.ToLowerInvariant(); if ($actual -ne $expected) { throw 'Gradle distribution SHA-256 mismatch.' }; Expand-Archive -LiteralPath $zip -DestinationPath $stage -Force; $extracted=Join-Path $stage ('gradle-' + $version); $candidate=Join-Path $extracted 'bin\gradle.bat'; if (!(Test-Path -LiteralPath $candidate -PathType Leaf)) { throw 'Gradle archive does not contain the expected executable.' }; if (Test-Path -LiteralPath $home) { Remove-Item -LiteralPath $home -Recurse -Force }; Move-Item -LiteralPath $extracted -Destination $home } finally { if (Test-Path -LiteralPath $stage) { Remove-Item -LiteralPath $stage -Recurse -Force } }"
  if errorlevel 1 exit /b 1
)

if not exist "%GRADLE_BIN%" (
  echo ERROR: Gradle %GRADLE_VERSION% was not installed correctly. 1>&2
  exit /b 1
)

call "%GRADLE_BIN%" %*
exit /b %ERRORLEVEL%
