# v9.1.6 build fix: obsolete PixelRenderEngine.java

The supplied build log shows six Java compiler errors, all from a stale `PixelRenderEngine.java` left in the GitHub repository by an older source copy. The current v9.1.6 source does not include this class. The stale class calls `ShizukuEngine.readDisplaySize()`, `setDisplaySize(...)`, and `resetDisplaySize()`, which are not part of the current ShizukuEngine API.

This patch deliberately removes the obsolete class rather than restoring those old display-size methods. Restoring them would revive the unwanted `wm size` screen-resolution path.

The GitHub Actions workflow now removes this exact stale source file before compilation. For local/manual cleanup, run `bash scripts/cleanup_legacy_pixel_render.sh` from the project root.
