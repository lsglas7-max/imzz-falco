# GitHub Actions SDK package fix

The v1.38.0 APK workflow now installs the Android command-line tools first, then installs each pinned build package with an explicit `sdkmanager --install` argument. This makes SDK Manager diagnostics visible in the package-install step instead of hiding them inside the setup action.

The app module declares `compileSdk 35`, so CI installs `platforms;android-35`. It does not request `platforms;android-37`: that package identifier is not valid in the current SDK repository (the published API 37 package uses a minor-version suffix), and API 37 is not needed to compile this app. Android 17 device compatibility is a runtime/device-support concern, not a reason to install an unused compile SDK platform.

The pinned packages remain: `platforms;android-35`, `build-tools;36.0.0`, `ndk;28.2.13676358`, `ndk;27.3.13750724`, and `cmake;3.22.1`. The app release version and `versionCode` are unchanged because this is a CI provisioning correction, not an application feature release.
