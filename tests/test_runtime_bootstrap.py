import re
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]

class RuntimeBootstrapTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.manager = (ROOT / "app/src/main/java/com/imzyyaxis/launcher/RuntimeArchiveManager.java").read_text(encoding="utf-8")
        cls.backend = (ROOT / "app/src/main/java/com/imzyyaxis/launcher/AxisBackend.java").read_text(encoding="utf-8")
        cls.main = (ROOT / "app/src/main/java/com/imzyyaxis/launcher/MainActivity.java").read_text(encoding="utf-8")
        cls.html = (ROOT / "app/src/main/assets/index.html").read_text(encoding="utf-8")
        cls.js = (ROOT / "app/src/main/assets/axis.js").read_text(encoding="utf-8")
        cls.gradle = (ROOT / "app/build.gradle").read_text(encoding="utf-8")
        import json
        cls.stack = json.loads((ROOT / "native-stack/STACK_LOCK.json").read_text(encoding="utf-8"))

    def test_recommended_runtime_asset_and_sha_are_pinned(self):
        url = re.search(r'JAVA21_URL = "([^"]+)"', self.manager)
        digest = re.search(r'JAVA21_SHA256 = "([0-9a-f]{64})"', self.manager)
        self.assertIsNotNone(url)
        self.assertIsNotNone(digest)
        self.assertEqual(url.group(1), "https://github.com/AngelAuraMC/angelauramc-openjdk-build/releases/download/download_jre21/jre21-android-arm64.tar.xz")
        self.assertEqual(digest.group(1), "8d41ec401ee59f7722df60ed991f81ad146e130452804bfdd8a05d3436f7bbfe")

    def test_downloader_checks_redirect_host_size_and_checksum_before_import(self):
        for marker in ("isAllowedReleaseHost", "MAX_DOWNLOAD_BYTES", "MessageDigest.getInstance(\"SHA-256\")", "SHA-256 paket Java 21 tidak cocok", "downloaded != expectedLength"):
            self.assertIn(marker, self.manager)
        self.assertLess(self.manager.index("SHA-256 paket Java 21 tidak cocok"), self.manager.index("return new DownloadResult"))

    def test_archive_import_supports_zip_and_tar_xz_with_limits(self):
        for marker in ("detectArchiveFormat", "extractZip", "extractTarXz", "MAX_ARCHIVE_BYTES", "MAX_EXPANDED_BYTES", "MAX_SINGLE_FILE_BYTES", "MAX_ENTRIES"):
            self.assertIn(marker, self.manager)
        self.assertIn("application/x-xz", self.main)

    def test_archive_paths_and_links_are_restricted(self):
        for marker in ("path traversal", "absolute path", "requireInside(staging, target)", "Files.isSymbolicLink(target.toPath())", "tipe file khusus yang tidak diizinkan"):
            self.assertIn(marker, self.manager)

    def test_runtime_requires_android_arm64_and_jni_contract(self):
        for marker in ("readElfMachine(javaBinary) != 183", "readElfMachine(jvmLibrary) != 183", "/system/bin/linker64", "jniCreateJavaVmExport", "requiredMajor > 0 && javaMajor != requiredMajor"):
            self.assertIn(marker, self.manager)
        self.assertIn('"executionVerified", false', self.manager)
        self.assertIn('"launchReady", false', self.manager)

    def test_download_is_backgrounded_and_limited_to_arm64(self):
        self.assertIn('"arm64-v8a".equalsIgnoreCase(Build.SUPPORTED_ABIS[0])', self.backend)
        self.assertIn('io.execute(() -> {', self.backend)
        self.assertIn('callback.onResult("runtimeDownloadProgress", progress)', self.backend)
        self.assertIn('backend.downloadRecommendedJava21()', self.main)

    def test_java_core_exposes_download_import_and_progress(self):
        self.assertIn('data-action="download-java21"', self.html)
        self.assertIn('id="runtime-progress-fill"', self.html)
        self.assertIn('id="runtime-progress-label"', self.html)
        self.assertIn("downloadRecommendedJava21", self.js)
        self.assertIn("runtimeDownloadProgress", self.js)
        self.assertIn("Download Java 21 hanya menyiapkan satu komponen", self.html)

    def test_archive_dependencies_are_declared(self):
        self.assertIn("org.apache.commons:commons-compress:1.28.0", self.gradle)
        self.assertIn("org.tukaani:xz:1.10", self.gradle)

    def test_stack_lock_matches_the_embedded_jre_pin(self):
        runtime = next(item for item in self.stack["runtimeDistributions"] if item["id"] == "android-openjdk-21-arm64")
        self.assertEqual(runtime["targetAbi"], "arm64-v8a")
        self.assertTrue(runtime["downloadRequiresExplicitUserAction"])
        self.assertIn(runtime["downloadUrl"], self.manager)
        self.assertIn(runtime["pin"], self.manager)

if __name__ == "__main__":
    unittest.main()
