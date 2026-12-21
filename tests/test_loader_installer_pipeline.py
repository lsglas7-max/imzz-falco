from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[1]

class LoaderInstallerPipelineTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.backend = (ROOT / "app/src/main/java/com/imzyyaxis/launcher/AxisBackend.java").read_text(encoding="utf-8")
        cls.runner = (ROOT / "app/src/main/java/com/imzyyaxis/launcher/AxisLoaderInstallerRunner.java").read_text(encoding="utf-8")
        cls.workflow = (ROOT / ".github/workflows/android.yml").read_text(encoding="utf-8")
        cls.runtime_profile = (ROOT / "app/src/main/java/com/imzyyaxis/launcher/MinecraftRuntimeProfile.java").read_text(encoding="utf-8")

    def test_forge_and_neoforge_invoke_client_installer_before_ready(self):
        self.assertIn('runVerifiedLoaderInstaller(instanceId, instanceDir, installer, "forge", mcVersion)', self.backend)
        self.assertIn('runVerifiedLoaderInstaller(instanceId, instanceDir, installer, "neoforge", mcVersion)', self.backend)
        self.assertIn('verifyInstalledLoaderProfile(new File(instanceDir, ".minecraft"), mcVersion, "forge", selected)', self.backend)
        self.assertIn('verifyInstalledLoaderProfile(new File(instanceDir, ".minecraft"), mcVersion, "neoforge", selected)', self.backend)
        self.assertLess(self.backend.index('runVerifiedLoaderInstaller(instanceId, instanceDir, installer, "forge", mcVersion)'),
                        self.backend.index('ref.item.put("libraryStatus", "FORGE_PROFILE_READY")'))

    def test_installer_requires_explicit_client_cli_and_bounded_process(self):
        self.assertIn('"installClient"', self.runner)
        self.assertIn('"install-client"', self.runner)
        self.assertIn('DEFAULT_TIMEOUT_MS', self.runner)
        self.assertIn('host.waitFor(processId)', self.runner)
        self.assertIn('host.signal(processId, true)', self.runner)
        self.assertIn('headless dengan aman', self.runner)

    def test_runtime_major_uses_mojang_metadata_first(self):
        self.assertIn('requiredJavaMajorForInstance', self.backend)
        self.assertIn('MinecraftRuntimeProfile.requiredJavaMajor(minecraftVersion, metadata)', self.backend)
        self.assertIn('optJSONObject("javaVersion")', self.runtime_profile)

    def test_maven_fallback_selects_by_group_and_allowlists_https_hosts(self):
        self.assertIn('loaderRepositoryForCoordinate(coordinate, loader)', self.backend)
        for host in ('maven.fabricmc.net', 'maven.quiltmc.org', 'maven.minecraftforge.net',
                     'maven.neoforged.net', 'repo.spongepowered.org', 'repo.maven.apache.org'):
            self.assertIn(host, self.backend)
        self.assertIn('"https".equalsIgnoreCase(url.getProtocol())', self.backend)

    def test_ci_runs_java8_compatible_installer_smoke_test(self):
        self.assertIn('tests/AxisLoaderInstallerRunnerSmokeTest.java', self.workflow)
        self.assertIn('javac --release 8 -Xlint:all,-options -Werror', self.workflow)
        self.assertIn('com.imzyyaxis.launcher.AxisLoaderInstallerRunnerSmokeTest', self.workflow)

if __name__ == "__main__":
    unittest.main()
