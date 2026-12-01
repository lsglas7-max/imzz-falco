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

    def test_test_jvm_uses_embedded_jli_in_a_dedicated_android_process(self):
        service = (ROOT / "app/src/main/java/com/imzyyaxis/launcher/AxisJvmProbeService.java").read_text(encoding="utf-8")
        manifest = (ROOT / "app/src/main/AndroidManifest.xml").read_text(encoding="utf-8")
        native = (ROOT / "app/src/main/cpp/axis_embedded_jvm.cpp").read_text(encoding="utf-8")
        self.assertIn("AxisNativeEngine.launchEmbeddedJvm(", service)
        self.assertIn('new String[]{"-version"}', service)
        self.assertIn('"probe"', service)
        self.assertIn('android:process=":axis_jvm_probe"', manifest)
        self.assertIn('dlsym(gJliHandle, "JLI_Launch")', native)
        self.assertNotIn("spawnJvmProcess", service)
        self.assertNotIn("probeRuntime(", self.backend)
        self.assertIn('"executionMode", "ANDROID_BIONIC_EMBEDDED_JLI"', self.manager)
        self.assertIn('"binJavaExecutableRequired", false', self.manager)
        self.assertNotIn('throw new IllegalArgumentException("bin/java tidak dapat diberi izin executable', self.manager)
        self.assertIn('android_update_LD_LIBRARY_PATH', native)
        self.assertIn('__loader_android_update_LD_LIBRARY_PATH', native)
        self.assertIn('preloadJreLibraries(runtimeRoot, resolvedJvmPath, jliPath)', native)
        self.assertIn('preloadRuntimeDirectory(runtimeArchDirectory', native)
        self.assertIn('RTLD_NOW | RTLD_GLOBAL', native)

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

    def test_runtime_folder_ids_are_accepted_by_runtime_id_validator(self):
        """Regression: 'ID runtime tidak valid' on Test JVM and Launch.

        The installer names folders arm64-<javaVersion>-<8 hex>, e.g. arm64-21.0.1-1a2b3c4d. The
        generic instance-id validator rejected the dots of the Java version, so a freshly installed
        Java 21 could be neither tested nor launched.
        """
        validator = re.search(r'private boolean isSafeRuntimeId\(String id\) \{.*?id\.matches\("([^"]+)"\)(.*?)\}', self.backend, re.S)
        self.assertIsNotNone(validator, "AxisBackend.isSafeRuntimeId is missing")
        pattern = re.compile(validator.group(1))
        forbids_double_dot = 'contains("..")' in validator.group(2)
        self.assertTrue(forbids_double_dot)

        def accepted(value):
            return bool(pattern.fullmatch(value)) and ".." not in value

        # Mirror RuntimeArchiveManager's id construction.
        def make_id(version):
            id_version = "custom" if not version else re.sub(r"[^A-Za-z0-9._-]", "_", version)
            id_version = re.sub(r"\.{2,}", "_", id_version)[:40]
            return "arm64-" + id_version + "-1a2b3c4d"

        for version in ("21.0.1", "21.0.1+12", "17.0.9", "1.8.0_392", "21", "", "21..1", "x" * 200,
                        "21.0.1-internal-adhoc.runner.openjdk"):
            generated = make_id(version)
            self.assertTrue(accepted(generated), generated)
        self.assertTrue(accepted("arm64-21.0.1-1a2b3c4d"))
        # Path escapes, hidden staging folders and separators stay rejected.
        for bad in ("", "..", "../runtimes", "arm64-1/../../x", "a/b/c/d/e", ".import-abcdef12",
                    ".hidden-folder", "arm64 21", "arm64-21\\0", "short"):
            self.assertFalse(accepted(bad), bad)
        self.assertIn('if (!isSafeRuntimeId(runtimeId)) return error("ID runtime tidak valid.")', self.backend)
        self.assertIn('if (!isSafeRuntimeId(runtimeId)) throw new SecurityException("ID runtime tidak valid.")', self.backend)
        self.assertNotIn('if (!isSafeId(runtimeId))', self.backend)
        # The installer keeps generated ids inside the validator's character set and length.
        self.assertIn('.replaceAll("\\\\.{2,}", "_")', self.manager)
        self.assertIn("idVersion.substring(0, 40)", self.manager)

    def test_native_engine_is_provisioned_when_native_library_dir_is_empty(self):
        """Regression: "libaxisengine.so tidak ditemukan di folder nativeLibraryDir aplikasi".

        Some installers leave nativeLibraryDir empty although the APK contains the libraries. Every file-based
        check must go through AxisNativeLibraries, which falls back to extracting lib/arm64-v8a/*.so from the APK.
        """
        helper = (ROOT / "app/src/main/java/com/imzyyaxis/launcher/AxisNativeLibraries.java").read_text(encoding="utf-8")
        for marker in ("static synchronized File directory(Context context)", 'ABI_FOLDER = "lib/arm64-v8a/"',
                       "info.splitSourceDirs", "staging.renameTo(target)", "MAX_LIBRARY_BYTES", "MAX_TOTAL_BYTES"):
            self.assertIn(marker, helper)
        self.assertRegex(self.gradle, r"packaging\s*\{\s*jniLibs\s*\{[^}]*useLegacyPackaging\s*=\s*true")
        self.assertNotIn("getApplicationInfo().nativeLibraryDir", self.backend)
        self.assertGreaterEqual(self.backend.count("AxisNativeLibraries.directory(context)"), 2)
        self.assertIn("io.execute(() -> {", self.backend)
        self.assertIn("AxisNativeLibraries.directory(this.context);", self.backend)
        self.assertIn("lwjglNativeBundles.ensureBundledLwjgl333()", self.backend)

    def test_mod_import_never_creates_duplicate_mods_and_menu_is_guaranteed(self):
        assets = (ROOT / "app/src/main/java/com/imzyyaxis/launcher/InstanceAssetManager.java").read_text(encoding="utf-8")
        for marker in ("hasIdenticalJar(modsDir, stagedJar)", "presentModIds.add(stagedModId)", 'result.put("skipped", skipped)'):
            self.assertIn(marker, assets)
        self.assertLess(self.backend.index("linkInstanceUserData(canonicalInstance, gameDir);"),
                        self.backend.index("ensureModMenuBeforeLaunch(instanceId, canonicalInstance"))
        self.assertIn("MOD_MENU_RECHECK_MS", self.backend)
        self.assertIn("instance ini Vanilla, jadi mod belum dimuat", self.backend)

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
