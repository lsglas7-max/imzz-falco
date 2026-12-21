#!/usr/bin/env python3
"""Run fast, offline structural checks before the Android Gradle build."""

from __future__ import annotations

import re
import shutil
import subprocess
import sys
import xml.etree.ElementTree as ET
import json
from html.parser import HTMLParser
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]

class IdCollector(HTMLParser):
    def __init__(self) -> None:
        super().__init__(convert_charrefs=True)
        self.ids: set[str] = set()
        self.duplicates: set[str] = set()

    def handle_starttag(self, tag: str, attrs: list[tuple[str, str | None]]) -> None:
        for key, value in attrs:
            if key == "id" and value:
                if value in self.ids:
                    self.duplicates.add(value)
                self.ids.add(value)

def fail(message: str) -> None:
    print(f"ERROR: {message}", file=sys.stderr)
    raise SystemExit(1)

def main() -> int:
    required = [
        ".github/workflows/android.yml",
        "app/build.gradle",
        "app/src/main/cpp/CMakeLists.txt",
        "app/src/main/cpp/axis_renderer_plugin.cpp",
        "app/src/main/cpp/axis_renderer_plugin.h",
        "app/src/main/cpp/axis_openal_host.cpp",
        "app/src/main/java/com/imzyyaxis/launcher/AxisEglContextHost.java",
        "app/src/main/java/com/imzyyaxis/launcher/AxisNativeRendererEngine.java",
        "app/src/main/java/net/kdt/pojavlaunch/utils/JREUtils.java",
        "app/src/main/java/com/imzyyaxis/launcher/AxisGameSurfaceActivity.java",
        "app/src/main/java/com/imzyyaxis/launcher/AxisPojavEngineHost.java",
        "tests/AxisPojavEngineHostTest.java",
        "docs/ZALITH_ENGINE_ONLY_ADOPTION.md",
        "app/src/main/java/com/imzyyaxis/launcher/AxisMicrosoftAuthManager.java",
        "app/src/main/java/com/imzyyaxis/launcher/AxisSecureTokenStore.java",
        "app/src/main/cpp/axisengine.cpp",
        "app/src/main/cpp/axis_process_host.cpp",
        "app/src/main/cpp/axis_input_ipc.cpp",
        "app/src/main/java/com/imzyyaxis/launcher/AxisNativeEngine.java",
        "axis-runtime-bridge/src/main/java/com/imzyyaxis/runtime/AxisGameBootstrap.java",
        "app/src/main/java/com/imzyyaxis/launcher/AxisJvmHost.java",
        "app/src/main/java/com/imzyyaxis/launcher/RuntimeArchiveManager.java",
        "app/src/main/java/com/imzyyaxis/launcher/AxisLoaderInstallerRunner.java",
        "app/src/test/java/com/imzyyaxis/launcher/AxisLoaderInstallerRunnerTest.java",
        "tests/AxisLoaderInstallerRunnerSmokeTest.java",
        "docs/LOADER_INSTALLER_EXECUTION_V1_39.4.md",
        "app/src/main/java/com/imzyyaxis/launcher/MinecraftAssetArchiveValidator.java",
        "app/src/test/java/com/imzyyaxis/launcher/MinecraftAssetArchiveValidatorTest.java",
        "app/src/main/java/com/imzyyaxis/launcher/MinecraftPerformanceOptimizer.java",
        "app/src/test/java/com/imzyyaxis/launcher/MinecraftPerformanceOptimizerTest.java",
        "tests/test_runtime_bootstrap.py",
        "tests/test_loader_installer_pipeline.py",
        "tests/test_clean_format.py",
        "axis-runtime-bridge/build.gradle",
        "axis-runtime-bridge/src/main/java/com/imzyyaxis/runtime/AxisRuntimeBridge.java",
        "axis-runtime-bridge/src/main/java/com/imzyyaxis/runtime/AxisLwjglEventConsumer.java",
        "axis-runtime-bridge/src/main/java/com/imzyyaxis/runtime/AxisLwjglEventSink.java",
        "axis-runtime-bridge/src/main/java/com/imzyyaxis/runtime/AxisGlfwAndroidBackend.java",
        "axis-runtime-bridge/src/main/java/com/imzyyaxis/runtime/AxisAndroidGameLoop.java",
        "axis-runtime-bridge/src/main/java/com/imzyyaxis/runtime/AxisOpenALAudioHost.java",
        "axis-runtime-bridge/src/test/java/com/imzyyaxis/runtime/AxisLwjglEventConsumerTest.java",
        "axis-runtime-bridge/src/test/java/com/imzyyaxis/runtime/AxisAndroidGameLoopTest.java",
        "axis-runtime-bridge/src/test/java/com/imzyyaxis/runtime/AxisRuntimeBridgeTestSuite.java",
        "axis-runtime-bridge/src/test/java/com/imzyyaxis/runtime/AxisInputIpcChildSmokeTest.java",
        "app/src/main/java/com/imzyyaxis/launcher/WorldExplorer.java",
        "app/src/main/cpp/axisengine_api.h",
        "app/src/main/cpp/axis_input_router.hpp",
        "app/src/main/java/com/imzyyaxis/launcher/AxisGameInputHostPort.java",
        "tests/axis_input_router_test.cpp",
        "tests/jni-stubs/AL/al.h",
        "tests/jni-stubs/AL/alc.h",
        "tests/jni-stubs/AL/openal_test_stub.cpp",
        "app/src/main/cpp/axis_vulkan_probe.cpp",
        "axis-desktop/build.gradle",
        "axis-desktop/src/main/java/com/imzyyaxis/desktop/DesktopPlatform.java",
        "axis-desktop/src/main/java/com/imzyyaxis/desktop/DesktopLaunchRequest.java",
        "axis-desktop/src/main/java/com/imzyyaxis/desktop/DesktopNativeExtractor.java",
        "axis-desktop/src/main/java/com/imzyyaxis/desktop/AxisDesktopRuntime.java",
        "axis-desktop/src/test/java/com/imzyyaxis/desktop/AxisDesktopRuntimeTest.java",
        "axis-runtime-bridge/src/main/java/com/imzyyaxis/runtime/AxisLwjglOpenALAdapter.java",
        "axis-runtime-bridge/src/test/java/com/imzyyaxis/runtime/AxisLwjglOpenALAdapterTest.java",
        "tests/AxisNativeEngineJniSmokeTest.java",
        "tests/AxisJvmHostLaunchSpecTest.java",
        "tests/jni-stubs/org/json/JSONException.java",
        "tests/jni-stubs/org/json/JSONObject.java",
        "tests/jni-stubs/org/json/JSONArray.java",
        "app/src/main/AndroidManifest.xml",
        "app/src/main/assets/index.html",
        "app/src/main/assets/axis.css",
        "app/src/main/assets/axis-premium.css",
        "app/src/main/assets/axis.js",
        "app/src/main/java/com/imzyyaxis/launcher/MainActivity.java",
        "app/src/main/java/com/imzyyaxis/launcher/AxisGameRuntimeService.java",
        "app/src/main/res/drawable/ic_stat_axis.xml",
        "app/src/main/java/com/imzyyaxis/launcher/AxisBackend.java",
        "app/src/main/java/com/imzyyaxis/launcher/GuestProfileStore.java",
        "app/src/main/java/com/imzyyaxis/launcher/AxisInviteCode.java",
        "app/src/main/java/com/imzyyaxis/launcher/AxisLanInvite.java",
        "app/src/main/java/com/imzyyaxis/launcher/AxisOnlineInvite.java",
        "app/src/main/java/com/imzyyaxis/launcher/AxisTcpTunnel.java",
        "app/src/main/java/com/imzyyaxis/launcher/AxisInviteService.java",
        "services/axis-invite-relay/server.js",
        "services/axis-invite-relay/package.json",
        "render.yaml",
        "app/src/main/java/com/imzyyaxis/launcher/RuntimeArchiveManager.java",
        "app/src/main/java/com/imzyyaxis/launcher/AxisLoaderInstallerRunner.java",
        "app/src/test/java/com/imzyyaxis/launcher/AxisLoaderInstallerRunnerTest.java",
        "tests/AxisLoaderInstallerRunnerSmokeTest.java",
        "docs/LOADER_INSTALLER_EXECUTION_V1_39.4.md",
        "app/src/main/java/com/imzyyaxis/launcher/MinecraftPerformanceOptimizer.java",
        "app/src/test/java/com/imzyyaxis/launcher/MinecraftPerformanceOptimizerTest.java",
        "app/src/main/java/com/imzyyaxis/launcher/MinecraftRuntimeProfile.java",
        "app/src/test/java/com/imzyyaxis/launcher/MinecraftRuntimeProfileTest.java",
        "app/src/main/java/com/imzyyaxis/launcher/MojangGameInstaller.java",
        "app/src/main/java/com/imzyyaxis/launcher/AndroidLwjglNativeBundleManager.java",
        "native-stack/android-lwjgl-bundle/README.md",
        "scripts/package_android_lwjgl_bundle.py",
        "tests/test_android_lwjgl_bundle_packager.py",
        "tests/test_native_stack_claims.py",
        "tests/test_child_process_lifecycle.py",
        "app/src/main/java/com/imzyyaxis/launcher/InstanceAssetManager.java",
        "app/src/main/java/com/imzyyaxis/launcher/InstanceBackupManager.java",
        "gradle/wrapper/gradle-wrapper.properties",
        "scripts/clean_format.py",
        "scripts/verify_gradle_bootstrap.py",
        "scripts/audit_android_native_stack.py",
        "tests/test_gradle_bootstrap.py",
        "tests/test_audit_android_native_stack.py",
        "docs/ENGINE_IMPLEMENTATION_STATUS.md",
        "docs/LOCAL_VALIDATION_V1_38.0.md",
        "docs/LOCAL_VALIDATION_V1_39.0.md",
        "docs/RUNTIME_PROCESS_LIFECYCLE_V1_30.0.md",
        "docs/LOCAL_VALIDATION_V1_30.0.md",
        "docs/NATIVE_INTEGRATION_AUDIT_V1_29.0.md",
        "docs/LOCAL_VALIDATION_V1_29.0.md",
        "docs/THIRD_PARTY.md",
        "native-stack/README.md",
        "native-stack/STACK_LOCK.json",
        "app/src/main/cpp/mojoexec-compat/paths.h",
        "app/src/main/java/git/artdeell/dnbootstrap/glfw/GLFWCursor.java",
        "tests/jni-stubs/android/view/Surface.java",
        "tests/jni-stubs/android/app/Application.java",
        "tests/jni-stubs/org/lwjgl/glfw/CallbackBridge.java",
        "app/src/main/java/git/artdeell/dnbootstrap/glfw/GLFW.java",
        "app/src/main/java/git/artdeell/mojoexec/MojoExec.java",
        "app/src/main/assets/third_party_licenses/GLFW-ZLIB.txt",
        "app/src/main/assets/third_party_licenses/MOJOEXEC-MIT.txt",
        "tests/test_engine_component_integration.py",
        "scripts/verify_engine_components.py",
        "tests/ui_contract_v1_16.json",
    ]
    missing = [name for name in required if not (ROOT / name).is_file()]
    if missing:
        fail("Missing project files: " + ", ".join(missing))

    try:
        ET.parse(ROOT / "app/src/main/AndroidManifest.xml")
        ET.parse(ROOT / "app/src/main/res/values/styles.xml")
    except ET.ParseError as exc:
        fail(f"Android XML parse error: {exc}")

    html = (ROOT / "app/src/main/assets/index.html").read_text(encoding="utf-8")
    if 'href="axis-premium.css"' not in html:
        fail("The monochrome glass stylesheet is not linked from the launcher shell")
    premium_css = (ROOT / "app/src/main/assets/axis-premium.css").read_text(encoding="utf-8")
    for marker in ("SF Pro Display", "backdrop-filter: blur", "prefers-reduced-motion", "axis-orbit"):
        if marker not in premium_css:
            fail(f"Premium theme requirement is missing: {marker}")
    collector = IdCollector()
    collector.feed(html)
    if collector.duplicates:
        fail("Duplicate HTML IDs: " + ", ".join(sorted(collector.duplicates)))

    js = (ROOT / "app/src/main/assets/axis.js").read_text(encoding="utf-8")
    java_bridge = (ROOT / "app/src/main/java/com/imzyyaxis/launcher/MainActivity.java").read_text(encoding="utf-8")
    for marker in ("DEFAULT_CONTROL_LAYOUT", "CONTROL_STORAGE_PREFIX", "axis-game-input", "AxisControlRuntime", "mouseMove", "mouseScroll", "tap", "hold", "toggle", "dispatchGameInput", "releaseAllControlInputs", "LOCAL PREVIEW ONLY"):
        if marker not in js:
            fail(f"AXIS Control Forge implementation marker is missing: {marker}")
    called_methods = set(re.findall(r"\bcall\(['\"]([A-Za-z0-9_]+)['\"]", js))
    bridge_methods = set(re.findall(r"public\s+(?:String|void)\s+([A-Za-z0-9_]+)\s*\(", java_bridge))
    missing_bridge = sorted(called_methods - bridge_methods)
    if missing_bridge:
        fail("JavaScript calls missing native bridge methods: " + ", ".join(missing_bridge))
    for required_method in (
        "startMicrosoftLogin", "logoutMicrosoft", "openMicrosoftVerification", "openEglSurfaceTest",
        "setInviteRelayUrl", "startLanInviteHost", "joinLanInvite", "startOnlineInviteHost", "joinOnlineInvite", "stopInviteSession",
        "prepareLibrary", "setRendererPreference", "requestCurseForgeImport", "requestOptiFineImport",
        "getInstanceAssets", "requestModPackageImport", "requestMrpackImport", "requestControlLayoutImport",
        "searchShaders", "installShader", "setShaderOptimization", "removeInstanceAsset",
        "cloneInstance", "requestInstanceExport", "requestInstanceImport", "saveInstanceLaunchOptions", "saveInstanceGraphicsOptions",
        "getWorlds", "inspectWorld", "saveWorldBase", "deleteWorldBase", "getGameInputStatus", "dispatchGameInput", "copyText",
        "launchMinecraft", "launchMinecraftToServer", "stopMinecraft",
    ):
        if required_method not in bridge_methods:
            fail(f"Native bridge method is missing: {required_method}")

    required_ids = {
        "guest-gate", "guest-username", "guest-password", "page-java", "microsoft-service-dot", "microsoft-account-status", "microsoft-account-name", "microsoft-login-button", "microsoft-logout-button", "microsoft-device-code",
        "runtime-list", "page-renderer", "renderer-list", "page-multiplayer",
        "invite-game-port", "lan-invite-code", "lan-invite-status", "invite-relay-url", "online-invite-port", "online-invite-code", "online-invite-user", "online-invite-status",
        "server-list", "game-progress-fill", "game-progress-label", "library-instance", "library-source", "renderer-instance", "renderer-choice", "library-status",
        "shader-instance", "shader-query", "shader-results", "shader-optimize-toggle", "installed-shader-list",
        "control-instance", "control-layout-list", "installed-mod-list", "installed-mod-count",
        "axis-game-stage", "axis-control-layer", "control-edit-toggle", "control-new-label",
        "control-new-key", "control-selected-mode", "control-selected-size", "control-step-type",
        "control-step-value", "control-combo-list", "control-mouse-enabled", "control-local-import",
        "control-export-json", "world-instance", "world-select", "world-search", "world-results", "world-tp-x", "world-base-name", "world-base-list", "instance-options-target", "instance-min-ram", "instance-max-ram", "instance-jvm-args",
    }
    absent_ids = sorted(required_ids - collector.ids)
    if absent_ids:
        fail("Required UI IDs are missing: " + ", ".join(absent_ids))

    main_activity = (ROOT / "app/src/main/java/com/imzyyaxis/launcher/MainActivity.java").read_text(encoding="utf-8")
    for lifecycle_method in ("onPause", "onDestroy"):
        occurrences = len(re.findall(r"protected\s+void\s+" + lifecycle_method + r"\s*\(", main_activity))
        if occurrences != 1:
            fail(f"MainActivity must declare exactly one {lifecycle_method} lifecycle method; found {occurrences}")
    if "AxisNativeEngine.releaseAllGameInput();" not in main_activity:
        fail("MainActivity must release held native game inputs when paused")
    if "backend.shutdown();" not in main_activity:
        fail("MainActivity destroy lifecycle must notify the backend")
    if "AxisNativeEngine.detachGameHost();" in main_activity:
        fail("MainActivity must not detach the game host before the foreground runtime confirms child exit")

    invite_files = (
        "app/src/main/java/com/imzyyaxis/launcher/AxisInviteCode.java",
        "app/src/main/java/com/imzyyaxis/launcher/AxisLanInvite.java",
        "app/src/main/java/com/imzyyaxis/launcher/AxisOnlineInvite.java",
        "app/src/main/java/com/imzyyaxis/launcher/AxisTcpTunnel.java",
        "app/src/main/java/com/imzyyaxis/launcher/AxisInviteService.java",
        "app/src/test/java/com/imzyyaxis/launcher/AxisInviteCodeTest.java",
        "app/src/test/java/com/imzyyaxis/launcher/AxisOnlineInviteTest.java",
        "services/axis-invite-relay/server.js",
        "services/axis-invite-relay/test/relay.test.js",
        "services/axis-invite-relay/package.json",
        "render.yaml",
    )
    for relative_path in invite_files:
        if not (ROOT / relative_path).is_file():
            fail(f"LAN/online invite implementation file is missing: {relative_path}")
    relay_server = (ROOT / "services/axis-invite-relay/server.js").read_text(encoding="utf-8")
    for marker in ("/v1/rooms", "/v1/relay", "authorization", "allocateStreamId", "HEARTBEAT_GRACE_MS", "MAX_GUESTS"):
        if marker not in relay_server:
            fail(f"Online invite relay implementation marker is missing: {marker}")
    relay_test = (ROOT / "services/axis-invite-relay/test/relay.test.js").read_text(encoding="utf-8")
    if "isolates colliding guest stream IDs while forwarding TCP frames" not in relay_test:
        fail("Online relay TCP forwarding integration test is missing")
    if "npm test" not in (ROOT / ".github/workflows/android.yml").read_text(encoding="utf-8"):
        fail("GitHub Actions is missing online invite relay tests")
    if "pull_request:" not in (ROOT / ".github/workflows/android.yml").read_text(encoding="utf-8"):
        fail("GitHub Actions must validate pull requests before merge")
    bundle_manager = (ROOT / "app/src/main/java/com/imzyyaxis/launcher/AndroidLwjglNativeBundleManager.java").read_text(encoding="utf-8")
    for marker in ("AXIS_ANDROID_LWJGL_NATIVE_BUNDLE", "validateArm64SharedObject", "sha256", "prepareChildNativeDirectory", "requiredModules", "expectedLwjgl3FileName", "containsAll(required)", "platformLibraries", "validatePlatformLibraryName"):
        if marker not in bundle_manager:
            fail("Android LWJGL bundle manager is missing: " + marker)
    packager = (ROOT / "scripts/package_android_lwjgl_bundle.py").read_text(encoding="utf-8")
    if "--dependency" not in packager or "platformLibraries" not in packager:
        fail("Android LWJGL bundle packager is missing platform dependency support")
    native_workflow = (ROOT / ".github/workflows/android.yml").read_text(encoding="utf-8")
    if "tests/test_android_lwjgl_bundle_packager.py" not in native_workflow:
        fail("GitHub Actions is missing the Android LWJGL native bundle packager tests")
    if ('assets/runtime/axis-lwjgl-android-3.3.3-arm64.zip' not in native_workflow
            or 'Final APK embedded Android/Bionic ARM64 LWJGL bundle: PASS' not in native_workflow):
        fail("GitHub Actions must verify the native LWJGL bundle inside the final APK")
    # The Amethyst GLFW/JNI bridge is packaged as a candidate only. The full
    # Surface/EGL/GLFW -> Minecraft world path remains device-unverified.
    capability_backend = (ROOT / "app/src/main/java/com/imzyyaxis/launcher/AxisBackend.java").read_text(encoding="utf-8")
    if 'c.put("minecraftGameLifecycleIntegrated", false)' not in capability_backend:
        fail("A packaged Amethyst bridge must not be advertised as a verified Minecraft lifecycle")
    for renderer in ("mobileglues", "gl4es"):
        start = capability_backend.find('.put("id", "' + renderer + '")')
        end = capability_backend.find('));', start)
        if start < 0 or end < 0:
            fail("Renderer capability record is missing: " + renderer)
        record = capability_backend[start:end]
        if '.put("available", false)' not in record or '.put("nativeCandidate", gles' not in record or '.put("minecraftGameBridgeReady", false)' not in record or '.put("deviceRenderVerified", false)' not in record:
            fail("Renderer candidate must remain distinct from a device-verified Minecraft render: " + renderer)
    if 'AxisJvmHost.buildEmbeddedGameArguments' not in capability_backend:
        fail("Minecraft launch does not route through the integrated child-JVM bootstrap")
    if '"FPS_CAP_AND_VSYNC_APPLIED_TO_OPTIONS_TXT;SURFACE_FRAME_RATE_HINT_ON_ANDROID_11_PLUS;RENDER_SCALE_SAVED_ONLY"' not in capability_backend:
        fail("Graphics capability must distinguish applied FPS/VSync from the still-unconnected render scale")
    if 'c.put("multiplayerJoin", false)' not in capability_backend:
        fail("End-to-end multiplayer join must remain false until a game session is proven")
    native_audit = (ROOT / "docs/NATIVE_INTEGRATION_AUDIT_V1_29.0.md").read_text(encoding="utf-8")
    for marker in ("LWJGL 2 and LWJGL 3", "Real Android `libglfw.so`", "Zink/Vulkan", "VirGL", "LWJGL OpenAL", "Replace Mojang desktop natives", "Attach touch overlay", "FPS pacing", "Join LAN and online multiplayer"):
        if marker not in native_audit:
            fail("Native integration audit is missing requirement: " + marker)

    backend = (ROOT / "app/src/main/java/com/imzyyaxis/launcher/AxisBackend.java").read_text(encoding="utf-8")
    if "prepareChildNativeDirectory" not in backend or "spec.nativeLibraryPath" not in backend:
        fail("The merged ARM64 native bundle path is not connected to the child JVM launch")
    if "requiredLwjglVersion(metadata)" not in backend or "requiredLwjglModules(metadata)" not in backend or "requiredLwjglModules);" not in backend:
        fail("Minecraft launch does not select a native bundle by the exact Mojang LWJGL version")
    lwjgl_builder = (ROOT / "app/src/main/java/com/imzyyaxis/launcher/MinecraftLaunchSpecBuilder.java").read_text(encoding="utf-8")
    lwjgl_manager = (ROOT / "app/src/main/java/com/imzyyaxis/launcher/AndroidLwjglNativeBundleManager.java").read_text(encoding="utf-8")
    if 'if (major == 3 && "glfw".equals(role)) continue;' in lwjgl_builder:
        fail("Mojang GLFW coordinate must remain in the logical LWJGL module set")
    if ('result.remove("glfw")' not in lwjgl_manager or 'result.remove("openal")' not in lwjgl_manager
            or 'result.remove("jemalloc")' not in lwjgl_manager
            or '-Dorg.lwjgl.system.allocator=system' not in lwjgl_builder
            or 'ensureBundledLwjgl333(requiredNativeModules)' not in lwjgl_manager):
        fail("Android GLFW/OpenAL and unavailable jemalloc must use the pinned Android runtime policy")

    manifest = (ROOT / "app/src/main/AndroidManifest.xml").read_text(encoding="utf-8")
    if 'android.permission.INTERNET' not in manifest:
        fail("INTERNET permission is missing from AndroidManifest.xml")

    gradle = (ROOT / "app/build.gradle").read_text(encoding="utf-8")
    runtime_manager = (ROOT / "app/src/main/java/com/imzyyaxis/launcher/RuntimeArchiveManager.java").read_text(encoding="utf-8")
    for marker in ("JAVA21_URL", "JAVA21_SHA256", "MAX_EXPANDED_BYTES", "extractTarXz", "safeArchivePath", "JNI_CreateJavaVM", "/system/bin/linker64"):
        if marker not in runtime_manager:
            fail("Android Java runtime bootstrap is missing: " + marker)
    if "org.apache.commons:commons-compress:1.28.0" not in gradle or "org.tukaani:xz:1.10" not in gradle:
        fail("TAR.XZ archive parser dependencies are missing from the app")
    if "downloadRecommendedJava21" not in (ROOT / "app/src/main/java/com/imzyyaxis/launcher/AxisBackend.java").read_text(encoding="utf-8"):
        fail("Java 21 runtime downloader is not connected to AxisBackend")
    version_code = re.search(r"\bversionCode\s+(\d+)", gradle)
    version_name = re.search(r"\bversionName\s+['\"]([^'\"]+)['\"]", gradle)
    if not version_code or not version_name:
        fail("Application versionCode/versionName is missing from app/build.gradle")
    if int(version_code.group(1)) != 52 or version_name.group(1) != "1.40.0-bedrock-hub-landscape":
        fail("Application versionCode/versionName does not match the v1.40.0 release")
    optimizer = (ROOT / "app/src/main/java/com/imzyyaxis/launcher/MinecraftPerformanceOptimizer.java").read_text(encoding="utf-8")
    instance_assets = (ROOT / "app/src/main/java/com/imzyyaxis/launcher/InstanceAssetManager.java").read_text(encoding="utf-8")
    graphics_ui = (ROOT / "app/src/main/assets/index.html").read_text(encoding="utf-8")
    graphics_js = (ROOT / "app/src/main/assets/axis.js").read_text(encoding="utf-8")
    for marker in ("THERMAL_SAFE", "renderDistance", "simulationDistance", "maxFps", "entityDistanceScaling", "mipmapLevels"):
        if marker not in optimizer:
            fail("Automatic Minecraft FPS profile is missing an optimization control: " + marker)
    if "original-managed-options.json" not in instance_assets or "MinecraftPerformanceOptimizer.managedOptionKeys()" not in instance_assets:
        fail("Automatic FPS profile must restore only managed options and preserve unrelated options.txt settings")
    if 'id="instance-auto-performance"' not in graphics_ui or "$('#instance-auto-performance').checked" not in graphics_js:
        fail("Automatic FPS optimization toggle is not connected to the graphics profile UI")
    backend_source = (ROOT / "app/src/main/java/com/imzyyaxis/launcher/AxisBackend.java").read_text(encoding="utf-8")
    game_activity = (ROOT / "app/src/main/java/com/imzyyaxis/launcher/AxisGameSurfaceActivity.java").read_text(encoding="utf-8")
    if "applyAutomaticPerformanceProfile(gameDir, performanceProfile)" not in backend_source:
        fail("Automatic FPS profile is not applied during Minecraft launch preflight")
    if ("applyManualFramePacingOptions(gameDir, fpsLimit, vsync)" not in backend_source
            or ".withFramePacing(fpsLimit, vsync)" not in backend_source
            or "enableVsync" not in optimizer):
        fail("Manual Minecraft FPS cap/VSync preferences are not connected to pre-launch options")
    if ("surface.setFrameRate((float) fpsCap, Surface.FRAME_RATE_COMPATIBILITY_DEFAULT)" not in game_activity
            or "Build.VERSION_CODES.R" not in game_activity):
        fail("Android 11+ frame-rate hint is not connected to the Minecraft Surface")
    archive_validator = (ROOT / "app/src/main/java/com/imzyyaxis/launcher/MinecraftAssetArchiveValidator.java").read_text(encoding="utf-8")
    asset_manager = (ROOT / "app/src/main/java/com/imzyyaxis/launcher/InstanceAssetManager.java").read_text(encoding="utf-8")
    main_activity = (ROOT / "app/src/main/java/com/imzyyaxis/launcher/MainActivity.java").read_text(encoding="utf-8")
    axis_js = (ROOT / "app/src/main/assets/axis.js").read_text(encoding="utf-8")
    asset_ui = (ROOT / "app/src/main/assets/index.html").read_text(encoding="utf-8")
    for marker in ("validateResourcePack", "validateShaderPack", "pack.mcmeta", "shaders/", "meta-inf/mods.toml"):
        if marker not in archive_validator:
            fail("Minecraft asset archive validation is missing: " + marker)
    for marker in ("importResourcePack", "importShaderPack", "resourcePacks"):
        if marker not in asset_manager:
            fail("Minecraft asset import/list support is missing: " + marker)
    for marker in ("REQUEST_RESOURCE_PACK", "REQUEST_SHADER_PACK", "requestResourcePackImport", "requestShaderPackImport"):
        if marker not in main_activity:
            fail("Android document picker is not connected for: " + marker)
    for marker in ("requestResourcePackImport", "requestShaderPackImport"):
        if marker not in main_activity:
            fail("WebView asset import bridge is missing: " + marker)
    if "installed-resourcepack-list" not in asset_ui or "import-shader-pack" not in asset_ui:
        fail("Resource pack or shader pack import control is missing from the WebView UI")
    for marker in ("lib/aarch64/jli",):
        if marker not in game_activity or marker not in (ROOT / "app/src/main/cpp/axis_embedded_jvm.cpp").read_text(encoding="utf-8") or marker not in (ROOT / "app/src/main/cpp/axis_process_host.cpp").read_text(encoding="utf-8"):
            fail("Android runtime linker search path is missing: " + marker)
    if 'c.put("minecraftExecution", false)' not in backend_source or 'status.put("minecraftReady", false)' not in backend_source:
        fail("Unverified renderer/JVM presence must not be reported as a fully working game")

    if "ndkVersion '28.2.13676358'" not in gradle:
        fail("Android NDK is not pinned to the project-required version")
    if "-DANDROID_STL=c++_shared" not in gradle or "libc++_shared.so" not in (ROOT / ".github/workflows/android.yml").read_text(encoding="utf-8"):
        fail("Shared Android C++ runtime is not selected and verified in the APK")
    workflow = (ROOT / ".github/workflows/android.yml").read_text(encoding="utf-8")
    required_sdk_packages = (
        '"platforms;android-35"', '"build-tools;36.0.0"',
        '"ndk;28.2.13676358"', '"ndk;27.3.13750724"', '"cmake;3.22.1"',
    )
    if "sdkmanager --install" not in workflow or any(package not in workflow for package in required_sdk_packages):
        fail("GitHub Actions does not install the exact Android SDK/NDK/CMake packages")
    if "platforms;android-37" in workflow or "platforms/android-37" in workflow:
        fail("GitHub Actions requests an unnecessary or invalid Android 37 platform package; this app compiles against API 35")
    if "compileSdk 35" not in gradle or 'test -d "$ANDROID_HOME/platforms/android-35"' not in workflow:
        fail("Android SDK platform installation does not match the app compileSdk")
    if "sdkmanager --licenses" in workflow or "yes | sdkmanager" in workflow:
        fail("SDK license acceptance must be handled by setup-android, not hidden in a best-effort shell command")
    if 'tee "$RUNNER_TEMP/axis-gradle-build.log"' not in workflow or "set -euo pipefail" not in workflow:
        fail("Gradle log capture must preserve the real build exit status")
    if "Upload Gradle diagnostics even when a build step fails" not in workflow or "if: always()" not in workflow:
        fail("GitHub Actions must upload build diagnostics after a failed APK build")
    if 'ndk;28.2.13676358' not in workflow:
        fail("GitHub Actions does not install the project's pinned Android NDK")
    if "1.40.0-bedrock-hub-landscape" not in gradle or "IMZYY-AXIS-LAUNCHER-LITE-v1.40.0-debug-APK" not in workflow:
        fail("Application version and GitHub Actions artifact name are out of sync")
    for release_marker in ("Build IMZYY AXIS Launcher Lite v1.40.0 APK", "versionCode='52'", "versionName='1.40.0-bedrock-hub-landscape-debug'"):
        if release_marker not in workflow:
            fail("GitHub Actions release metadata does not match app/build.gradle: " + release_marker)
    installer_runner = (ROOT / "app/src/main/java/com/imzyyaxis/launcher/AxisLoaderInstallerRunner.java").read_text(encoding="utf-8")
    for marker in ("--installClient", "--install-client", "ProcessHost", "DEFAULT_TIMEOUT_MS", "Installer melewati batas waktu"):
        if marker not in installer_runner:
            fail("Forge/NeoForge headless installer process runner is missing: " + marker)
    if "runVerifiedLoaderInstaller" not in backend_source or "verifyInstalledLoaderProfile" not in backend_source:
        fail("Forge/NeoForge must execute the client installer and verify its generated version profile before READY")
    release_gate_test = ROOT / "tests/test_release_hardening.py"
    if not release_gate_test.is_file() or "tests/test_release_hardening.py" not in workflow:
        fail("CI must run the strict Android gameplay/render compatibility gate tests")
    for marker in ('value.matches("auto|mobileglues|gl4es")', 'lwjglMajor != 3', '"3.3.3".equals(lwjglVersion)'):
        if marker not in backend_source:
            fail("Android gameplay compatibility gate is missing: " + marker)
    bootstrap_status = (ROOT / "axis-runtime-bridge/src/main/java/com/imzyyaxis/runtime/AxisGameBootstrap.java").read_text(encoding="utf-8")
    if '"minecraft-main-invoked"' not in bootstrap_status or 'worldRenderVerified' not in backend_source:
        fail("Minecraft launch status must not claim world rendering from a JVM main-method invocation")
    if "requiredJavaMajorForInstance" not in backend_source or "javaVersion" not in (ROOT / "app/src/main/java/com/imzyyaxis/launcher/MinecraftRuntimeProfile.java").read_text(encoding="utf-8"):
        fail("Loader installer runtime selection must honor Mojang javaVersion metadata")
    if "loaderRepositoryForCoordinate" not in backend_source or "maven.neoforged.net" not in backend_source:
        fail("Loader Maven dependency resolver is missing per-group repository selection")
    if "AxisLoaderInstallerRunnerSmokeTest" not in workflow or "javac --release 8" not in workflow:
        fail("GitHub Actions must compile and run the Java 8-compatible loader installer smoke test")
    if "tests/axis_input_router_test.cpp" not in workflow or "axis-input-router-test" not in workflow:
        fail("GitHub Actions is missing the native input router test step")
    if "scripts/verify_workflow_yaml.py .github/workflows/android.yml" not in workflow:
        fail("GitHub Actions is missing strict duplicate-key YAML validation")
    if not (ROOT / "scripts/verify_workflow_yaml.py").is_file():
        fail("Strict workflow YAML validator script is missing")
    if not (ROOT / "scripts/verify_source_checksums.sh").is_file():
        fail("Source checksum verification script is missing")
    if not (ROOT / "tests/test_clean_format.py").is_file() or "tests/test_clean_format.py" not in workflow:
        fail("CI must cover exclusion of upstream third_party sources from formatting checks")
    formatter = (ROOT / "scripts/clean_format.py").read_text(encoding="utf-8")
    if "third_party" not in formatter or "vendor" not in formatter:
        fail("First-party formatter must exclude vendored upstream dependency trees")
    if "axisengine_input_ipc_is_connected" not in (ROOT / "app/src/main/cpp/axisengine_api.h").read_text(encoding="utf-8"):
        fail("Native game-input status does not expose the child IPC connection state")
    if "childIpcConnected" not in (ROOT / "app/src/main/cpp/axisengine.cpp").read_text(encoding="utf-8"):
        fail("Native game-input status does not distinguish the child IPC connection")
    for marker in ("axis_process_host.cpp", "axis_input_ipc.cpp", "AxisNativeEngineJniSmokeTest", "AxisJvmHostLaunchSpecTest", "AxisLwjglEventConsumerTest", "AxisAndroidGameLoopTest", "AxisTouchControllerTest", "AxisInputIpcChildSmokeTest", "javac --release 8", ":app:testAxisRuntimeBridge"):
        if marker not in workflow:
            fail("GitHub Actions is missing JVM/IPC/consumer verification marker: " + marker)
    host_java = (ROOT / "app/src/main/java/com/imzyyaxis/launcher/AxisJvmHost.java").read_text(encoding="utf-8")
    for marker in ("probeRuntime", "launchMainClass", "waitForExit", "stopActive", "startGameInputIpc", "attachGameHost", "JNI_CreateJavaVM"):
        if marker not in host_java:
            fail(f"Android/Bionic child-JVM host API is missing: {marker}")
    if "app/src/main/java/com/imzyyaxis/launcher/AxisJvmHost.java" not in workflow:
        fail("GitHub Actions does not compile-check the Android/Bionic JVM host")
    for marker in ("launchMinecraftToServer", "stopMinecraft", "ANDROID_JLI_EMBEDDED_GAME_PROCESS"):
        if marker not in workflow:
            fail("GitHub Actions is missing the playable-process handoff check: " + marker)
    for marker in ("AXIS_MICROSOFT_CLIENT_ID", "libopenal.so", "AxisGameSurfaceActivity", "AxisEglContextHost"):
        if marker not in workflow and marker in ("libopenal.so",):
            fail("GitHub Actions does not verify OpenAL Soft native packaging")
    if "AXIS_MICROSOFT_CLIENT_ID" not in gradle or "buildConfig true" not in gradle:
        fail("Microsoft OAuth client ID is not configured as a generated BuildConfig field")
    if "axis_openal_host.cpp" not in workflow or "openal_test_stub.cpp" not in workflow:
        fail("GitHub Actions JNI smoke build does not compile the OpenAL JNI host with its test backend")
    if "verifyOpenAlJniBoundary" not in (ROOT / "tests/AxisNativeEngineJniSmokeTest.java").read_text(encoding="utf-8"):
        fail("GitHub Actions JNI smoke test does not execute the OpenAL JNI open/status/close boundary")
    if "assets/runtime/axis-runtime-bridge.jar" not in workflow:
        fail("GitHub Actions does not verify the child-JVM bridge JAR in the APK")
    for marker in ("scripts/audit_android_native_stack.py", "tests/test_audit_android_native_stack.py", "tests/test_amethyst_backend_packager.py", "scripts/verify_amethyst_backend.py", "python3 -m unittest tests/test_amethyst_backend_packager.py", "llvm-readelf", "native-stack-audit.json"):
        if marker not in workflow:
            fail("GitHub Actions is missing the Android native dependency audit: " + marker)
    bridge_gradle = (ROOT / "axis-runtime-bridge/build.gradle").read_text(encoding="utf-8")
    app_gradle = gradle
    if "JavaVersion.VERSION_1_8" not in bridge_gradle or "PrepareAxisRuntimeBridgeAssets" not in app_gradle or "addGeneratedSourceDirectory" not in app_gradle:
        fail("Runtime bridge Java compatibility or APK asset staging task is missing")

    root_gradle = (ROOT / "build.gradle").read_text(encoding="utf-8")
    wrapper = (ROOT / "gradle/wrapper/gradle-wrapper.properties").read_text(encoding="utf-8")
    if "version '9.5.0'" not in root_gradle or "gradle-9.9.3-bin.zip" not in wrapper:
        fail("AGP 9.5.0 / Gradle 9.9.3 toolchain pin changed")
    if "version = '1.40.0'" not in bridge_gradle:
        fail("Runtime bridge release metadata is out of sync")
    desktop_gradle = (ROOT / "axis-desktop/build.gradle").read_text(encoding="utf-8")
    settings = (ROOT / "settings.gradle").read_text(encoding="utf-8")
    if "include ':app', ':axis-runtime-bridge', ':axis-desktop'" not in settings:
        fail("AXIS desktop backend module is not part of the Gradle build")
    if "version = '1.40.0'" not in desktop_gradle or ":axis-desktop:test" not in workflow or ":axis-desktop:jar" not in workflow:
        fail("AXIS desktop backend source/tests are not versioned and run in CI")
    desktop_main = (ROOT / "axis-desktop/src/main/java/com/imzyyaxis/desktop/AxisDesktopRuntime.java").read_text(encoding="utf-8")
    for marker in ("ProcessBuilder", "java.library.path", "org.lwjgl.librarypath", "LD_LIBRARY_PATH"):
        if marker not in desktop_main:
            fail("Desktop runtime process backend is missing: " + marker)
    vulkan_probe = (ROOT / "app/src/main/cpp/axis_vulkan_probe.cpp").read_text(encoding="utf-8")
    native_engine = (ROOT / "app/src/main/java/com/imzyyaxis/launcher/AxisNativeEngine.java").read_text(encoding="utf-8")
    if "vkEnumeratePhysicalDevices" not in vulkan_probe or "nativeProbeVulkan" not in native_engine:
        fail("Android Vulkan physical-device probe is not connected through JNI")
    if "Java_com_imzyyaxis_launcher_AxisNativeEngine_nativeProbeVulkan" not in workflow:
        fail("GitHub Actions does not audit the Vulkan probe JNI export")
    lwjgl_adapter = (ROOT / "axis-runtime-bridge/src/main/java/com/imzyyaxis/runtime/AxisLwjglOpenALAdapter.java").read_text(encoding="utf-8")
    if ("System.loadLibrary(\"openal\")" not in lwjgl_adapter
            or "System.loadLibrary(\"lwjgl\")" not in lwjgl_adapter
            or "System.loadLibrary(\"lwjgl_openal\")" in lwjgl_adapter
            or "alcOpenDevice" not in lwjgl_adapter):
        fail("LWJGL OpenAL adapter must load OpenAL Soft + LWJGL core without a nonexistent lwjgl_openal module")
    if "AxisLwjglOpenALAdapter.java" not in workflow or "AxisLwjglOpenALAdapterTest" not in workflow:
        fail("GitHub Actions Java smoke compile omits the LWJGL OpenAL adapter or its test")
    for marker in ("axis-desktop/build/libs/axis-desktop-1.40.0.jar", "axis-desktop-runtime-sha256.txt", "AxisDesktopRuntime.class"):
        if marker not in workflow:
            fail("GitHub Actions does not verify/package the desktop backend artifact: " + marker)
    if "version '3.22.1'" not in gradle:
        fail("CMake version is not pinned to 3.22.1")
    if "JavaVersion.VERSION_17" not in gradle:
        fail("Android app compile options must remain on JDK 17")
    if "abiFilters 'arm64-v8a'" not in gradle:
        fail("The Android app must target arm64-v8a only")
    if "java-version: '17'" not in workflow:
        fail("GitHub Actions must use JDK 17")

    stack = json.loads((ROOT / "native-stack/STACK_LOCK.json").read_text(encoding="utf-8"))
    if (stack.get("projectVersion") != "1.40.0-bedrock-hub-landscape"
            or stack.get("versionCode") != 52
            or stack.get("build", {}).get("launcher") != "1.40.0-bedrock-hub-landscape"
            or stack.get("build", {}).get("versionCode") != 52):
        fail("Native stack inventory version is out of sync")
    runtime_pin = next((item for item in stack.get("runtimeDistributions", []) if item.get("id") == "android-openjdk-21-arm64"), None)
    if runtime_pin is None or runtime_pin.get("pinType") != "release-asset-sha256" or runtime_pin.get("targetAbi") != "arm64-v8a":
        fail("Pinned Android Java 21 ARM64 runtime distribution is missing from native-stack/STACK_LOCK.json")
    if runtime_pin.get("downloadUrl") not in runtime_manager or runtime_pin.get("pin") not in runtime_manager:
        fail("Runtime manager URL/SHA-256 does not match native-stack/STACK_LOCK.json")
    expected_toolchain = {"agp": "9.5.0", "gradle": "9.9.3", "ndk": "28.2.13676358", "cmake": "3.22.1", "jdk": "17"}
    if stack.get("toolchain") != expected_toolchain or stack.get("targetAbi") != ["arm64-v8a"]:
        fail("Native stack inventory toolchain/ABI does not match the required lock")
    components = stack.get("components", [])
    expected_openal_commit = "dc7d7054a5b4f3bec1dc23a42fd616a0847af948"
    openal_entry = next((item for item in components if item.get("id") == "openal-soft"), None)
    cmake_native = (ROOT / "app/src/main/cpp/CMakeLists.txt").read_text(encoding="utf-8")
    if (not openal_entry or openal_entry.get("version") != "1.24.3"
            or openal_entry.get("pinType") != "git-commit"
            or openal_entry.get("pin") != expected_openal_commit
            or not openal_entry.get("buildFromSource")):
        fail("OpenAL Soft 1.24.3 immutable source-build pin is missing from native inventory")
    if expected_openal_commit not in cmake_native or "GIT_SHALLOW FALSE" not in cmake_native:
        fail("OpenAL Soft CMake source must use the exact immutable commit")
    if not openal_entry.get("artifactChecksum", "").startswith("sha256-generated-by-android-ci"):
        fail("OpenAL native artifact SHA-256 evidence policy is missing")
    gl4es_entry = next((item for item in components if item.get("id") == "gl4es"), None)
    gl4es_markers = (
        "FetchContent_Declare(gl4es", "GIT_TAG v1.1.6",
        "FetchContent_MakeAvailable(gl4es)", "axis-gl4es-source-revision.txt",
        "AXIS_ANDROID_LIBRARY_OUTPUT_DIRECTORY", "target_link_libraries(axisengine PRIVATE OpenAL android",
        "OUTPUT_NAME ng_gl4es", 'SUFFIX ".so"',
    )
    if (not gl4es_entry or gl4es_entry.get("version") != "1.1.6"
            or gl4es_entry.get("pinType") != "git-tag"
            or gl4es_entry.get("pin") != "v1.1.6"
            or gl4es_entry.get("license") != "MIT"
            or not gl4es_entry.get("buildFromSource")
            or not gl4es_entry.get("artifactChecksum", "").startswith("sha256-generated-by-android-ci")):
        fail("GL4ES v1.1.6 source-build and license inventory is incomplete")
    for marker in gl4es_markers:
        if marker not in cmake_native:
            fail("GL4ES Android source build/output provenance marker is missing: " + marker)
    if "lib/arm64-v8a/libng_gl4es.so" not in workflow or "axis-gl4es-source-revision.txt" not in workflow:
        fail("GitHub Actions does not verify GL4ES library packaging and source revision")
    mobileglues_entry = next((item for item in components if item.get("id") == "mobileglues"), None)
    mobileglues_commit = "18b34b07966bf25d62135549f5fd272ad21b8680"
    mobileglues_markers = (
        "FetchContent_Declare(mobileglues_source", "AXIS_MOBILEGLUES_COMMIT",
        mobileglues_commit, "GIT_SUBMODULES", "MobileGlues-cpp/3rdparty/glslang",
        "MobileGlues-cpp/3rdparty/SPIRV-Cross", "MobileGlues-cpp/3rdparty/xxhash",
        "MobileGlues-cpp/include/ska", "axis-mobileglues-source-revision.txt",
        "add_subdirectory(\"${AXIS_MOBILEGLUES_SOURCE_DIR}\"",
        "OUTPUT_NAME mobileglues", "LIBRARY_OUTPUT_DIRECTORY \"${AXIS_ANDROID_LIBRARY_OUTPUT_DIRECTORY}\"",
    )
    if (not mobileglues_entry or mobileglues_entry.get("pinType") != "git-commit"
            or mobileglues_entry.get("pin") != mobileglues_commit
            or mobileglues_entry.get("license") != "LGPL-2.1"
            or not mobileglues_entry.get("buildFromSource")
            or not mobileglues_entry.get("artifactChecksum", "").startswith("sha256-generated-by-android-ci")):
        fail("MobileGlues pinned Android source-build/license inventory is incomplete")
    for marker in mobileglues_markers:
        if marker not in cmake_native:
            fail("MobileGlues Android source-build marker is missing: " + marker)
    for marker in (
        'target_link_options(mobileglues',
        'AND NOT CMAKE_CXX_COMPILER_ID MATCHES',
        'MobileGlues link-options target changed',
        'MobileGlues compiler guard changed',
        'add_dependencies(axisengine mobileglues GL mojoexec glfw linkerhook fopenhook)',
        'only the selected renderer',
    ):
        if marker not in cmake_native:
            fail("MobileGlues isolated CMake patch is missing: " + marker)
    if "lib/arm64-v8a/libmobileglues.so" not in workflow or "axis-mobileglues-source-revision.txt" not in workflow:
        fail("GitHub Actions does not verify MobileGlues library packaging and pinned source revision")
    if 'cat "$MOBILEGLUES_REVISION" >> "$EVIDENCE/provenance.txt"' not in workflow:
        fail("GitHub Actions does not publish MobileGlues source revision provenance")
    for marker in ("llvm-readelf\" -d /tmp/libaxisengine.so | grep -F 'libopenal.so'", "Java_com_imzyyaxis_runtime_AxisRuntimeBridge_nativeOpenAudio", "Java_com_imzyyaxis_runtime_AxisRuntimeBridge_nativeAudioStatus"):
        if marker not in workflow:
            fail("GitHub Actions is missing the OpenAL JNI/linkage audit: " + marker)
    if "(versionCode 52)" not in workflow:
        fail("GitHub Actions provenance must report versionCode 52")
    if 'GIT_LFS_SKIP_SMUDGE: "1"' not in workflow:
        fail("GitHub Actions must skip unrelated LFS assets while fetching source dependencies")
    if 'cat "$MOBILEGLUES_REVISION" >> "$EVIDENCE/provenance.txt"' not in workflow:
        fail("GitHub Actions does not publish MobileGlues source revision provenance")
    renderer_host = (ROOT / "app/src/main/cpp/axis_process_host.cpp").read_text(encoding="utf-8")
    for marker in ("AXIS_RENDERER_BACKEND", "AXIS_RENDERER_LIBRARY", "MG_DIR_PATH", "MG_COUNT_LAUNCH", "POJAVEXEC_EGL", "POJAV_RENDERER", "LIBGL_EGL", "LIBGL_ES", "LIBGL_GLES"):
        if marker not in renderer_host:
            fail("Child JVM renderer environment bridge is missing: " + marker)
    if "Generate APK and native SHA-256 provenance" not in workflow or "Upload debug APK and provenance artifact" not in workflow:
        fail("GitHub Actions must generate and upload APK/native SHA-256 provenance")
    amethyst_packager = (ROOT / "scripts/package_amethyst_android_backend.py").read_text(encoding="utf-8")
    amethyst_installer = (ROOT / "app/src/main/java/com/imzyyaxis/launcher/AxisAmethystBackendInstaller.java").read_text(encoding="utf-8")
    if "AngelAuraMC/Amethyst-Android" not in amethyst_packager or "7eea3d49dd1e1e0ac577e5606ab5d95f2e3f42fc" not in amethyst_packager:
        fail("Pinned Amethyst Android GLFW/JNI backend source is not recorded")
    for marker in ("installGlfwStub", "verifyNativeLibraries", "backend-manifest.json", "CallbackBridge.ensureLoaded()"):
        if marker not in amethyst_installer + (ROOT / "app/src/main/java/com/imzyyaxis/launcher/AxisGameSurfaceActivity.java").read_text(encoding="utf-8"):
            fail("Amethyst GLFW/JNI bridge installer/lifecycle integration is missing: " + marker)
    if "scripts/package_amethyst_android_backend.py" not in workflow or "scripts/verify_amethyst_backend.py" not in workflow:
        fail("GitHub Actions is missing Amethyst backend build/package verification")
    if "ref: 7eea3d49dd1e1e0ac577e5606ab5d95f2e3f42fc" not in workflow or "submodules: false" not in workflow or "git submodule update --init --recursive --jobs 4" not in workflow:
        fail("GitHub Actions must pin the full Amethyst commit and fetch submodules in the retryable diagnostic step")
    if "ref: 9423d60" in workflow or "--short=7 HEAD" in workflow:
        fail("GitHub Actions must not checkout Amethyst using an abbreviated commit id")
    if "tests/test_amethyst_backend_packager.py" not in workflow:
        fail("GitHub Actions is missing Amethyst backend packager regression tests")

    if any(item.get("buildFromSource") and (not item.get("pin") or item.get("pinType") not in ("git-tag", "git-commit", "git-commit-prefix")) for item in components):
        fail("A CI-enabled native dependency lacks an immutable source pin")
    for item in components:
        if item.get("pinType") == "git-commit-prefix" and not re.fullmatch(r"[0-9a-f]{7,40}", str(item.get("pin", ""))):
            fail("A short git commit pin must be an unambiguous hexadecimal prefix of at least seven characters")
    third_party_doc = (ROOT / "docs/THIRD_PARTY.md").read_text(encoding="utf-8")
    for marker in ("OpenAL Soft", "GL4ES", "MobileGlues", "GLFW Android", "LWJGL", "Mesa Zink", "VirGL", "Binary and provenance policy"):
        if marker not in third_party_doc:
            fail("Third-party attribution document is incomplete: " + marker)
    if "DANDROID_STL=c++_shared" not in gradle or "28.2.13676358" not in stack.get("toolchain", {}).get("ndk", ""):
        fail("Native build settings do not match the fixed NDK/STL policy")
    native_stack_dir = ROOT / "native-stack"
    unexpected_binaries = [item.relative_to(ROOT).as_posix() for item in native_stack_dir.rglob("*") if item.is_file() and item.suffix.lower() in (".so", ".jar")]
    if unexpected_binaries:
        fail("Prebuilt native binaries are forbidden in native-stack inventory: " + ", ".join(unexpected_binaries))

    subprocess.run([sys.executable, str(ROOT / "scripts/verify_engine_components.py")], check=True)

    launch_builder = (ROOT / "app/src/main/java/com/imzyyaxis/launcher/MinecraftLaunchSpecBuilder.java").read_text(encoding="utf-8")
    for marker in ("isDescendant", "asset index ID contains an unsafe path component", "isManagedJvmOption", "ignoredNatives", "requiredJavaMajor", "requiredLwjglVersion", "requiredLwjglModules", "axis.launch.lwjglVersion"):
        if marker not in launch_builder:
            fail(f"Minecraft launch-spec builder validation is missing: {marker}")
    backend = (ROOT / "app/src/main/java/com/imzyyaxis/launcher/AxisBackend.java").read_text(encoding="utf-8")
    for marker in ("hasNativeLibrary(\"libmobileglues.so\")", "supportsGles(3)", "libgallium_dri.so", "libvirglrenderer.so", "minecraftGlfwWindowTouchIntegrated", "openAlLwjglBindingDependenciesAvailable", "Zink belum dapat dipilih", "VirGL belum dapat dipilih"):
        if marker not in backend:
            fail("Renderer/audio/window capability gate is missing: " + marker)
    for marker in ("buildMinecraftLaunchPreflight", "scheduleMinecraftLaunch", "launchMinecraftToServer", "stopMinecraft", "gameLaunch", "androidNativeDependencyExtraction", "multiplayerJoinHandoff", "AxisEmbeddedGameHost.start(context, gameSession)"):
        if marker not in backend:
            fail(f"Minecraft child-process launch integration is missing: {marker}")
    if "return error(\"Minecraft launch is disabled" in backend or "Minecraft metadata preflight passed" in backend:
        fail("The former hard-coded Minecraft launch lock must not return")
    for marker in ('c.put("lwjglGlfwAndroidBackend", false)', 'c.put("upstreamLwjglGlfwAndroidNativeAbi", false)', 'c.put("minecraftRendererGameBridgeReady", false)', 'status.put("minecraftGlfwWindowTouchIntegrated", false)', 'AxisEmbeddedGameHost.createSession(context)', 'AxisJvmHost.buildEmbeddedGameArguments'):
        if marker not in backend:
            fail("Minecraft GLFW/renderer path is not connected through the launch preflight: " + marker)
    game_install_backend = backend.split("void estimateMinecraftInstall(", 1)[1].split("void installMinecraftVersion(", 1)[0]
    if not (game_install_backend.index("fetchVersionMetadata") < game_install_backend.index("validateGameInstallPreflight") < game_install_backend.index("buildPlan(metadataPlan)")):
        fail("Minecraft install must pass engine preflight before downloading the asset index")
    if "pendingGameInstalls.remove(key)" not in backend or "Estimasi/preflight belum ada" not in backend:
        fail("Game file download must require a fresh, user-approved preflight estimate")
    if '"libglfw.so"' not in (ROOT / "app/src/main/java/com/imzyyaxis/launcher/AxisAmethystBackendInstaller.java").read_text(encoding="utf-8"):
        fail("Android GLFW native binary is missing from required game stack verification")
    game_bootstrap = (ROOT / "axis-runtime-bridge/src/main/java/com/imzyyaxis/runtime/AxisGameBootstrap.java").read_text(encoding="utf-8")
    game_surface = (ROOT / "app/src/main/java/com/imzyyaxis/launcher/AxisGameSurfaceActivity.java").read_text(encoding="utf-8")
    if 'Class.forName("org.lwjgl.glfw.CallbackBridge", true, loader)' not in game_bootstrap:
        fail("JLI child JVM does not initialize the pinned Amethyst GLFW callback bridge")
    if 'AxisAmethystBackendInstaller.verifyGameRuntimeLibraries(nativeDir, renderer)' not in game_surface:
        fail("Game Surface Activity does not verify the complete merged ARM64 game runtime")
    if '.put("stage", "jvm-starting")' not in game_surface:
        fail("Game host still reports running before the JLI bootstrap has passed")
    launch_ui = (ROOT / "app/src/main/assets/index.html").read_text(encoding="utf-8")
    launch_js = (ROOT / "app/src/main/assets/axis.js").read_text(encoding="utf-8")
    for marker in ('data-action="launch"', 'data-action="stop-game"', 'PROCESS LAUNCH OPEN'):
        if marker not in launch_ui:
            fail(f"Unlocked Play UI is missing: {marker}")
    if 'data-action="launch-join-game"' not in launch_js:
        fail("Invite result does not expose the Minecraft Launch & Join action")
    launch_builder_test = (ROOT / "app/src/test/java/com/imzyyaxis/launcher/MinecraftLaunchSpecBuilderTest.java").read_text(encoding="utf-8")
    for marker in ("buildsLegacyAndModernMetadataArgumentsFromSafeDirectories", "injectsServerAddressIntoLegacyMinecraftArguments", "modernQuickPlayReceivesTheInviteAddress", "rejectsMalformedInviteAddress", "rejectsVersionDirectoryTraversal", "rejectsAssetIndexTraversal", "rejectsCallerOverrideOfLwjglExtractionPath", "resolvesExactLwjglVersionFromMojangLibraryCoordinates", "rejectsConflictingLwjglVersionsInMojangMetadata", "resolvesNativeModulesFromMojangLibraryCoordinates"):
        if marker not in launch_builder_test:
            fail(f"Minecraft launch-spec unit test is missing: {marker}")
    runtime_profile = (ROOT / "app/src/main/java/com/imzyyaxis/launcher/MinecraftRuntimeProfile.java").read_text(encoding="utf-8")
    runtime_tests = (ROOT / "app/src/test/java/com/imzyyaxis/launcher/MinecraftRuntimeProfileTest.java").read_text(encoding="utf-8")
    for marker in ("javaVersion", "majorVersion", "SNAPSHOT_VERSION", "findExactRuntime"):
        if marker not in runtime_profile:
            fail(f"Java runtime resolver is missing required marker: {marker}")
    for marker in ("prefersMojangDeclaredJavaMajor", "resolvesLegacyAndModernFallbackVersions", "parsesLegacyAndModernRuntimeVersionStrings", "selectsExactMatchingRuntime"):
        if marker not in runtime_tests:
            fail(f"Java runtime resolver unit test is missing: {marker}")

    invite_service = (ROOT / "app/src/main/java/com/imzyyaxis/launcher/AxisInviteService.java").read_text(encoding="utf-8")
    for marker in ("AxisLanInvite.startHost", "AxisLanInvite.resolve", "AxisTcpTunnel.startHost", "AxisTcpTunnel.startGuest", "verifyLocalGamePort"):
        if marker not in invite_service:
            fail(f"AXIS invite service integration is missing: {marker}")
    online_api = (ROOT / "app/src/main/java/com/imzyyaxis/launcher/AxisOnlineInvite.java").read_text(encoding="utf-8")
    for marker in ("/v1/rooms", "/join", "wss://", "hostToken", "guestToken"):
        if marker not in online_api:
            fail(f"AXIS online invite API is missing: {marker}")
    lan_api = (ROOT / "app/src/main/java/com/imzyyaxis/launcher/AxisLanInvite.java").read_text(encoding="utf-8")
    for marker in ("DatagramSocket", "DISCOVERY_PORT", "AXIS_DISCOVER", "AXIS_FOUND", "getBroadcastAddresses"):
        if marker not in lan_api:
            fail(f"AXIS LAN invite discovery is missing: {marker}")
    tunnel = (ROOT / "app/src/main/java/com/imzyyaxis/launcher/AxisTcpTunnel.java").read_text(encoding="utf-8")
    for marker in ("WebSocketListener", "ServerSocket", "OPEN_OK", 'InetAddress.getByName(\"127.0.0.1\")', "pingInterval"):
        if marker not in tunnel:
            fail(f"AXIS TCP tunnel implementation is missing: {marker}")
    if "com.squareup.okhttp3:okhttp:4.12.1" not in gradle:
        fail("OkHttp WebSocket runtime dependency is missing")
    relay_package = (ROOT / "services/axis-invite-relay/package.json").read_text(encoding="utf-8")
    if '"ws": "8.23.1"' not in relay_package:
        fail("Online invite relay WebSocket dependency is not pinned to the reviewed version")
    relay = (ROOT / "services/axis-invite-relay/server.js").read_text(encoding="utf-8")
    for marker in ("/v1/rooms", "/v1/relay", "guestTokens", "hostTokenHash", "MAX_GUESTS", "MAX_FRAME_BYTES", "HEARTBEAT_GRACE_MS"):
        if marker not in relay:
            fail(f"Online invite relay is missing: {marker}")
    relay_workflow = workflow
    for marker in ("services/axis-invite-relay", "npm install", "npm test", "node --check"):
        if marker not in relay_workflow:
            fail(f"GitHub Actions relay checks are missing: {marker}")

    wrapper = (ROOT / "gradle/wrapper/gradle-wrapper.properties").read_text(encoding="utf-8")
    if "gradle-9.9.3-bin.zip" not in wrapper or "distributionSha256Sum=4f2135b741f272acc88c168a52202a0a63fceee0cd61ee753da79694cd2b1e4b" not in wrapper:
        fail("Gradle wrapper version or official checksum is not pinned")
    bootstrap = (ROOT / "gradlew").read_text(encoding="utf-8")
    if "GRADLE_VERSION=\"9.9.3\"" not in bootstrap or "GRADLE_SHA256=\"4f2135b741f272acc88c168a52202a0a63fceee0cd61ee753da79694cd2b1e4b\"" not in bootstrap:
        fail("Unix Gradle bootstrap is not pinned to the expected Gradle distribution")
    windows_bootstrap = (ROOT / "gradlew.bat").read_text(encoding="utf-8")
    if "GRADLE_VERSION=9.9.3" not in windows_bootstrap or "GRADLE_SHA256=4f2135b741f272acc88c168a52202a0a63fceee0cd61ee753da79694cd2b1e4b" not in windows_bootstrap:
        fail("Windows Gradle bootstrap is not pinned to the expected Gradle distribution")
    if "scripts/verify_gradle_bootstrap.py" not in workflow or "tests/test_gradle_bootstrap.py" not in workflow:
        fail("GitHub Actions does not verify Gradle bootstrap consistency")

    world_explorer = (ROOT / "app/src/main/java/com/imzyyaxis/launcher/WorldExplorer.java").read_text(encoding="utf-8")
    for marker in ("MAX_SCANNED_CHUNKS", "MAX_NBT_BYTES", "readRootNbt", "structures", "hostileMobs", "axis-waypoints.json", "GZIPInputStream", "InflaterInputStream"):
        if marker not in world_explorer:
            fail(f"World Atlas parser marker is missing: {marker}")
    native_api = (ROOT / "app/src/main/cpp/axisengine_api.h").read_text(encoding="utf-8")
    native_cpp = (ROOT / "app/src/main/cpp/axisengine.cpp").read_text(encoding="utf-8")
    for marker in ("AxisInputEvent", "axisengine_set_game_host_attached", "axisengine_poll_game_input", "axisengine_release_all_game_input"):
        if marker not in native_api + native_cpp:
            fail(f"Native input queue API marker is missing: {marker}")
    input_router = (ROOT / "app/src/main/cpp/axis_input_router.hpp").read_text(encoding="utf-8")
    for marker in ("kCapacity = 512", "pressedKeys_", "pressedMouseButtons_", "releaseAll", "std::mutex", "timestampNs"):
        if marker not in input_router:
            fail(f"Native input router implementation marker is missing: {marker}")
    host_port = (ROOT / "app/src/main/java/com/imzyyaxis/launcher/AxisGameInputHostPort.java").read_text(encoding="utf-8")
    for marker in ("attachAfterWindowReady", "pollOnGameThread", "releasePressedInputs", "detachOnGameExit"):
        if marker not in host_port:
            fail(f"Game host input port method is missing: {marker}")
    native_engine_java = (ROOT / "app/src/main/java/com/imzyyaxis/launcher/AxisNativeEngine.java").read_text(encoding="utf-8")
    native_jni_methods = (
        "nativeBridgeInfo", "nativeInspectElf", "nativeGetGameInputStatus", "nativeAttachGameHost",
        "nativeDetachGameHost", "nativeReleaseAllGameInput", "nativePollGameInput",
        "nativeIsGameInputConnected", "nativeDispatchGameInput",
    )
    for method in native_jni_methods:
        if not re.search(r"native\s+\w+\s+" + re.escape(method) + r"\s*\(", native_engine_java):
            fail(f"Java native declaration is missing: {method}")
        symbol = "Java_com_imzyyaxis_launcher_AxisNativeEngine_" + method
        if native_cpp.count(symbol) != 1:
            fail(f"JNI implementation must exist exactly once for {method}")
    process_cpp = (ROOT / "app/src/main/cpp/axis_process_host.cpp").read_text(encoding="utf-8")
    process_jni_methods = ("nativeSpawnJvmProcess", "nativeWaitJvmProcess", "nativeSignalJvmProcess")
    for method in process_jni_methods:
        if not re.search(r"native\s+\w+\s+" + re.escape(method) + r"\s*\(", native_engine_java):
            fail(f"Java child-process native declaration is missing: {method}")
        symbol = "Java_com_imzyyaxis_launcher_AxisNativeEngine_" + method
        if process_cpp.count(symbol) != 1:
            fail(f"JNI child-process implementation must exist exactly once for {method}")
    ipc_cpp = (ROOT / "app/src/main/cpp/axis_input_ipc.cpp").read_text(encoding="utf-8")
    for symbol in (
        "Java_com_imzyyaxis_launcher_AxisNativeEngine_nativeStartGameInputIpc",
        "Java_com_imzyyaxis_launcher_AxisNativeEngine_nativeStopGameInputIpc",
        "Java_com_imzyyaxis_launcher_AxisNativeEngine_nativeIsGameInputIpcConnected",
        "Java_com_imzyyaxis_runtime_AxisRuntimeBridge_nativeConnectInput",
        "Java_com_imzyyaxis_runtime_AxisRuntimeBridge_nativePollInput",
        "Java_com_imzyyaxis_runtime_AxisRuntimeBridge_nativeDisconnectInput",
        "Java_com_imzyyaxis_runtime_AxisRuntimeBridge_nativeInputConnected",
    ):
        if ipc_cpp.count(symbol) != 1:
            fail("Missing or duplicated cross-process JNI implementation: " + symbol)
    process_markers = ("fork()", "execve(", "PR_SET_PDEATHSIG", "waitpid(", "kill(-pid", "AXIS_NATIVE_LIBRARY")
    for marker in process_markers:
        if marker not in process_cpp:
            fail("Child JVM process host marker is missing: " + marker)
    bridge = (ROOT / "axis-runtime-bridge/src/main/java/com/imzyyaxis/runtime/AxisRuntimeBridge.java").read_text(encoding="utf-8")
    consumer = (ROOT / "axis-runtime-bridge/src/main/java/com/imzyyaxis/runtime/AxisLwjglEventConsumer.java").read_text(encoding="utf-8")
    for marker in ("AXIS_INPUT_SOCKET", "AXIS_NATIVE_LIBRARY", "System.load(", "createLwjglConsumer", "openAudio", "nativeOpenAudio"):
        if marker not in bridge:
            fail("Child runtime bridge is missing: " + marker)
    for marker in ("drainOnWindowThread", "glfwKey", "glfwMouseButton", "onCursorPosition", "onScroll", "GLFW_PRESS", "GLFW_RELEASE"):
        if marker not in consumer:
            fail("LWJGL-style event consumer is missing: " + marker)
    touch_test = (ROOT / "axis-runtime-bridge/src/test/java/com/imzyyaxis/runtime/AxisTouchControllerTest.java").read_text(encoding="utf-8")
    touch_docs = (ROOT / "docs/TOUCH_INPUT_IMPLEMENTATION.md").read_text(encoding="utf-8")
    for marker in ("diagnostic host", "same thread that owns/polls", "Pointer cancel"):
        if marker not in touch_docs:
            fail("Touch integration boundary documentation is missing: " + marker)
    for marker in ("second touch", "Surface resize", "GLFW mapping"):
        if marker not in touch_test:
            fail("Multi-touch regression test is missing: " + marker)
    input_router = (ROOT / "app/src/main/cpp/axis_input_router.hpp").read_text(encoding="utf-8")
    surface_activity = (ROOT / "app/src/main/java/com/imzyyaxis/launcher/AxisGameSurfaceActivity.java").read_text(encoding="utf-8")
    for marker in ("charInput", "cursorEnter", "windowFocus", "windowSize", "touchDown", "touchMove", "touchUp"):
        if marker not in input_router or marker not in consumer:
            fail("AXIS touch/window/text input event contract is incomplete: " + marker)
    touch_view = (ROOT / "app/src/main/java/com/imzyyaxis/launcher/AxisTouchControlsView.java").read_text(encoding="utf-8")
    touch_controller = (ROOT / "axis-runtime-bridge/src/main/java/com/imzyyaxis/runtime/AxisTouchController.java").read_text(encoding="utf-8")
    for marker in ("AxisTouchControlsView", "InputMethodManager", 'dispatchInput("windowSize"', "releaseAllGameInput"):
        if marker not in surface_activity:
            fail("Android diagnostic input capture marker is missing: " + marker)
    for marker in ("ACTION_POINTER_DOWN", "ACTION_POINTER_UP", "ACTION_CANCEL", "releaseAllInputs"):
        if marker not in touch_view:
            fail("Android multi-touch overlay marker is missing: " + marker)
    for marker in ("ACTION_POINTER_DOWN", "ACTION_POINTER_UP", "releaseAll", "mouseMove", "joystickKeys"):
        if marker not in touch_controller:
            fail("AXIS multi-touch controller marker is missing: " + marker)
    if "axisengine_register_input_sink" in native_api + native_cpp:
        fail("Obsolete native callback-sink contract must not remain")

    launch_builder = (ROOT / "app/src/main/java/com/imzyyaxis/launcher/MinecraftLaunchSpecBuilder.java").read_text(encoding="utf-8")
    for marker in ("axis.launch.rendererPreference", "axis.launch.fpsLimit", "axis.launch.renderScale", "axis.launch.vsync"):
        if marker not in launch_builder:
            fail("Child JVM graphics profile handoff is missing: " + marker)
    backend_java = (ROOT / "app/src/main/java/com/imzyyaxis/launcher/AxisBackend.java").read_text(encoding="utf-8")
    for marker in ("axisMultiTouchControllerPresent", "axisTouchOverlayDiagnosticOnly", "minecraftGlfwWindowTouchIntegrated"):
        if marker not in backend_java:
            fail("Touch controller capability status is missing: " + marker)
    for marker in ("saveInstanceGraphicsOptions", "fpsLimit", "renderScale", "vsync"):
        if marker not in backend_java:
            fail("Per-instance graphics preference persistence is missing: " + marker)
    game_loop = (ROOT / "axis-runtime-bridge/src/main/java/com/imzyyaxis/runtime/AxisAndroidGameLoop.java").read_text(encoding="utf-8")
    for marker in ("frameIntervalNanos", "fpsLimit", "1_000_000_000L / fpsLimit"):
        if marker not in game_loop:
            fail("Configurable AXIS game-loop pacing is missing: " + marker)

    # Assert every v1.16.0 HTML ID/action remains present in the updated interface.
    ui_baseline = json.loads((ROOT / "tests/ui_contract_v1_16.json").read_text(encoding="utf-8"))
    baseline_ids = set(ui_baseline.get("htmlIds", []))
    baseline_actions = set(ui_baseline.get("dataActions", []))
    current_actions = set(re.findall(r"data-action=[\"']([^\"']+)[\"']", html))
    js_actions = set(re.findall(r"data-action=['\"]([a-z0-9-]+)['\"]", js))
    missing_baseline_ids = sorted(baseline_ids - collector.ids)
    missing_baseline_actions = sorted(baseline_actions - (current_actions | js_actions))
    if missing_baseline_ids:
        fail("Existing v1.16 UI element IDs were removed or renamed: " + ", ".join(missing_baseline_ids))
    if missing_baseline_actions:
        fail("Existing v1.16 data-action names were removed or renamed: " + ", ".join(missing_baseline_actions))

    egl_host = (ROOT / "app/src/main/java/com/imzyyaxis/launcher/AxisEglContextHost.java").read_text(encoding="utf-8")
    renderer_native = (ROOT / "app/src/main/cpp/axis_renderer_plugin.cpp").read_text(encoding="utf-8")
    openal_native = (ROOT / "app/src/main/cpp/axis_openal_host.cpp").read_text(encoding="utf-8")
    surface_activity = (ROOT / "app/src/main/java/com/imzyyaxis/launcher/AxisGameSurfaceActivity.java").read_text(encoding="utf-8")
    for marker in ("EGL14.eglCreateContext", "EGL14.eglCreateWindowSurface", "eglSwapBuffers", "eglSwapInterval", "displayHandle", "contextHandle"):
        if marker not in egl_host:
            fail(f"Android EGL host implementation marker is missing: {marker}")
    for marker in ("axis_renderer_get_api_v1", "eglGetCurrentContext", "initialize", "render_frame"):
        if marker not in renderer_native:
            fail(f"AXIS renderer plugin loader marker is missing: {marker}")
    for marker in ("alcOpenDevice", "alcCreateContext", "alcMakeContextCurrent", "alcCloseDevice"):
        if marker not in openal_native:
            fail(f"OpenAL Android host marker is missing: {marker}")
    for marker in ("AxisRuntimeBridge.openAudio", "AxisRuntimeBridge.closeAudio", "AxisEglContextHost", "onResume"):
        if marker not in surface_activity:
            fail(f"EGL/OpenAL diagnostic surface marker is missing: {marker}")

    backup_manager = (ROOT / "app/src/main/java/com/imzyyaxis/launcher/InstanceBackupManager.java").read_text(encoding="utf-8")
    for marker in ("imzyy-axis-instance-backup", "MAX_ARCHIVE_BYTES", "MAX_EXPANDED_BYTES", "safePath", "ensureContained"):
        if marker not in backup_manager:
            fail(f"Instance backup safety marker is missing: {marker}")

    node = shutil.which("node")
    if node:
        result = subprocess.run(
            [node, "--check", str(ROOT / "app/src/main/assets/axis.js")],
            capture_output=True,
            text=True,
            check=False,
        )
        if result.returncode != 0:
            fail("JavaScript syntax check failed: " + (result.stderr.strip() or result.stdout.strip()))
    else:
        print("WARN: Node.js unavailable; JavaScript syntax check skipped.")

    for marker in ("actions/checkout@v7", "actions/setup-java@v6", "android-actions/setup-android@v4", "testDebugUnitTest", "lintDebug", "assembleDebug", "zipalign", "apksigner", "actions/upload-artifact@v7", "workflow_dispatch:"):
        if marker not in workflow:
            fail(f"GitHub Actions workflow is missing required step: {marker}")

    asset_manager = (ROOT / "app/src/main/java/com/imzyyaxis/launcher/InstanceAssetManager.java").read_text(encoding="utf-8")
    for marker in ("modrinth.index.json", "SHA-512", "MAX_EXTRACTED_BYTES", "shaderpacks", "controls/imported", "options.txt", "rollbackMergedFiles", "packPaths"):
        if marker not in asset_manager:
            fail(f"Instance asset manager is missing expected safety/feature marker: {marker}")

    runtime_service = (ROOT / "app/src/main/java/com/imzyyaxis/launcher/AxisGameRuntimeService.java").read_text(encoding="utf-8")
    manifest = (ROOT / "app/src/main/AndroidManifest.xml").read_text(encoding="utf-8")
    for marker in ("LAUNCHER BY IMZYY", "NotificationChannel", "FOREGROUND_SERVICE_TYPE_SPECIAL_USE", "ACTION_PROCESS_STARTED", "ACTION_STOP", "ACTION_FINISH", "signalStop", "signalGameSurfaceProcess(this, processId)"):
        if marker not in runtime_service:
            fail("AXIS foreground game runtime notification/service is missing: " + marker)
    for marker in ("FOREGROUND_SERVICE_SPECIAL_USE", "POST_NOTIFICATIONS", "AxisGameRuntimeService", "PROPERTY_SPECIAL_USE_FGS_SUBTYPE", "foregroundServiceType=\"specialUse\""):
        if marker not in manifest:
            fail("Android foreground game service manifest declaration is missing: " + marker)
    for marker in ("AxisGameRuntimeService.start(context)", "AxisGameRuntimeService.processStarted(context", "AxisGameRuntimeService.requestStop(context)", "AxisGameRuntimeService.finish(context", "completeDeferredShutdown"):
        if marker not in backend_java:
            fail("AXIS backend child-process/service lifecycle handoff is missing: " + marker)
    for marker in ("pipe(execPipe)", "FD_CLOEXEC", "childReportExecFailure", "read(execPipe[0]", "execve("):
        if marker not in process_cpp:
            fail("Native child process exec handshake is missing: " + marker)
    if "verifyFailedExecReported" not in (ROOT / "tests/AxisNativeEngineJniSmokeTest.java").read_text(encoding="utf-8"):
        fail("Native child process exec-failure regression smoke test is missing")
    if "test_child_process_lifecycle.py" not in workflow:
        fail("GitHub Actions must run child-process and foreground-notification lifecycle contract tests")

    print(
        "Project verification OK: source files, XML, unique HTML IDs, JS bridge, runtime resolver, "
        "Embedded JLI game process, Android Surface/ANativeWindow, pinned GLFW/MojoExec, ARM64 LWJGL bundle build, EGL/OpenAL/input integration, asset/backup/world-scan safety, "
        "pinned Gradle toolchain, native dependency inventory and CI workflow."
    )
    print(f"Detected app version: {version_name.group(1)} (versionCode {version_code.group(1)}).")
    print("Note: structural checks do not replace a real-device Bionic JVM probe, upstream Android GLFW/LWJGL test, Minecraft gameplay-input/audio test or green hosted APK build.")
    return 0

if __name__ == "__main__":
    raise SystemExit(main())
