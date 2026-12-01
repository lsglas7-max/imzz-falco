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

    def test_game_lifecycle_is_not_claimed_integrated(self):
        self.assertEqual(self.backend.count('c.put("minecraftGameLifecycleIntegrated", false)'), 2)
        self.assertNotIn('c.put("minecraftGameLifecycleIntegrated", true)', self.backend)

    def test_mobileglues_and_gl4es_availability_is_separate_from_device_gameplay(self):
        for renderer in ("mobileglues", "gl4es"):
            start = self.backend.index(f'.put("id", "{renderer}")')
            end = self.backend.index('));', start)
            entry = self.backend[start:end]
            self.assertIn('.put("available", ' + ('mobileGluesSelectable' if renderer == 'mobileglues' else 'gl4esSelectable') + ')', entry)
            self.assertIn('.put("androidHostBridgeReady", ', entry)
            self.assertIn('.put("deviceVerified", false)', entry)
            self.assertIn('.put("minecraftGameBridgeReady", false)', entry)
        for renderer in ("angle",):
            start = self.backend.index(f'.put("id", "{renderer}")')
            end = self.backend.index('));', start)
            entry = self.backend[start:end]
            self.assertIn('.put("available", false)', entry)
            self.assertIn('.put("minecraftGameBridgeReady", false)', entry)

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

    def test_builtin_android_lwjgl_bundle_is_provisioned_before_java_screen_refresh(self):
        manager = (ROOT / "app/src/main/java/com/imzyyaxis/launcher/AndroidLwjglNativeBundleManager.java").read_text(encoding="utf-8")
        self.assertIn("synchronized boolean ensureBundledLwjgl333()", manager)
        self.assertIn('runtime/axis-lwjgl-android-3.3.3-arm64.zip', manager)
        self.assertIn("lwjglNativeBundles.ensureBundledLwjgl333()", self.backend)
        self.assertIn("if (!shuttingDown && !resourcesClosed) dispatchState();", self.backend)

    def test_renderer_and_window_bridge_status_are_not_device_test_claims(self):
        for marker in (
            'status.put("androidLwjglWindowBridgePackaged", androidGlfwNativePackaged)',
            'status.put("nativeRendererPathWired", fullNativeHostBridgePackaged && (mobileGluesPackaged || gl4esPackaged))',
            'boolean fullNativeHostBridgePackaged = hasMinecraftNativeHostBridge();',
            'status.put("nativeRendererDeviceVerified", false)',
            'status.put("minecraftReady", false)',
        ):
            self.assertIn(marker, self.backend)

    def test_ci_validates_actual_lwjgl_bundle_roles_after_cross_build(self):
        workflow = (ROOT / ".github/workflows/android.yml").read_text(encoding="utf-8")
        self.assertIn('Pinned Android LWJGL bundle manifest and native files: PASS', workflow)
        self.assertIn('if "openal" in modules:', workflow)
        self.assertIn('lib/arm64-v8a/liblwjgl_opengl.so', workflow)

    def test_source_checksum_verifier_is_included(self):
        verifier = ROOT / "scripts/verify_source_checksums.sh"
        self.assertTrue(verifier.is_file())
        self.assertIn("sha256sum --check --strict", verifier.read_text(encoding="utf-8"))
        readme = (ROOT / "README.md").read_text(encoding="utf-8")
        self.assertIn("org.lwjgl.glfw", readme)
        self.assertIn("org.lwjgl.glfw", readme)
        self.assertIn("gameplay", readme.lower())
        self.assertIn("end-to-end", readme.lower())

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

    def test_androidx_keep_annotation_dependency_is_declared_for_jni_entrypoints(self):
        self.assertIn("implementation 'androidx.annotation:annotation:1.11.0'", self.gradle)
        settings = (ROOT / "settings.gradle").read_text(encoding="utf-8")
        self.assertIn("google()", settings)
        jre_utils = (ROOT / "app/src/main/java/net/kdt/pojavlaunch/utils/JREUtils.java").read_text(encoding="utf-8")
        callback_bridge = (ROOT / "app/src/main/java/org/lwjgl/glfw/CallbackBridge.java").read_text(encoding="utf-8")
        for source in (jre_utils, callback_bridge):
            self.assertIn("import androidx.annotation.Keep;", source)
            self.assertIn("@Keep", source)

    def test_release_version_is_bumped(self):
        version_code = re.search(r"\bversionCode\s+(\d+)", self.gradle)
        version_name = re.search(r"\bversionName\s+['\"]([^'\"]+)['\"]", self.gradle)
        self.assertIsNotNone(version_code)
        self.assertIsNotNone(version_name)
        self.assertEqual(version_code.group(1), "44")
        self.assertEqual(version_name.group(1), "1.36.4-gradle-asset-staging-fix")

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

    def test_amethyst_checkout_pins_source_and_retries_https_submodules(self):
        workflow = (ROOT / ".github/workflows/android.yml").read_text(encoding="utf-8")
        checkout = workflow.split("- name: Checkout pinned Amethyst Android GLFW/EGL compatibility source", 1)[1].split("- name: Build and import selective Amethyst LWJGL 3 Android bridge", 1)[0]
        self.assertIn("ref: v3_openjdk", checkout)
        self.assertIn("fetch-depth: 0", checkout)
        self.assertIn("submodules: false", checkout)
        self.assertIn('git -C "$UPSTREAM" checkout --detach "$EXPECTED_COMMIT"', checkout)
        self.assertIn('EXPECTED_COMMIT="9423d60"', checkout)
        self.assertIn('git config --global --add url."https://github.com/".insteadOf "git@github.com:"', checkout)
        self.assertIn("submodule update --init --recursive --jobs 4", checkout)
        self.assertIn('for attempt in 1 2 3; do', checkout)
        self.assertIn('submodule status --recursive', checkout)

    def test_ci_sdk_setup_and_failure_diagnostics_are_fail_closed(self):
        workflow = (ROOT / ".github/workflows/android.yml").read_text(encoding="utf-8")
        for package in ("platforms;android-35", "platforms;android-37.0", "build-tools;36.0.0",
                        "ndk;28.2.13676358", "ndk;27.3.13750724", "cmake;3.22.1"):
            self.assertIn(package, workflow)
        self.assertIn('$ANDROID_HOME/platforms/android-37.0', workflow)
        self.assertNotIn('platforms;android-37 ', workflow)
        self.assertNotIn("sdkmanager --licenses", workflow)
        self.assertIn('local log="$RUNNER_TEMP/axis-gradle-${stage}.log"', workflow)
        self.assertIn('status=$?', workflow)
        self.assertIn('> "$log" 2>&1', workflow)
        self.assertIn('sed -n "${failure_line},${context_end}p"', workflow)
        self.assertNotIn('tee "$RUNNER_TEMP/axis-gradle-build.log"', workflow)
        self.assertIn("run_gradle_stage apk-package :app:assembleDebug", workflow)
        self.assertIn("Upload Gradle diagnostics even when a build step fails", workflow)
        self.assertIn("if: always()", workflow)
        provenance_step = workflow.split("- name: Generate APK and native SHA-256 provenance", 1)[1]
        self.assertIn('GL4ES_REVISION=$(find app/.cxx -name axis-gl4es-source-revision.txt', provenance_step)
        self.assertIn('MOBILEGLUES_REVISION=$(find app/.cxx -name axis-mobileglues-source-revision.txt', provenance_step)

if __name__ == "__main__":
    unittest.main()
