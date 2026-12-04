# IMZYY KNOX v9.1.6 — automatic ANGLE game integration

This release silently configures ANGLE for detected games when Shizuku shell permission is already granted.

- Detects installed apps marked `ApplicationInfo.CATEGORY_GAME`.
- Includes KNOX's explicit `game_pkgs`, saved/active game package, and known Minecraft launchers.
- Merges existing ANGLE package selections and preserves valid unrelated `angle`/`native`/`default` entries.
- Writes matching comma-separated package and driver lists to `Settings.Global`.
- Sets `debug.angle.feature_overrides_enabled` to `forceNearestFiltering:forceNearestMipFiltering:forceTextureLodOffset4` and verifies the property readback.
- Re-applies on MainActivity open, Shizuku permission grant/binder reconnect, package install/remove/replace, and eligible boot/service startup.
- Adds no UI menu or visible command screen.

Limitations:
- Requires running Shizuku and its permission. The property is not set by an ordinary app UID.
- ANGLE selection applies to OpenGL ES apps only when the device image provides ANGLE. Native Vulkan games bypass ANGLE.
- The three feature overrides are ANGLE Vulkan backend features. They do not force native GLES/Vulkan drivers to use nearest sampling.
- `debug.angle.feature_overrides_enabled` is a device debug property consumed by ANGLE; unlike the per-package driver list, it is not scoped to one package. Other apps already configured to use ANGLE can also observe the feature overrides.
- Feature property is read as ANGLE initializes a renderer. Already-running game processes need a normal relaunch for the new driver/feature state to take effect; KNOX does not force-stop them.
- `forceNearestFiltering` and `forceNearestMipFiltering` are explicitly non-conformant ANGLE features intended for rendering/performance comparisons; `forceTextureLodOffset4` increases minimum texture LOD by four. They may visibly degrade image quality, blur distant textures, or expose incompatibilities.
- This does not use `angle_gl_driver_all_angle`; the all-apps switch is intentionally avoided.

ANGLE Settings.Global package and value lists are kept in one-to-one order and verified after writing.
