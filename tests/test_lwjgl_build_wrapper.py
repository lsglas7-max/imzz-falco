import os
import subprocess
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SCRIPT = ROOT / "scripts/build_android_lwjgl_bundle.sh"

def extract_shim() -> str:
    text = SCRIPT.read_text(encoding="utf-8")
    return text.split("<<'SHA_EOF'\n", 1)[1].split("\nSHA_EOF", 1)[0] + "\n"

class Sha256ShimTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.dir = Path(self.tmp.name)
        shim = self.dir / "sha256sum"
        shim.write_text(extract_shim(), encoding="utf-8")
        shim.chmod(0o755)
        (self.dir / "freetype-2.13.2.tar.gz").write_bytes(b"axis freetype fixture")
        real = subprocess.run(["sha256sum", "freetype-2.13.2.tar.gz"], cwd=self.dir,
                              capture_output=True, text=True, check=True)
        self.digest = real.stdout.split()[0]

    def tearDown(self):
        self.tmp.cleanup()

    def run_shim(self, *args, stdin=None):
        env = dict(os.environ, BUILD_FREETYPE_VERSION="2.13.2")
        return subprocess.run([str(self.dir / "sha256sum"), *args], cwd=self.dir, input=stdin,
                              capture_output=True, text=True, env=env)

    def test_literal_variable_in_file_argument_is_expanded(self):
        result = self.run_shim("freetype-$BUILD_FREETYPE_VERSION.tar.gz")
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertTrue(result.stdout.startswith(self.digest))

    def test_literal_variable_in_checksum_list_is_expanded(self):
        line = f"{self.digest}  freetype-$BUILD_FREETYPE_VERSION.tar.gz\n"
        result = self.run_shim("-c", "-", stdin=line)
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)

    def test_wrong_hash_still_fails(self):
        line = "0" * 64 + "  freetype-$BUILD_FREETYPE_VERSION.tar.gz\n"
        result = self.run_shim("-c", "-", stdin=line)
        self.assertNotEqual(result.returncode, 0)

    def test_ordinary_hashing_is_unchanged(self):
        result = self.run_shim("-", stdin="hello\n")
        expected = subprocess.run(["sha256sum", "-"], input="hello\n", capture_output=True, text=True)
        self.assertEqual(result.stdout, expected.stdout)

    def test_build_script_wires_shim_and_keeps_build_log(self):
        text = SCRIPT.read_text(encoding="utf-8")
        self.assertIn('export BUILD_FREETYPE_VERSION="${BUILD_FREETYPE_VERSION:-2.13.2}"', text)
        self.assertIn('PATH="$YES_WRAPPER:$PATH" bash ci_build_android.bash 2>&1 | tee "$BUILD_LOG"', text)
        workflow = (ROOT / ".github/workflows/android.yml").read_text(encoding="utf-8")
        self.assertIn("axis-lwjgl-build.log", workflow)

if __name__ == "__main__":
    unittest.main()
