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
            'signalGameSurfaceProcess(this, processId)', 'Process.sendSignal(processId, 15)', 'stopForeground(true)',
        ):
            self.assertIn(marker, self.service)

    def test_backend_connects_child_lifecycle_to_notification_service(self):
        for marker in (
            'AxisGameRuntimeService.start(context)',
            'AxisGameRuntimeService.processStarted(context, gamePid',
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
        self.assertIn('AxisEmbeddedGameHost.awaitExit(launched.status, launchedPid', self.backend)
        self.assertIn('ANDROID_JLI_EMBEDDED_GAME_PROCESS', self.backend)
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
        game_surface = (ROOT / "app/src/main/java/com/imzyyaxis/launcher/AxisGameSurfaceActivity.java").read_text(encoding="utf-8")
        self.assertIn('AxisNativeEngine.detachGameHost();', game_surface)
        self.assertIn('android:process=":axis_game"', self.manifest)

    def test_activity_requests_notification_permission_only_for_game_launch(self):
        self.assertIn('requestGameNotificationPermission()', self.activity)
        self.assertIn('android.Manifest.permission.POST_NOTIFICATIONS', self.activity)
        self.assertIn('requestGameNotificationPermission();\n            return backend.launchMinecraft();', self.activity)
        self.assertIn('requestGameNotificationPermission();\n            return backend.launchMinecraftToServer(serverAddress);', self.activity)

    def test_embedded_jli_process_owns_surface_and_native_glfw(self):
        game_surface = (ROOT / "app/src/main/java/com/imzyyaxis/launcher/AxisGameSurfaceActivity.java").read_text(encoding="utf-8")
        native_jli = (ROOT / "app/src/main/cpp/axis_embedded_jvm.cpp").read_text(encoding="utf-8")
        surface_bridge = (ROOT / "app/src/main/cpp/axis_surface_bridge.cpp").read_text(encoding="utf-8")
        # The AXIS Activity delegates native-window ownership to the engine-only
        # Pojav host. The adapter controls linker/Activity/JNI/GLFW order, while
        # the first bind is marshalled to Android's main Surface callback thread.
        host = (ROOT / "app/src/main/java/com/imzyyaxis/launcher/AxisPojavEngineHost.java").read_text(encoding="utf-8")
        self.assertIn('CallbackBridge.ensureLoaded()', game_surface)
        bootstrap_start = game_surface.index("private void startGameHost(SurfaceHolder holder)")
        bootstrap_body = game_surface[bootstrap_start:]
        self.assertIn("initializePojavEngineOnMainThread(surface,", bootstrap_body)
        self.assertLess(bootstrap_body.index("initializePojavEngineOnMainThread(surface,"), bootstrap_body.index("AxisNativeEngine.launchEmbeddedJvm("))
        self.assertIn("Looper.getMainLooper()", game_surface)
        self.assertIn("completed.await(15, TimeUnit.SECONDS)", game_surface)
        for marker in (
            "platform.setLinkerSearchPath(linkerSearchPath)",
            "platform.bindActivity(activity)",
            "platform.ensureBridgeLoaded()",
            "platform.setupBridgeWindow(surface)",
        ):
            self.assertIn(marker, host)
        self.assertIn('JREUtils.setLdLibraryPath(path)', game_surface)
        self.assertIn('CallbackBridge.bindActivity(activity)', game_surface)
        self.assertIn('JREUtils.setupBridgeWindow(surface)', game_surface)
        jre_utils = (ROOT / "app/src/main/java/net/kdt/pojavlaunch/utils/JREUtils.java").read_text(encoding="utf-8")
        self.assertIn('public static native void setLdLibraryPath(String ldLibraryPath)', jre_utils)
        self.assertLess(jre_utils.index('System.loadLibrary("exithook")'), jre_utils.index('CallbackBridge.ensureLoaded()'))
        self.assertIn('JREUtils.releaseBridgeWindow()', game_surface)
        self.assertIn('AxisNativeEngine.launchEmbeddedJvm(', game_surface)
        self.assertIn('CallbackBridge.sendKey(', game_surface)
        self.assertIn('CallbackBridge.sendMouseButton(', game_surface)
        self.assertIn('CallbackBridge.sendScroll(', game_surface)
        self.assertIn('dlsym(gJliHandle, "JLI_Launch")', native_jli)

    def test_minecraft_surface_receives_android_frame_rate_hint(self):
        game_surface = (ROOT / "app/src/main/java/com/imzyyaxis/launcher/AxisGameSurfaceActivity.java").read_text(encoding="utf-8")
        native_jli = (ROOT / "app/src/main/cpp/axis_embedded_jvm.cpp").read_text(encoding="utf-8")
        surface_bridge = (ROOT / "app/src/main/cpp/axis_surface_bridge.cpp").read_text(encoding="utf-8")
        self.assertIn("applySurfaceFrameRateHint(holder.getSurface())", game_surface)
        self.assertIn("Build.VERSION_CODES.R", game_surface)
        self.assertIn("surface.setFrameRate((float) fpsCap, Surface.FRAME_RATE_COMPATIBILITY_DEFAULT)", game_surface)
        self.assertIn('request.put("fpsLimit", spec.fpsLimit)', self.backend)
        self.assertIn('request.put("vsync", spec.vsync)', self.backend)
        self.assertIn('NewGlobalRef(application)', native_jli)
        self.assertIn('setEnv("DALVIK_APPLICATION", applicationHandle)', native_jli)
        self.assertIn('setEnv("DALVIK_JAVAVM", vmHandle)', native_jli)
        self.assertIn('GetJavaVM(&artVm)', native_jli)
        self.assertIn('getApplication(), AxisEmbeddedGameHost.readArguments(launchRequest)', game_surface)
        self.assertIn('ANativeWindow_fromSurface(env, surface)', surface_bridge)
        callback_bridge = (ROOT / "app/src/main/java/org/lwjgl/glfw/CallbackBridge.java").read_text(encoding="utf-8")
        self.assertIn('System.loadLibrary("pojavexec")', callback_bridge)
        self.assertIn('nativeSendKey(', callback_bridge)
        self.assertIn('nativeSendScreenSize(', callback_bridge)
        installer = (ROOT / "app/src/main/java/com/imzyyaxis/launcher/AxisAmethystBackendInstaller.java").read_text(encoding="utf-8")
        self.assertIn('org/lwjgl/glfw/GLFW.class', installer)
        self.assertIn('org/lwjgl/glfw/CallbackBridge.class', installer)

    def test_native_exec_failure_is_reported_before_child_pid_is_returned(self):
        for marker in ('pipe(execPipe)', 'FD_CLOEXEC', 'childReportExecFailure', 'read(execPipe[0]', 'execve(', 'PR_SET_PDEATHSIG, SIGKILL'):
            self.assertIn(marker, self.process_host)
        self.assertIn('verifyFailedExecReported()', self.smoke)
        self.assertIn('result != -2', self.smoke)

if __name__ == "__main__":
    unittest.main()
