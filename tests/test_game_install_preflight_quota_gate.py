from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[1]

class GameInstallPreflightQuotaGateTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.backend = (ROOT / "app/src/main/java/com/imzyyaxis/launcher/AxisBackend.java").read_text(encoding="utf-8")
        cls.installer = (ROOT / "app/src/main/java/com/imzyyaxis/launcher/MojangGameInstaller.java").read_text(encoding="utf-8")
        cls.amethyst = (ROOT / "app/src/main/java/com/imzyyaxis/launcher/AxisAmethystBackendInstaller.java").read_text(encoding="utf-8")
        cls.bootstrap = (ROOT / "axis-runtime-bridge/src/main/java/com/imzyyaxis/runtime/AxisGameBootstrap.java").read_text(encoding="utf-8")
        cls.js = (ROOT / "app/src/main/assets/axis.js").read_text(encoding="utf-8")

    def test_engine_preflight_runs_before_asset_index_and_before_game_download(self):
        method = self.backend.split("void estimateMinecraftInstall(", 1)[1].split("void installMinecraftVersion(", 1)[0]
        self.assertLess(method.index("fetchVersionMetadata"), method.index("validateGameInstallPreflight"))
        self.assertLess(method.index("validateGameInstallPreflight"), method.index("buildPlan(metadataPlan)"))
        self.assertIn("unduhan game diblokir", self.backend.lower())
        installer = self.installer.split("JSONObject install(File instanceDir, Plan plan)", 1)[1].split("private DownloadItem downloadItem", 1)[0]
        self.assertLess(installer.index("estimate(plan)"), installer.index("downloadVerified(plan.client"))

    def test_estimate_counts_all_remaining_game_downloads_and_metadata_traffic(self):
        estimate = self.installer.split("JSONObject estimate(Plan plan)", 1)[1].split("JSONObject install(File instanceDir, Plan plan)", 1)[0]
        for marker in ("plan.metadataPreflightBytes", "clientRemaining", "libraryRemaining", "assetRemaining", "totalSessionNetwork", "requiredStorage", "MAX_TOTAL_BYTES"):
            self.assertIn(marker, estimate)
        self.assertIn("remainingBytes(plan.client)", estimate)
        self.assertIn("totalRemainingBytes(plan.libraries)", estimate)
        self.assertIn("totalRemainingBytes(plan.assets)", estimate)
        self.assertIn("MAX_PREFLIGHT_METADATA_BYTES", self.installer)
        self.assertIn("remainingMetadataBudget", self.installer)

    def test_preflight_evidence_never_labels_renderer_or_gameplay_as_verified(self):
        method = self.backend.split("private JSONObject validateGameInstallPreflight(", 1)[1].split("void cancelMinecraftInstallEstimate(", 1)[0]
        self.assertIn('"preflightEvidenceLevel", "PACKAGE_AND_JAVA_PROCESS_ONLY"', method)
        self.assertIn('"deviceEglSurfaceVerified", false', method)
        self.assertIn('"rendererDlopenVerified", false', method)
        self.assertIn('"deviceWorldRenderVerified", false', method)
        self.assertNotIn('"nativeLibrariesVerified", true', method)
        estimate = self.backend.split("void estimateMinecraftInstall(", 1)[1].split("void installMinecraftVersion(", 1)[0]
        self.assertIn("renderer hanya terpilih sebagai kandidat", estimate)

    def test_storage_unknown_or_unavailable_fails_closed(self):
        check = self.installer.split("private void checkStorage(", 1)[1].split("private void downloadVerified(", 1)[0]
        self.assertIn("available <= 0L", check)
        self.assertIn("AXIS memblokir unduhan", check)

    def test_installer_has_no_ungated_instance_version_plan_overload(self):
        self.assertNotIn('Plan buildPlan(File instanceDir, String versionId)', self.installer)
        self.assertNotIn('JSONObject install(File instanceDir, String versionId)', self.installer)

    def test_install_backend_requires_a_recent_preflight_token(self):
        method = self.backend.split("void installMinecraftVersion(", 1)[1].split("private void requireArm64GameInstall", 1)[0]
        self.assertIn("pendingGameInstalls.remove(key)", method)
        self.assertIn("pending == null", method)
        self.assertIn("validateGameInstallPreflight", method)

    def test_android_glfw_library_is_a_required_native_game_dependency(self):
        self.assertIn('"libglfw.so"', self.amethyst)
        self.assertIn('requireNative(nativeDirectory, "libglfw.so")', self.bootstrap)

    def test_download_resume_behavior_has_a_deterministic_java_integration_harness(self):
        script = (ROOT / "scripts/test_mojang_download_resume.sh").read_text(encoding="utf-8")
        java_test = (ROOT / "tests/mojang_installer/MojangRangeResumeIntegrationTest.java").read_text(encoding="utf-8")
        self.assertIn("MojangGameInstaller.java", script)
        self.assertIn("HTTP Range", java_test)
        self.assertIn("testServerWithoutRangeDoesNotRestartPayload", java_test)
        self.assertIn("testChecksumMismatchIsNeverRetried", java_test)

    def test_large_downloads_resume_from_partial_bytes_and_never_restart_silently(self):
        self.assertIn('setRequestProperty("Range", "bytes=" + offset + "-")', self.installer)
        self.assertIn('validateContentRange(connection.getHeaderField("Content-Range"), offset, expectedSize)', self.installer)
        self.assertIn('Server tidak mendukung HTTP Range resume', self.installer)
        self.assertIn('Jalankan estimasi baru; file akan dihitung penuh', self.installer)
        self.assertIn('new FileOutputStream(partial, offset > 0L)', self.installer)
        self.assertIn('moveVerifiedPartial(partial, destination)', self.installer)

    def test_integrity_failures_discard_partial_but_interruption_keeps_progress(self):
        self.assertIn('if (integrityFailure)', self.installer)
        self.assertIn('partial.delete();', self.installer)
        self.assertIn('Keep verified progress so the next explicit retry can resume.', self.installer)
        self.assertIn('if (integrityFailure)', self.installer)

    def test_failed_estimate_invalidates_older_preflight_token(self):
        method = self.backend.split("void estimateMinecraftInstall(", 1)[1].split("void installMinecraftVersion(", 1)[0]
        self.assertIn('pendingGameInstalls.remove(pendingGameInstallKey(instanceId, versionId))', method)

    def test_estimate_distinguishes_verified_cache_from_resumable_partial_bytes(self):
        estimate = self.installer.split("JSONObject estimate(Plan plan)", 1)[1].split("JSONObject install(File instanceDir, Plan plan)", 1)[0]
        self.assertIn("verifiedBytes(plan.client)", estimate)
        self.assertIn("resumablePartialBytes(plan.client)", estimate)
        self.assertIn('result.put("resumablePartialBytes", resumablePartialBytes)', estimate)
        self.assertIn('result.put("cachedBytes", cachedBytes)', estimate)
        self.assertIn('new File(destination.getParentFile(), destination.getName() + ".axis-part")', self.installer)
        self.assertIn("File parsial lama yang akan dilanjutkan", self.js)

    def test_estimate_discloses_protocol_overhead_exclusion_and_resume_mode(self):
        self.assertIn('payloadEstimateExcludesHttpTlsRedirectOverhead', self.installer)
        self.assertIn('downloadResumeMode', self.installer)
        self.assertIn('tidak memasukkan overhead HTTP/TLS/redirect', self.js)
        self.assertIn('EGL Surface, GLFW window di child JVM', self.backend)
        self.assertIn('GAMEPLAY BELUM VERIFIED', self.js)
        self.assertIn('HTTP Range', self.js)

    def test_ui_shows_data_estimate_before_it_calls_install(self):
        action = self.js.split("action === 'install-game-files'", 1)[1].split("action === 'prepare-library'", 1)[0]
        self.assertIn("estimateMinecraftInstall", action)
        self.assertNotIn("call('installMinecraftVersion'", action)
        self.assertIn("gameInstallEstimate", self.js)
        self.assertIn("totalSessionNetworkMiB", self.js)

if __name__ == "__main__":
    unittest.main()
