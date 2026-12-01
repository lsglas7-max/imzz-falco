from __future__ import annotations

import re
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]

class BuildAndroidLwjglBundleTests(unittest.TestCase):
    def test_shaderc_release_is_pinned_and_digest_verified(self):
        script = (ROOT / "scripts/build_android_lwjgl_bundle.sh").read_text(encoding="utf-8")
        self.assertIn('SHADERC_RELEASE="0.0.2"', script)
        self.assertIn(
            'SHADERC_ARCHIVE_SHA256="2ce2607ef50315fd9864c3774709bcfdf58a7b82fd12e9d13c6775209dd767cf"',
            script,
        )
        self.assertIn('releases/download/{release}/libshaderc-$NDK_ABI.zip', script)
        self.assertIn('text.count(old_shaderc) != 1', script)
        self.assertIn('FREETYPE_VERSION="2.13.2"', script)
        self.assertIn('FREETYPE_ARCHIVE_SHA256="1ac27e16c134a7f2ccea177faba19801131116fd682efc1f5737037c5db224b5"', script)
        self.assertIn('text.count(old_freetype) != 1', script)
        self.assertIn('sha256sum --check --status', script)
        self.assertIn("old_libffi_copy = '  cp libffi/$NDK_TARGET-linux-android$NDK_SUFFIX/.libs/libffi.a $LWJGL_NATIVE/'", script)
        self.assertIn("find libffi -type f -path '*/.libs/libffi.a' -print -quit", script)
        self.assertIn('LIBFFI_ARCHIVE', script)
        self.assertIn('LWJGL_NATIVE/', script)

    def test_upstream_patch_script_is_executable_and_pins_both_archives(self):
        script = (ROOT / "scripts/build_android_lwjgl_bundle.sh").read_text(encoding="utf-8")
        match = re.search(r"<<'PYSHADERC'\n(.*?)\nPYSHADERC", script, re.DOTALL)
        self.assertIsNotNone(match)
        with tempfile.TemporaryDirectory() as temporary:
            build_script = Path(temporary) / "ci_build_android.bash"
            build_script.write_text(
                "#!/usr/bin/env bash\n"
                "  export BUILD_FREETYPE_VERSION=2.13.2\n"
                'wget -nc "https://github.com/AngelAuraMC/shaderc/releases/latest/download/libshaderc-$NDK_ABI.zip"\n'
                "  wget https://downloads.sourceforge.net/project/freetype/freetype2/$BUILD_FREETYPE_VERSION/freetype-$BUILD_FREETYPE_VERSION.tar.gz\n"
                "  cp libffi/$NDK_TARGET-linux-android$NDK_SUFFIX/.libs/libffi.a $LWJGL_NATIVE/\n",
                encoding="utf-8",
            )
            patch = Path(temporary) / "patch_upstream.py"
            patch.write_text(match.group(1), encoding="utf-8")
            subprocess.run(
                [
                    sys.executable,
                    str(patch),
                    str(build_script),
                    "0.0.2",
                    "1ac27e16c134a7f2ccea177faba19801131116fd682efc1f5737037c5db224b5",
                ],
                check=True,
                capture_output=True,
                text=True,
            )
            patched = build_script.read_text(encoding="utf-8")
            self.assertIn("releases/download/0.0.2/libshaderc-$NDK_ABI.zip", patched)
            self.assertNotIn("releases/latest", patched)
            self.assertIn("1ac27e16c134a7f2ccea177faba19801131116fd682efc1f5737037c5db224b5", patched)
            self.assertNotIn("cp libffi/$NDK_TARGET-linux-android$NDK_SUFFIX/.libs/libffi.a", patched)
            self.assertIn("find libffi -type f -path '*/.libs/libffi.a' -print -quit", patched)
            self.assertIn('cp "$LIBFFI_ARCHIVE" "$LWJGL_NATIVE/"', patched)
            subprocess.run(["bash", "-n", str(build_script)], check=True)

    def test_libffi_archive_lookup_is_not_tied_to_a_triplet_path(self):
        script = (ROOT / "scripts/build_android_lwjgl_bundle.sh").read_text(encoding="utf-8")
        self.assertIn("find libffi -type f -path '*/.libs/libffi.a' -print -quit", script)
        shell = r'''LIBFFI_ARCHIVE="$(find libffi -type f -path '*/.libs/libffi.a' -print -quit)"
if [ -z "$LIBFFI_ARCHIVE" ]; then exit 1; fi
cp "$LIBFFI_ARCHIVE" "$LWJGL_NATIVE/"'''
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            archive = root / "libffi" / ".libs" / "libffi.a"
            archive.parent.mkdir(parents=True)
            archive.write_bytes(b"test archive")
            output = root / "native"
            output.mkdir()
            result = subprocess.run(
                ["bash", "-euo", "pipefail", "-c", shell],
                cwd=root,
                env={**__import__("os").environ, "LWJGL_NATIVE": str(output)},
                text=True,
                capture_output=True,
            )
            self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
            self.assertEqual((output / "libffi.a").read_bytes(), b"test archive")

    def test_bundle_builder_requires_all_lwjgl_and_platform_outputs(self):
        script = (ROOT / "scripts/build_android_lwjgl_bundle.sh").read_text(encoding="utf-8")
        self.assertIn('find_one liblwjgl.so', script)
        self.assertIn('find_one "liblwjgl_${MODULE}.so"', script)
        self.assertIn('find_one libfreetype.so', script)
        self.assertIn('find_one libshaderc.so', script)
        self.assertIn('--dependency "$FREETYPE" --dependency "$SHADERC"', script)

if __name__ == "__main__":
    unittest.main()
