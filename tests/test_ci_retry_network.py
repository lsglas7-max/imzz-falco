"""Regression tests for the CI network-retry helper (Maven Central 429/5xx flakes)."""

from __future__ import annotations

import os
import subprocess
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
HELPER = ROOT / "scripts/ci_retry_network.sh"

class CiRetryNetworkTests(unittest.TestCase):
    def run_helper(self, script_body: str, attempts: int = 3, hook: str = "") -> tuple[subprocess.CompletedProcess[str], Path]:
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        work = Path(temp.name)
        counter = work / "counter"
        command = work / "command.sh"
        command.write_text("#!/usr/bin/env bash\n" + script_body, encoding="utf-8")
        command.chmod(0o755)
        env = dict(os.environ, AXIS_RETRY_BASE_DELAY="0", AXIS_TEST_COUNTER=str(counter), AXIS_TEST_DIR=str(work))
        if hook:
            env["AXIS_RETRY_FINAL_HOOK"] = hook
        result = subprocess.run(
            ["bash", str(HELPER), str(attempts), "--", str(command)],
            text=True, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, env=env, check=False,
        )
        return result, work

    COUNTING = (
        'n=$(cat "$AXIS_TEST_COUNTER" 2>/dev/null || echo 0); n=$((n+1)); echo $n > "$AXIS_TEST_COUNTER"\n'
    )

    def test_retries_maven_download_failure_until_success(self) -> None:
        body = self.COUNTING + (
            'if [ "$n" -lt 3 ]; then echo "build-definitions.xml:343: Can\'t get https://repo.maven.apache.org/maven2/jsr305.jar"; exit 1; fi\n'
            'echo built; exit 0\n'
        )
        result, work = self.run_helper(body)
        self.assertEqual(result.returncode, 0, result.stdout)
        self.assertEqual((work / "counter").read_text().strip(), "3")

    def test_real_build_errors_are_not_retried(self) -> None:
        body = self.COUNTING + 'echo "error: cannot find symbol"; exit 7\n'
        result, work = self.run_helper(body)
        self.assertEqual(result.returncode, 7, result.stdout)
        self.assertEqual((work / "counter").read_text().strip(), "1")

    def test_gives_up_after_max_attempts_with_original_status(self) -> None:
        body = self.COUNTING + 'echo "Received status code 429 from server: Too Many Requests"; exit 3\n'
        result, work = self.run_helper(body, attempts=3)
        self.assertEqual(result.returncode, 3, result.stdout)
        self.assertEqual((work / "counter").read_text().strip(), "3")

    def test_fallback_hook_runs_once_before_the_last_attempt(self) -> None:
        body = self.COUNTING + (
            'if [ "$n" -lt 3 ]; then echo "Connection reset"; exit 1; fi\n'
            'test -f "$AXIS_TEST_DIR/hook-ran" || exit 9\n'
        )
        result, work = self.run_helper(body, attempts=3, hook='echo x >> "$AXIS_TEST_DIR/hook-ran"')
        self.assertEqual(result.returncode, 0, result.stdout)
        self.assertEqual((work / "hook-ran").read_text().count("x"), 1)

    def test_lwjgl_and_amethyst_builds_use_the_retry_helper(self) -> None:
        lwjgl = (ROOT / "scripts/build_android_lwjgl_bundle.sh").read_text(encoding="utf-8")
        workflow = (ROOT / ".github/workflows/android.yml").read_text(encoding="utf-8")
        self.assertIn("ci_retry_network.sh", lwjgl)
        self.assertIn("ci_retry_network.sh", workflow)
        self.assertIn(":jre_lwjgl3glfw:build", workflow)

if __name__ == "__main__":
    unittest.main()
