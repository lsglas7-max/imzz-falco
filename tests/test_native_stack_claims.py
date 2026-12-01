import re
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]

class NativeStackClaimTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.backend = (ROOT / "app/src/main/java/com/imzyyaxis/launcher/AxisBackend.java").read_text(encoding="utf-8")
        cls.audit = (ROOT / "docs/NATIVE_INTEGRATION_AUDIT_V1_29.0.md").read_text(encoding="utf-8")
        cls.gradle = (ROOT / "app/build.gradle").read_text(encoding="utf-8")

    def test_game_lifecycle_and_android_glfw_bridge_are_wired_to_amethyst(self):
        self.assertIn('c.put("minecraftGameLifecycleIntegrated", amethystBridge)', self.backend)
        self.assertIn('c.put("lwjglGlfwAndroidBackend", amethystBridge)', self.backend)
        self.assertIn('c.put("upstreamLwjglGlfwAndroidNativeAbi", amethystBridge)', self.backend)
        self.assertIn('c.put("minecraftRendererGameBridgeReady", gameRendererBridge)', self.backend)
        self.assertIn('status.put("minecraftGlfwWindowTouchIntegrated", amethystBridge)', self.backend)
        activity = (ROOT / "app/src/main/java/com/imzyyaxis/launcher/AxisGameSurfaceActivity.java").read_text(encoding="utf-8")
        self.assertIn("AxisAmethystBackendInstaller.verifyGameRuntimeLibraries(nativeDir, renderer)", activity)
        self.assertIn('.put("stage", "jvm-starting")', activity)
        self.assertIn('AxisEmbeddedGameHost.readStatus(statusFile)', activity)

    def test_mobileglues_and_gl4es_are_connected_game_renderers(self):
        for renderer in ("mobileglues", "gl4es"):
            start = self.backend.index(f'.put("id", "{renderer}")')
            end = self.backend.index('));', start)
            entry = self.backend[start:end]
            self.assertIn('.put("available", gles', entry)
            self.assertIn('.put("minecraftGameBridgeReady", gameBridge', entry)
        self.assertIn('"AMETHYST_RENDERER", "opengles_mobileglues"', (ROOT / "app/src/main/cpp/axis_embedded_jvm.cpp").read_text(encoding="utf-8"))

    def test_android_game_bootstrap_wraps_mojang_main_and_preloads_runtime(self):
        host = (ROOT / "app/src/main/java/com/imzyyaxis/launcher/AxisJvmHost.java").read_text(encoding="utf-8")
        bootstrap = (ROOT / "axis-runtime-bridge/src/main/java/com/imzyyaxis/runtime/AxisGameBootstrap.java").read_text(encoding="utf-8")
        self.assertIn("buildEmbeddedGameArguments", host)
        self.assertIn('"com.imzyyaxis.runtime.AxisGameBootstrap"', host)
        for marker in ('System.load(requireNative(nativeDirectory, "liblwjgl.so")',
                        'System.load(requireNative(nativeDirectory, "liblwjgl_opengl.so")',
                        'System.load(requireNative(nativeDirectory, "libopenal.so")',
                        'Class.forName("org.lwjgl.glfw.CallbackBridge", true, loader)',
                        'Class.forName(args[0], true, loader)'):
            self.assertIn(marker, bootstrap)

    def test_renderer_preference_only_accepts_integrated_android_backends(self):
        self.assertIn('AxisJvmHost.resolveRenderer(spec.rendererPreference, nativeLibraryDir', self.backend)
        self.assertIn('if (!hasAmethystGameBridge()) return error("Bundle Android GLFW/JNI Amethyst belum lengkap pada APK ini.")', self.backend)
        self.assertIn('AxisEmbeddedGameHost.createSession(context)', self.backend)
        self.assertIn('AxisJvmHost.buildEmbeddedGameArguments', self.backend)

    def test_renderer_ui_separates_installed_library_from_game_readiness(self):
        js = (ROOT / "app/src/main/assets/axis.js").read_text(encoding="utf-8")
        self.assertIn("Minecraft game bridge:", js)
        self.assertIn("LIBRARY ONLY", js)
        self.assertIn("GAME READY", js)

    def test_zink_and_virgl_are_fail_closed(self):
        for marker in (
            'if ("zink".equals(value)) {\n            return error(',
            'if ("virgl".equals(value)) {\n            return error(',
        ):
            self.assertIn(marker, self.backend)

    def test_graphics_preferences_are_labeled_saved_only(self):
        self.assertIn('"SAVED_ONLY;MINECRAFT_FRAME_LOOP_AND_FRAMEBUFFER_NOT_CONNECTED"', self.backend)
        self.assertIn("Preferensi grafis disimpan.", self.backend)
        self.assertIn("autoPerformanceEnabled", self.backend)

    def test_glfw_metadata_role_is_kept_but_not_required_as_lwjgl_jni(self):
        builder = (ROOT / "app/src/main/java/com/imzyyaxis/launcher/MinecraftLaunchSpecBuilder.java").read_text(encoding="utf-8")
        manager = (ROOT / "app/src/main/java/com/imzyyaxis/launcher/AndroidLwjglNativeBundleManager.java").read_text(encoding="utf-8")
        self.assertIn("modules.add(role)", builder)
        self.assertNotIn('if (major == 3 && "glfw".equals(role)) continue;', builder)
        policy = manager.split("static Set<String> nativeBundleRequiredModules", 1)[1].split("private static String cleanModule", 1)[0]
        self.assertIn('result.remove("glfw")', policy)
        self.assertIn('result.remove("openal")', policy)
        self.assertIn('result.remove("jemalloc")', policy)
        self.assertIn('-Dorg.lwjgl.system.allocator=system', (ROOT / "app/src/main/java/com/imzyyaxis/launcher/MinecraftLaunchSpecBuilder.java").read_text(encoding="utf-8"))
        self.assertIn('nativeBundleRequiredModules(requiredMajor, requiredLwjglModules)', self.backend)

    def test_screenshot_native_modules_remain_required_except_platform_or_system_allocator_roles(self):
        manager = (ROOT / "app/src/main/java/com/imzyyaxis/launcher/AndroidLwjglNativeBundleManager.java").read_text(encoding="utf-8")
        policy = manager.split("static Set<String> nativeBundleRequiredModules", 1)[1].split("private static String cleanModule", 1)[0]
        java_test = (ROOT / "app/src/test/java/com/imzyyaxis/launcher/AndroidLwjglNativeBundleManagerTest.java").read_text(encoding="utf-8")
        for module in ("nanovg", "stb", "tinyfd", "vma"):
            self.assertNotIn(f'result.remove("{module}")', policy)
            self.assertIn(f'"{module}"', java_test)
        self.assertIn('ensureBundledLwjgl333(requiredNativeModules)', manager)
        self.assertIn('findCompatibleBundle(3, "3.3.3", requiredNativeModules)', manager)

    def test_android_lwjgl_build_does_not_require_nonexistent_glfw_jni(self):
        script = (ROOT / "scripts/build_android_lwjgl_bundle.sh").read_text(encoding="utf-8")
        self.assertIn('for MODULE in opengl', script)
        self.assertIn('GLFW_JNI="$(find_one liblwjgl_glfw.so)"', script)
        self.assertIn('if [[ -n "$GLFW_JNI" ]]', script)
        self.assertNotIn('Missing required Android LWJGL module: liblwjgl_glfw.so', script)
        self.assertNotIn('Missing required Android LWJGL module: liblwjgl_openal.so', script)
        self.assertIn('libopenal.so', (ROOT / "app/src/main/cpp/CMakeLists.txt").read_text(encoding="utf-8"))

    def test_adaptive_fps_toggle_is_connected_to_launch_preflight(self):
        html = (ROOT / "app/src/main/assets/index.html").read_text(encoding="utf-8")
        js = (ROOT / "app/src/main/assets/axis.js").read_text(encoding="utf-8")
        optimizer = (ROOT / "app/src/main/java/com/imzyyaxis/launcher/MinecraftPerformanceOptimizer.java").read_text(encoding="utf-8")
        assets = (ROOT / "app/src/main/java/com/imzyyaxis/launcher/InstanceAssetManager.java").read_text(encoding="utf-8")
        self.assertIn('id="instance-auto-performance"', html)
        self.assertIn("$('#instance-auto-performance').checked", js)
        self.assertIn("applyAutomaticPerformanceProfile(gameDir, performanceProfile)", self.backend)
        self.assertIn("original-managed-options.json", assets)
        self.assertIn("THERMAL_SAFE", optimizer)
        self.assertIn("displayRefreshHz >= 165.0f", optimizer)

    def test_ci_validates_actual_lwjgl_bundle_roles_after_cross_build(self):
        workflow = (ROOT / ".github/workflows/android.yml").read_text(encoding="utf-8")
        self.assertIn('Pinned Android LWJGL bundle manifest and native files: PASS', workflow)
        self.assertIn('if "openal" in modules:', workflow)
        self.assertIn('if "jemalloc" in modules:', workflow)
        self.assertIn('lib/arm64-v8a/liblwjgl_opengl.so', workflow)
        self.assertIn('assets/runtime/axis-lwjgl-android-3.3.3-arm64.zip', workflow)
        self.assertIn('Final APK embedded Android/Bionic ARM64 LWJGL bundle: PASS', workflow)

    def test_source_checksum_verifier_is_included(self):
        verifier = ROOT / "scripts/verify_source_checksums.sh"
        self.assertTrue(verifier.is_file())
        self.assertIn("sha256sum --check --strict", verifier.read_text(encoding="utf-8"))
        readme = (ROOT / "README.md").read_text(encoding="utf-8")
        self.assertIn("org.lwjgl.glfw", readme)
        self.assertIn("does not by itself make Minecraft's GLFW initialization playable", readme)

    def test_skin_studio_builds_textured_minecraft_character_model(self):
        html = (ROOT / "app/src/main/assets/index.html").read_text(encoding="utf-8")
        js = (ROOT / "app/src/main/assets/axis.js").read_text(encoding="utf-8")
        css = (ROOT / "app/src/main/assets/axis-premium.css").read_text(encoding="utf-8")
        backend = (ROOT / "app/src/main/java/com/imzyyaxis/launcher/AxisBackend.java").read_text(encoding="utf-8")
        activity = (ROOT / "app/src/main/java/com/imzyyaxis/launcher/MainActivity.java").read_text(encoding="utf-8")
        self.assertIn('id="skin-stage"', html)
        self.assertIn('data-action="skin-model"', html)
        self.assertIn('skin-face', js)
        self.assertIn('background-size:256px 256px', css)
        self.assertIn('String getSkinPreview(String fileName)', backend)
        self.assertIn('getSkinPreview(String fileName)', activity)
        self.assertIn('copyLegacySkinUv', backend)
        self.assertIn('targetHeight == 32', backend)
        self.assertIn('source.getHeight() * 64 / source.getWidth()', backend)

    def test_multiplayer_join_not_claimed(self):
        self.assertIn('c.put("multiplayerJoin", false)', self.backend)

    def test_audit_covers_all_eight_requested_groups(self):
        for marker in (
            "LWJGL 2 and LWJGL 3 Android ARM64/Bionic",
            "Real Android `libglfw.so`",
            "GL4ES",
            "MobileGlues",
            "Zink/Vulkan",
            "VirGL",
            "LWJGL OpenAL binding",
            "Replace Mojang desktop natives",
            "Attach touch overlay",
            "FPS pacing, VSync and render scale",
            "Join LAN and online multiplayer",
        ):
            self.assertIn(marker, self.audit)

    def test_android_linker_namespace_receives_runtime_and_native_search_paths(self):
        activity = (ROOT / "app/src/main/java/com/imzyyaxis/launcher/AxisGameSurfaceActivity.java").read_text(encoding="utf-8")
        jre_utils = (ROOT / "app/src/main/java/net/kdt/pojavlaunch/utils/JREUtils.java").read_text(encoding="utf-8")
        self.assertIn("buildNativeLinkerSearchPath(File nativeDirectory, File runtimeRoot)", activity)
        for directory in ("lib/server", "lib/jli", "lib/aarch64/server"):
            self.assertIn('"' + directory + '"', activity)
        self.assertIn("JREUtils.setLdLibraryPath(buildNativeLinkerSearchPath(nativeDir, runtimeRoot))", activity)
        self.assertIn("native void setLdLibraryPath(String ldLibraryPath)", jre_utils)

    def test_embedded_jvm_exports_stable_art_application_and_vm_handles(self):
        native_jli = (ROOT / "app/src/main/cpp/axis_embedded_jvm.cpp").read_text(encoding="utf-8")
        native_engine = (ROOT / "app/src/main/java/com/imzyyaxis/launcher/AxisNativeEngine.java").read_text(encoding="utf-8")
        bootstrap = (ROOT / "axis-runtime-bridge/src/main/java/com/imzyyaxis/runtime/AxisGameBootstrap.java").read_text(encoding="utf-8")
        for marker in (
            "NewGlobalRef(application)", "GetJavaVM(&artVm)",
            'setEnv("DALVIK_APPLICATION", applicationHandle)',
            'setEnv("DALVIK_JAVAVM", vmHandle)',
        ):
            self.assertIn(marker, native_jli)
        self.assertIn("Application application", native_engine)
        self.assertIn('requireEnvironment("DALVIK_APPLICATION")', bootstrap)
        self.assertIn('requireEnvironment("DALVIK_JAVAVM")', bootstrap)

    def test_release_version_is_bumped(self):
        version_code = re.search(r"\bversionCode\s+(\d+)", self.gradle)
        version_name = re.search(r"\bversionName\s+['\"]([^'\"]+)['\"]", self.gradle)
        self.assertIsNotNone(version_code)
        self.assertIsNotNone(version_name)
        self.assertEqual(version_code.group(1), "42")
        self.assertEqual(version_name.group(1), "1.39.0-game-native-integration")

    def test_input_status_distinguishes_queue_from_child_runtime_ipc(self):
        native_engine = (ROOT / "app/src/main/cpp/axisengine.cpp").read_text(encoding="utf-8")
        native_ipc = (ROOT / "app/src/main/cpp/axis_input_ipc.cpp").read_text(encoding="utf-8")
        smoke = (ROOT / "tests/AxisNativeEngineJniSmokeTest.java").read_text(encoding="utf-8")
        self.assertIn('inputIpcListening', native_engine)
        self.assertIn('childIpcConnected', native_engine)
        self.assertIn('const bool inputConnected = attached && childConnected;', native_engine)
        self.assertIn('axisengine_input_ipc_is_connected()', native_ipc)
        self.assertIn('childIpcConnected', smoke)
        self.assertIn('gameInputConnected', smoke)

    def test_workflow_rejects_duplicate_yaml_keys(self):
        workflow = (ROOT / ".github/workflows/android.yml").read_text(encoding="utf-8")
        self.assertIn("python3 scripts/verify_workflow_yaml.py .github/workflows/android.yml", workflow)
        self.assertIn("verify_workflow_yaml.py", workflow)
        gradle_toolchain_step = workflow.split("- name: Verify pinned Gradle toolchain", 1)[1].split("- name:", 1)[0]
        self.assertEqual(gradle_toolchain_step.count("shell:"), 1)

    def test_lwjgl_native_build_retries_transient_network_failures(self):
        workflow = (ROOT / ".github/workflows/android.yml").read_text(encoding="utf-8")
        lwjgl_step = workflow.split(
            "- name: Build and package pinned LWJGL 3.3.3 Android/Bionic ARM64 natives", 1
        )[1].split("- name:", 1)[0]
        self.assertIn("Acquire::Retries=3", lwjgl_step)
        self.assertIn("for attempt in 1 2 3", lwjgl_step)
        self.assertIn('tee "$RUNNER_TEMP/axis-lwjgl-build.log"', lwjgl_step)
        self.assertIn("${PIPESTATUS[0]}", lwjgl_step)
        self.assertIn("SocketTimeoutException", lwjgl_step)
        self.assertIn("Could not transfer", lwjgl_step)
        self.assertIn('exit "$status"', lwjgl_step)
        diagnostics = workflow.split(
            "- name: Upload Gradle diagnostics even when a build step fails", 1
        )[1].split("- name:", 1)[0]
        self.assertIn("axis-lwjgl-build.log", diagnostics)
        self.assertIn("axis-lwjgl-build-attempt-*.log", diagnostics)

    def test_amethyst_gradle_build_retries_transient_network_failures(self):
        workflow = (ROOT / ".github/workflows/android.yml").read_text(encoding="utf-8")
        amethyst_step = workflow.split(
            "- name: Build only Amethyst GLFW stub and Android native bridge outputs", 1
        )[1].split("- name:", 1)[0]
        self.assertIn("for attempt in 1 2 3", amethyst_step)
        self.assertIn("Amethyst checkout does not match the pinned revision.", amethyst_step)
        self.assertIn('tee "$RUNNER_TEMP/axis-amethyst-gradle-build.log"', amethyst_step)
        self.assertIn("${PIPESTATUS[0]}", amethyst_step)
        self.assertIn("Could not resolve", amethyst_step)
        self.assertIn("UnknownHostException", amethyst_step)
        self.assertIn('exit "$status"', amethyst_step)
        diagnostics = workflow.split(
            "- name: Upload Gradle diagnostics even when a build step fails", 1
        )[1].split("- name:", 1)[0]
        self.assertIn("axis-amethyst-gradle-build.log", diagnostics)
        self.assertIn("axis-amethyst-gradle-build-attempt-*.log", diagnostics)

    def test_ci_sdk_setup_and_failure_diagnostics_are_fail_closed(self):
        workflow = (ROOT / ".github/workflows/android.yml").read_text(encoding="utf-8")
        self.assertIn("packages: 'platform-tools'", workflow)
        self.assertIn("sdkmanager --install", workflow)
        for package in (
            '"platforms;android-35"', '"build-tools;36.0.0"',
            '"ndk;28.2.13676358"', '"ndk;27.3.13750724"', '"cmake;3.22.1"',
        ):
            self.assertIn(package, workflow)
        self.assertNotIn("platforms;android-37", workflow)
        self.assertIn('test -d "$ANDROID_HOME/platforms/android-35"', workflow)
        self.assertNotIn("sdkmanager --licenses", workflow)
        self.assertIn('tee "$RUNNER_TEMP/axis-gradle-build.log"', workflow)
        self.assertIn("Upload Gradle diagnostics even when a build step fails", workflow)
        self.assertIn("if: always()", workflow)
        provenance_step = workflow.split("- name: Generate APK and native SHA-256 provenance", 1)[1]
        self.assertIn('GL4ES_REVISION=$(find app/.cxx -name axis-gl4es-source-revision.txt', provenance_step)
        self.assertIn('MOBILEGLUES_REVISION=$(find app/.cxx -name axis-mobileglues-source-revision.txt', provenance_step)

if __name__ == "__main__":
    unittest.main()
