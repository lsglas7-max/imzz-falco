import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]

class ChildProcessLifecycleTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.service = (ROOT / "app/src/main/java/com/imzyyaxis/launcher/AxisGameRuntimeService.java").read_text(encoding="utf-8")
        cls.backend = (ROOT / "app/src/main/java/com/imzyyaxis/launcher/AxisBackend.java").read_text(encoding="utf-8")
        cls.activity = (ROOT / "app/src/main/java/com/imzyyaxis/launcher/MainActivity.java").read_text(encoding="utf-8")
        cls.manifest = (ROOT / "app/src/main/AndroidManifest.xml").read_text(encoding="utf-8")
        cls.process_host = (ROOT / "app/src/main/cpp/axis_process_host.cpp").read_text(encoding="utf-8")
        cls.smoke = (ROOT / "tests/AxisNativeEngineJniSmokeTest.java").read_text(encoding="utf-8")

    def test_notification_brand_is_axis_owned(self):
        self.assertIn('.setContentTitle("LAUNCHER BY IMZYY")', self.service)
        self.assertIn('new NotificationChannel(CHANNEL_ID,\n                "LAUNCHER BY IMZYY"', self.service)
        self.assertIn('"Hentikan game"', self.service)
        self.assertNotIn('setContentTitle("MojoLauncher")', self.service)

    def test_foreground_service_is_declared_for_android_14_plus(self):
        for marker in (
            'android.permission.FOREGROUND_SERVICE',
            'android.permission.FOREGROUND_SERVICE_SPECIAL_USE',
            'android.permission.POST_NOTIFICATIONS',
            'android:foregroundServiceType="specialUse"',
            'android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE',
        ):
            self.assertIn(marker, self.manifest)
        self.assertIn('ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE', self.service)

    def test_service_tracks_start_pid_stop_and_finish(self):
        for marker in (
            'ACTION_START', 'ACTION_PROCESS_STARTED', 'ACTION_STOP', 'ACTION_FINISH',
            'KEY_PARENT_PID', 'KEY_STOP_REQUESTED', 'KEY_PROCESS_ID', 'ACTION_STOP.equals(action)',
            'AxisJvmHost.signalProcessWithEscalation(processId)', 'stopForeground(true)',
        ):
            self.assertIn(marker, self.service)

    def test_backend_connects_child_lifecycle_to_notification_service(self):
        for marker in (
            'AxisGameRuntimeService.start(context)',
            'AxisGameRuntimeService.processStarted(context, session.processId',
            'AxisGameRuntimeService.requestStop(context)',
            'AxisGameRuntimeService.finish(context)',
            'AxisGameRuntimeService.isActive(context)',
            'gameLaunchActive || AxisGameRuntimeService.isActive(context)',
            'completeDeferredShutdown();',
        ):
            self.assertIn(marker, self.backend)
        shutdown = self.backend.split('    void shutdown() {', 1)[1].split('    private void completeDeferredShutdown()', 1)[0]
        self.assertIn('if (gameLaunchActive || AxisGameRuntimeService.isActive(context))', shutdown)
        self.assertIn('io.shutdown();', shutdown)
        self.assertNotIn('jvmHost.stopActive(false)', shutdown)
        self.assertIn('jvmHost.waitForExit(session)', self.backend)
        jvm_host = (ROOT / "app/src/main/java/com/imzyyaxis/launcher/AxisJvmHost.java").read_text(encoding="utf-8")
        self.assertIn('STOP_ESCALATOR.schedule(', jvm_host)
        self.assertIn('FORCE_STOP_DELAY_MS, TimeUnit.MILLISECONDS', jvm_host)
        self.assertIn('OWNED_CHILDREN.remove(session.processId, session.sessionId)', jvm_host)
        self.assertIn('sessionId.equals(OWNED_CHILDREN.get(processId))', jvm_host)
        self.assertIn('hasActiveSession()', jvm_host)

    def test_activity_destroy_does_not_detach_an_active_runtime(self):
        on_destroy = self.activity.split('protected void onDestroy()', 1)[1].split('public final class AxisJavascriptBridge', 1)[0]
        self.assertIn('backend.shutdown();', on_destroy)
        self.assertNotIn('AxisNativeEngine.detachGameHost();', on_destroy)
        self.assertIn('AxisNativeEngine.detachGameHost();', self.backend)

    def test_activity_requests_notification_permission_only_for_game_launch(self):
        self.assertIn('requestGameNotificationPermission()', self.activity)
        self.assertIn('android.Manifest.permission.POST_NOTIFICATIONS', self.activity)
        self.assertIn('requestGameNotificationPermission();\n            return backend.launchMinecraft();', self.activity)
        self.assertIn('requestGameNotificationPermission();\n            return backend.launchMinecraftToServer(serverAddress);', self.activity)

    def test_native_exec_failure_is_reported_before_child_pid_is_returned(self):
        for marker in ('pipe(execPipe)', 'FD_CLOEXEC', 'childReportExecFailure', 'read(execPipe[0]', 'execve(', 'PR_SET_PDEATHSIG, SIGKILL'):
            self.assertIn(marker, self.process_host)
        self.assertIn('verifyFailedExecReported()', self.smoke)
        self.assertIn('result != -2', self.smoke)

if __name__ == "__main__":
    unittest.main()
