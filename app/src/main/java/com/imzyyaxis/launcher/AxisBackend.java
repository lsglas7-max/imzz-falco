package com.imzyyaxis.launcher;

import android.app.ActivityManager;
import android.content.Context;
import android.content.pm.ConfigurationInfo;
import android.content.pm.PackageManager;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.net.Uri;
import android.os.Build;
import android.os.PowerManager;
import android.util.Base64;
import android.view.Display;
import android.view.WindowManager;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Locale;
import java.util.UUID;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.CancellationException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;

/** Launcher data, networking, metadata bootstrap and AXIS embedded JLI game-process lifecycle. */
final class AxisBackend {
    interface Callback {
        void onResult(String event, JSONObject payload);
    }

    private static final String PREFS = "axis_launcher";
    private static final String KEY_INSTANCES = "instances";
    private static final String KEY_ACTIVE = "active_instance";
    private static final String KEY_PROFILE = "profile_name";
    private static final String KEY_PRESET = "performance_preset";
    private static final String KEY_SERVERS = "multiplayer_servers";
    private static final String VERSION_MANIFEST = "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json";
    private static final long MAX_MOD_BYTES = 250L * 1024L * 1024L;

    private final Context context;
    private final SharedPreferences prefs;
    private final ExecutorService io = Executors.newFixedThreadPool(3);
    private final File rootDir;
    private final File instancesDir;
    private final File skinsDir;
    private final File cacheDir;
    private final File runtimesDir;
    private final RuntimeArchiveManager runtimeManager;
    private final AndroidLwjglNativeBundleManager lwjglNativeBundles;
    private final AxisJvmHost jvmHost = new AxisJvmHost();
    private final InstanceAssetManager instanceAssets;
    private final InstanceBackupManager instanceBackups;
    private final GuestProfileStore guestProfiles;
    private final AxisMicrosoftAuthManager microsoftAuth;
    private final AxisInviteService inviteService;
    private final Callback callback;
    private volatile boolean microsoftLoginActive;
    private volatile Future<?> microsoftLoginFuture;
    private volatile boolean shuttingDown;
    private volatile boolean gameLaunchActive;
    private volatile boolean runtimeProbeActive;
    private volatile boolean shutdownRequested;
    private volatile boolean resourcesClosed;

    AxisBackend(Context context, Callback callback) {
        this.context = context.getApplicationContext();
        this.callback = callback;
        this.prefs = this.context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        this.rootDir = new File(this.context.getFilesDir(), "axis");
        this.instancesDir = new File(rootDir, "instances");
        this.skinsDir = new File(rootDir, "skins");
        this.cacheDir = new File(this.context.getCacheDir(), "axis");
        this.runtimesDir = new File(rootDir, "runtimes");
        this.runtimeManager = new RuntimeArchiveManager(this.context, runtimesDir);
        this.lwjglNativeBundles = new AndroidLwjglNativeBundleManager(this.context, rootDir, cacheDir);
        this.instanceAssets = new InstanceAssetManager(this.context);
        this.instanceBackups = new InstanceBackupManager(this.context);
        this.guestProfiles = new GuestProfileStore(prefs);
        this.microsoftAuth = new AxisMicrosoftAuthManager(this.context);
        this.inviteService = new AxisInviteService(prefs);
        rootDir.mkdirs();
        instancesDir.mkdirs();
        skinsDir.mkdirs();
        cacheDir.mkdirs();
        runtimesDir.mkdirs();
        // Provision both APK-native libraries and the CI-built LWJGL bundle before refreshing
        // the Java & Files page. This keeps the first screen from falsely reporting an empty
        // Android LWJGL bundle merely because import had been deferred until Launch.
        io.execute(() -> {
            AxisNativeLibraries.directory(this.context);
            try {
                boolean bundled = lwjglNativeBundles.ensureBundledLwjgl333();
                log(bundled
                        ? "Built-in Android/Bionic LWJGL 3.3.3 bundle is installed and verified"
                        : "APK is missing the mandatory embedded LWJGL 3.3.3 bundle asset; CI must rebuild and verify the APK");
            } catch (Exception error) {
                log("Built-in Android LWJGL bundle validation failed: " + safeMessage(error));
            }
            if (!shuttingDown && !resourcesClosed) dispatchState();
        });
        log("Launcher data initialized");
    }

    JSONObject getWorlds(String instanceId) {
        File instanceDir = resolveInstanceDir(instanceId);
        if (instanceDir == null) return worldError("Instance tidak ditemukan.");
        return WorldExplorer.listWorlds(instanceDir);
    }

    JSONObject inspectWorld(String instanceId, String worldFolder) {
        File worldDir = resolveWorldDir(instanceId, worldFolder);
        if (worldDir == null) return worldError("World tidak ditemukan atau folder tidak valid.");
        return WorldExplorer.inspectWorld(worldDir);
    }

    JSONObject saveWorldBase(String instanceId, String worldFolder, String name,
            String xText, String yText, String zText, String dimension) {
        File worldDir = resolveWorldDir(instanceId, worldFolder);
        if (worldDir == null) return worldError("World tidak ditemukan.");
        try {
            double x = Double.parseDouble(xText);
            double y = Double.parseDouble(yText);
            double z = Double.parseDouble(zText);
            return WorldExplorer.saveBase(worldDir, name, x, y, z, dimension);
        } catch (NumberFormatException exception) {
            return worldError("Koordinat harus berupa angka yang valid.");
        }
    }

    JSONObject deleteWorldBase(String instanceId, String worldFolder, String baseId) {
        File worldDir = resolveWorldDir(instanceId, worldFolder);
        if (worldDir == null) return worldError("World tidak ditemukan.");
        return WorldExplorer.deleteBase(worldDir, baseId);
    }

    private JSONObject worldError(String message) {
        JSONObject result = new JSONObject();
        try {
            result.put("ok", false);
            result.put("message", message);
        } catch (JSONException ignored) {
        }
        return result;
    }

    private File resolveInstanceDir(String instanceId) {
        if (!isSafeId(instanceId)) return null;
        try {
            File instance = new File(instancesDir, instanceId).getCanonicalFile();
            File parent = instancesDir.getCanonicalFile();
            if (!instance.isDirectory() || !instance.getParentFile().equals(parent)) return null;
            return instance;
        } catch (IOException exception) {
            return null;
        }
    }

    private File resolveWorldDir(String instanceId, String worldFolder) {
        File instance = resolveInstanceDir(instanceId);
        if (instance == null || worldFolder == null || worldFolder.trim().isEmpty()) return null;
        try {
            File saves = new File(instance, "saves").getCanonicalFile();
            File world = new File(saves, worldFolder).getCanonicalFile();
            if (!world.getParentFile().equals(saves) || !world.isDirectory()
                    || !new File(world, "level.dat").isFile()) return null;
            return world;
        } catch (IOException exception) {
            return null;
        }
    }

    JSONObject getInitialData() {
        JSONObject out = new JSONObject();
        try {
            out.put("appName", "IMZYY AXIS LAUNCHER LITE");
            out.put("appVersion", BuildConfig.VERSION_NAME);
            out.put("gameLaunchActive", gameLaunchActive || AxisGameRuntimeService.isActive(context));
            out.put("microsoftAuthConfigured", !BuildConfig.AXIS_MICROSOFT_CLIENT_ID.trim().isEmpty());
            out.put("microsoftAccount", microsoftAuth.getSavedAccount());
            out.put("profileName", guestProfiles.username().isEmpty() ? prefs.getString(KEY_PROFILE, "Player") : guestProfiles.username());
            out.put("guestLoggedIn", guestProfiles.isLoggedIn());
            out.put("guestProfileExists", guestProfiles.hasProfile());
            out.put("guestUsername", guestProfiles.username());
            out.put("performancePreset", prefs.getString(KEY_PRESET, "Balanced"));
            out.put("activeInstanceId", prefs.getString(KEY_ACTIVE, ""));
            out.put("instances", getInstances());
            out.put("skins", getSkins());
            out.put("versions", readCachedVersions());
            out.put("runtimes", runtimeManager.listRuntimes());
            out.put("nativeBundles", lwjglNativeBundles.listBundles());
            out.put("engine", getEngineStatus());
            out.put("servers", getServers());
            out.put("inviteRelayUrl", inviteService.relayUrl());
            out.put("inviteStatus", inviteService.status());
            out.put("renderers", getRendererInfo());
            out.put("device", getDeviceInfo());
            out.put("capabilities", capabilities());
        } catch (JSONException ignored) {
        }
        return out;
    }

    private JSONObject capabilities() throws JSONException {
        JSONObject c = new JSONObject();
        c.put("versionCatalog", true);
        c.put("instanceStorage", true);
        c.put("modrinthSearch", true);
        c.put("modPackageDownload", true);
        c.put("skinImport", true);
        c.put("guestLocalProfile", true);
        c.put("runtimeArchiveImport", true);
        c.put("androidLwjglNativeBundleImport", true);
        c.put("androidLwjglNativeBundleValidation", true);
        c.put("nativeEngineDiagnostics", true);
        c.put("nativeElfInspection", AxisNativeEngine.isLoaded());
        c.put("nativeGameInputQueue", AxisNativeEngine.isLoaded());
        c.put("nativeGameInputHostPort", AxisNativeEngine.isLoaded());
        c.put("nativeGameInputConnected", AxisNativeEngine.isLoaded() && AxisNativeEngine.getGameInputStatus().optBoolean("gameInputConnected", false));
        c.put("jvmChildProcessHost", false);
        c.put("childJvmProcessControl", false);
        c.put("embeddedJliHostAvailable", AxisNativeEngine.isLoaded());
        c.put("runtimeBionicInterpreterValidation", AxisNativeEngine.isLoaded());
        c.put("crossProcessInputIpc", AxisNativeEngine.isLoaded());
        c.put("lwjglInputEventConsumer", true);
        c.put("axisGlfwCallbackProvider", true);
        c.put("lwjglGlfwAndroidBackend", true); // Android GLFW surface JNI is loaded by the dedicated game process.
        c.put("upstreamLwjglGlfwAndroidNativeAbi", true); // Pinned Android/Bionic LWJGL modules are source-built and bundled by CI.
        c.put("worldAtlasOfflineIndex", true);
        c.put("androidBionicJvmChildProcess", false);
        c.put("embeddedAndroidJvmExecution", AxisNativeEngine.isLoaded());
        c.put("officialGameFileInstall", true);
        c.put("rendererHardwareDetection", true);
        c.put("vulkanCapabilityProbe", AxisNativeEngine.isLoaded());
        c.put("fabricProfileMetadata", true);
        c.put("neoforgeInstallerDownload", true);
        c.put("curseForgeManifestImport", true);
        c.put("optifineInstallerImport", true);
        c.put("rendererPreferenceStorage", true);
        c.put("serverBookmarksAndTcpCheck", true);
        c.put("minecraftMetadataLaunchSpecBuilder", true);
        c.put("minecraftMetadataLaunchPreflight", true);
        c.put("androidNativeDependencyExtraction", true);
        c.put("minecraftExecution", false); // Native LWJGL + graphics are still required for playable rendering.
        c.put("minecraftJvmProcessLaunch", AxisNativeEngine.isLoaded());
        c.put("minecraftGameLifecycleIntegrated", false); // Child JVM process control exists; Minecraft game lifecycle is not attached to a real GLFW window.
        c.put("multiplayerJoinHandoff", true); // LAN/online proxy address can now be injected into the launch spec.
        c.put("lwjglCompatibilityLayer", false);
        c.put("graphicsEglHost", true); // Surface-owning Activity now passes the Android Surface to GLFW/MojoExec EGL.
        c.put("rendererPluginAbi", true);
        c.put("rendererAdapterModulesBundled", false);
        c.put("openAlAudioHost", true); // AXIS diagnostic host source is present.
        c.put("openAlLwjglAdapterSourcePresent", true); // LWJGL Java binding uses liblwjgl.so + APK-provided libopenal.so; no liblwjgl_openal.so exists in this fork.
        c.put("openAlNativeModuleVerified", false); // Set only after inspecting the built APK.
        c.put("nativeInputRouter", AxisNativeEngine.isLoaded());
        c.put("gameProcessLifecycle", true); // Generic child-process wait/stop/shutdown primitives.
        c.put("minecraftGameLifecycleIntegrated", false);
        c.put("microsoftAuth", !BuildConfig.AXIS_MICROSOFT_CLIENT_ID.trim().isEmpty());
        c.put("microsoftAuthAccountSignedIn", microsoftAuth.getSavedAccount().optBoolean("signedIn", false));
        c.put("rendererAdapters", false); // No renderer exports the AXIS plugin ABI; MobileGlues and GL4ES are packaged separately.
        c.put("inviteCodeLan", true);
        c.put("inviteCodeOnlineRelay", true);
        c.put("inviteTcpRelayTunnel", true);
        c.put("multiplayerJoin", false); // Address handoff is wired; end-to-end in-game join still needs Android LWJGL ABI.
        c.put("guestServerAuthentication", false); // Offline guest is not a Microsoft/Minecraft session.
        c.put("inGameControls", false);
        c.put("modArchiveImport", true);
        c.put("mrpackImport", true);
        c.put("shaderSearchAndInstall", true);
        c.put("shaderOptionOptimization", true);
        c.put("controlLayoutImport", true);
        c.put("instanceClone", true);
        c.put("instanceBackupExport", true);
        c.put("instanceBackupImport", true);
        c.put("perInstanceLaunchOptions", true);
        return c;
    }

    private JSONObject getEngineStatus() throws JSONException {
        JSONObject status = new JSONObject();
        JSONObject bridge = AxisNativeEngine.getBridgeInfo();
        JSONArray runtimeChecks = new JSONArray();
        int jvmCandidates = 0;
        JSONArray installed = runtimeManager.listRuntimes();
        for (int index = 0; index < installed.length(); index++) {
            JSONObject runtime = installed.optJSONObject(index);
            if (runtime == null) continue;
            String id = runtime.optString("id", "");
            String relativeJvm = runtime.optString("jvmLibrary", "");
            String relativeJava = runtime.optString("java", "");
            String relativeJli = runtime.optString("jliLibrary", "");
            File runtimeBase = new File(runtimesDir, id);
            File jvmFile = relativeJvm.isEmpty() ? null : new File(runtimeBase, relativeJvm);
            File javaFile = relativeJava.isEmpty() ? null : new File(runtimeBase, relativeJava);
            File jliFile = relativeJli.isEmpty() ? null : new File(runtimeBase, relativeJli);
            JSONObject jvmProbe = jvmFile != null && jvmFile.isFile()
                    ? AxisNativeEngine.inspectElf(jvmFile.getAbsolutePath(), true)
                    : new JSONObject().put("ok", false).put("error", "jvm_library_missing");
            JSONObject javaProbe = javaFile != null && javaFile.isFile()
                    ? AxisNativeEngine.inspectElf(javaFile.getAbsolutePath(), false)
                    : new JSONObject().put("ok", false).put("error", "java_executable_missing");
            JSONObject jliProbe = jliFile != null && jliFile.isFile()
                    ? AxisNativeEngine.inspectElf(jliFile.getAbsolutePath(), false)
                    : new JSONObject().put("ok", false).put("error", "jli_library_missing");
            boolean candidate = jvmProbe.optBoolean("ok", false)
                    && jvmProbe.optBoolean("jniCreateJavaVmExport", false)
                    && javaProbe.optBoolean("ok", false)
                    && "/system/bin/linker64".equals(javaProbe.optString("interpreter", ""))
                    && jliProbe.optBoolean("ok", false)
                    && jliProbe.optBoolean("jliLaunchExport", false);
            if (candidate) jvmCandidates++;
            boolean executionVerified = runtime.optBoolean("executionVerified", false);
            JSONObject item = new JSONObject();
            item.put("id", id);
            item.put("version", runtime.optString("version", "Unknown"));
            item.put("javaMajor", runtime.optInt("javaMajor", MinecraftRuntimeProfile.parseRuntimeMajor(runtime.optString("version", ""))));
            item.put("jvmLibrary", relativeJvm);
            item.put("jliLibrary", relativeJli);
            item.put("jliLaunchExport", jliProbe.optBoolean("jliLaunchExport", false));
            item.put("candidate", candidate);
            item.put("bionicCompatible", candidate);
            item.put("bionicInterpreter", javaProbe.optString("interpreter", ""));
            item.put("executionVerified", executionVerified);
            item.put("lastProbe", runtime.optJSONObject("lastProbe"));
            item.put("probe", new JSONObject().put("java", javaProbe).put("jvm", jvmProbe).put("jli", jliProbe));
            item.put("note", executionVerified
                    ? "Embedded Android JLI berhasil memuat libjvm.so dan menjalankan -version. Ini belum membuktikan Minecraft/LWJGL/renderer gameplay."
                    : candidate
                    ? "Bionic ARM64, JNI_CreateJavaVM dan JLI_Launch terdeteksi. Tekan Test JVM untuk menjalankan JLI di proses Android terisolasi."
                    : "Runtime belum lolos validasi ELF Android/Bionic ARM64, libjvm.so, dan libjli.so/JLI_Launch.");
            runtimeChecks.put(item);
        }

        int requiredJavaMajor = 0;
        String requiredLwjglVersion = "";
        Set<String> requiredLwjglModules = new HashSet<>();
        String activeInstanceId = prefs.getString(KEY_ACTIVE, "");
        InstanceRef active = findInstance(activeInstanceId, getInstances());
        if (active.isValid) {
            String versionId = active.item.optString("version", "");
            File metadataFile = new File(new File(new File(instancesDir, activeInstanceId), ".minecraft"),
                    "versions/" + versionId + "/" + versionId + ".json");
            JSONObject metadata = null;
            if (metadataFile.isFile()) {
                try { metadata = new JSONObject(readText(metadataFile)); }
                catch (Exception ignored) { }
            }
            requiredJavaMajor = MinecraftRuntimeProfile.requiredJavaMajor(versionId, metadata);
            if (metadata != null) {
                try {
                    requiredLwjglVersion = MinecraftLaunchSpecBuilder.requiredLwjglVersion(metadata);
                    requiredLwjglModules = MinecraftLaunchSpecBuilder.requiredLwjglModules(metadata);
                } catch (Exception ignored) { }
            }
        }
        JSONArray lwjglBundles = lwjglNativeBundles.listBundles();
        boolean exactLwjglBundleAvailable = false;
        JSONObject exactLwjglBundle = null;
        for (int index = 0; index < lwjglBundles.length(); index++) {
            JSONObject bundle = lwjglBundles.optJSONObject(index);
            if (bundle == null || !requiredLwjglVersion.equals(bundle.optString("lwjglVersion", ""))
                    || !bundle.optBoolean("filesPresent", false)) continue;
            Set<String> modules = new HashSet<>();
            JSONArray entries = bundle.optJSONArray("modules");
            if (entries != null) for (int moduleIndex = 0; moduleIndex < entries.length(); moduleIndex++) {
                modules.add(entries.optString(moduleIndex, ""));
            }
            int lwjglMajor = requiredLwjglVersion.startsWith("3.") ? 3 : 2;
            Set<String> requiredNativeModules = AndroidLwjglNativeBundleManager
                    .nativeBundleRequiredModules(lwjglMajor, requiredLwjglModules);
            if (modules.containsAll(requiredNativeModules)) {
                exactLwjglBundleAvailable = true;
                exactLwjglBundle = bundle;
                break;
            }
        }
        JSONObject compatibleRuntime = MinecraftRuntimeProfile.findExactBionicRuntime(installed, requiredJavaMajor, false);
        JSONObject inputStatus = AxisNativeEngine.getGameInputStatus();
        JSONObject vulkanProbe = AxisNativeEngine.probeVulkanCapabilities();
        status.put("nativeBridge", bridge);
        status.put("vulkanProbe", vulkanProbe);
        status.put("vulkanPhysicalDeviceAvailable", vulkanProbe.optBoolean("available", false));
        status.put("zinkPreliminaryCandidate", vulkanProbe.optBoolean("zinkPreliminaryCandidate", false));
        status.put("zinkFullProfileVerified", vulkanProbe.optBoolean("fullProfileVerified", false));
        status.put("nativeInputRouterReady", inputStatus.optBoolean("nativeRouterReady", false));
        status.put("gameInputHostAttached", inputStatus.optBoolean("gameHostAttached", false));
        status.put("queuedInputEvents", inputStatus.optInt("queuedEvents", 0));
        status.put("runtimeChecks", runtimeChecks);
        status.put("jniVmCandidates", jvmCandidates);
        status.put("runtimeImportCount", installed.length());
        status.put("requiredJavaMajor", requiredJavaMajor);
        status.put("requiredLwjglVersion", requiredLwjglVersion);
        status.put("lwjglNativeBundleCount", lwjglBundles.length());
        status.put("builtinLwjgl333BundleAssetPresent", lwjglNativeBundles.hasBundledLwjgl333Asset());
        status.put("matchingLwjglNativeBundleAvailable", exactLwjglBundleAvailable);
        status.put("matchingLwjglNativeBundleId", exactLwjglBundle == null ? "" : exactLwjglBundle.optString("id", ""));
        status.put("compatibleRuntimeFound", compatibleRuntime != null);
        status.put("compatibleRuntimeVerified", compatibleRuntime != null && compatibleRuntime.optBoolean("executionVerified", false));
        status.put("compatibleRuntimeId", compatibleRuntime == null ? "" : compatibleRuntime.optString("id", ""));
        status.put("jvmCanExecute", compatibleRuntime != null && compatibleRuntime.optBoolean("executionVerified", false));
        status.put("jvmChildProcessHost", false);
        status.put("embeddedJliHostAvailable", AxisNativeEngine.isLoaded());
        status.put("embeddedAndroidJvmExecutionVerified", compatibleRuntime != null
                && compatibleRuntime.optBoolean("executionVerified", false));
        status.put("androidGameProcessIsolated", true);
        status.put("childJvmProcessControl", false);
        status.put("inputIpcBridge", AxisNativeEngine.isLoaded());
        status.put("lwjglInputEventConsumer", true);
        status.put("axisGlfwCallbackProvider", true);
        status.put("axisMultiTouchControllerPresent", true);
        status.put("axisTouchOverlayDiagnosticOnly", false);
        boolean androidGlfwNativePackaged = hasNativeLibrary("libpojavexec.so");
        boolean fullNativeHostBridgePackaged = hasMinecraftNativeHostBridge();
        boolean mobileGluesPackaged = hasNativeLibrary("libmobileglues.so");
        boolean gl4esPackaged = hasNativeLibrary("libGL.so");
        status.put("lwjglGlfwAndroidBackend", androidGlfwNativePackaged);
        status.put("upstreamLwjglGlfwAndroidNativeAbi", androidGlfwNativePackaged);
        status.put("androidLwjglWindowBridgePackaged", androidGlfwNativePackaged);
        status.put("axisSurfaceWindowBridgeSourcePresent", true);
        status.put("matchingLwjglNativeBundleAvailable", exactLwjglBundleAvailable);
        status.put("lwjglIntegrated", false);
        status.put("eglSurfaceHostAvailable", true);
        status.put("eglSurfaceIntegrated", true);
        status.put("eglSurfaceDeviceVerified", false);
        status.put("androidLwjglNativeSourceBuildConfigured", true);
        status.put("openAlNativeHostSourcePresent", true);
        status.put("openAlNativeModulePackaged", hasNativeLibrary("libopenal.so"));
        status.put("openAlNativeModuleVerified", false);
        status.put("openAlLwjglAdapterSourcePresent", true);
        status.put("openAlLwjglBindingDependenciesAvailable", exactLwjglBundleAvailable
                && requiredLwjglModules.contains("openal") && hasNativeLibrary("libopenal.so"));
        status.put("openAlIntegrated", false);
        status.put("openAlDevicePlaybackVerified", false);
        status.put("mobileGluesNativeLibraryPackaged", mobileGluesPackaged);
        status.put("gl4esNativeLibraryPackaged", gl4esPackaged);
        status.put("mobileGluesChildJvmEnvironmentWired", true);
        status.put("nativeRendererPathWired", fullNativeHostBridgePackaged && (mobileGluesPackaged || gl4esPackaged));
        status.put("nativeRendererDeviceVerified", false);
        status.put("zinkMesaRuntimePackaged", hasNativeLibrary("libgallium_dri.so") && hasNativeLibrary("libEGL_mesa.so"));
        status.put("virglHostTransportPackaged", hasNativeLibrary("libvirglrenderer.so") && hasNativeLibrary("libaxis-virgl-host.so"));
        status.put("minecraftGlfwWindowTouchIntegrated", false);
        status.put("mojangAndroidBionicNativeSetAvailable", exactLwjglBundleAvailable);
        status.put("glfwInputDispatchSourceAvailable", hasNativeLibrary("libpojavexec.so"));
        status.put("gameInputIntegrated", false);
        status.put("gameInputDeviceVerified", false);
        status.put("minecraftReady", false);
        status.put("summary", activeInstanceId.isEmpty()
                ? "Import runtime Android/Bionic ARM64; AXIS akan mencocokkan Java major dari metadata Mojang saat instance dipilih."
                : compatibleRuntime == null
                ? "Instance aktif membutuhkan Java " + requiredJavaMajor + ". Belum ada arsip runtime dengan major version yang cocok."
                : compatibleRuntime.optBoolean("executionVerified", false)
                ? "Embedded JLI Java " + requiredJavaMajor + " berhasil diuji dalam proses Android terisolasi. Ini memvalidasi startup JVM, bukan gameplay Minecraft, audio, input, atau world rendering."
                : "Arsip Java " + requiredJavaMajor + " cocok dan host embedded JLI tersedia. Jalankan Test JVM untuk menguji JLI; Minecraft tetap menjalani preflight terpisah.");
        return status;
    }

    private JSONObject getDeviceInfo() throws JSONException {
        JSONObject d = new JSONObject();
        ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
        ActivityManager.MemoryInfo memory = new ActivityManager.MemoryInfo();
        if (am != null) am.getMemoryInfo(memory);
        long totalMb = memory.totalMem > 0 ? memory.totalMem / (1024L * 1024L) : 0;
        long availableMb = memory.availMem > 0 ? memory.availMem / (1024L * 1024L) : 0;
        d.put("device", Build.MANUFACTURER + " " + Build.MODEL);
        d.put("android", Build.VERSION.RELEASE);
        d.put("sdk", Build.VERSION.SDK_INT);
        d.put("abi", Build.SUPPORTED_ABIS.length > 0 ? Build.SUPPORTED_ABIS[0] : "unknown");
        d.put("cpuCores", Runtime.getRuntime().availableProcessors());
        d.put("totalMemoryMb", totalMb);
        d.put("availableMemoryMb", availableMb);
        d.put("thermalStatus", getThermalStatus());
        d.put("fps", "Belum tersedia: game belum dijalankan oleh runtime launcher");
        d.put("gpu", "Android tidak menyediakan nama GPU universal melalui API standar");
        try {
            PackageManager pm = context.getPackageManager();
            ConfigurationInfo config = am == null ? null : am.getDeviceConfigurationInfo();
            d.put("glesVersion", config == null ? "unknown" : String.format(Locale.ROOT, "%d.%d", (config.reqGlEsVersion >> 16), (config.reqGlEsVersion & 0xffff)));
            d.put("vulkanHardwareFeature", Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && pm.hasSystemFeature(PackageManager.FEATURE_VULKAN_HARDWARE_LEVEL));
            d.put("vulkanVersionFeature", Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && pm.hasSystemFeature(PackageManager.FEATURE_VULKAN_HARDWARE_VERSION));
        } catch (Exception ignored) {
            d.put("glesVersion", "unknown");
            d.put("vulkanHardwareFeature", false);
            d.put("vulkanVersionFeature", false);
        }
        return d;
    }

    private boolean hasNativeLibrary(String libraryName) {
        if (libraryName == null || !libraryName.matches("lib[A-Za-z0-9_.-]+\\.so")) return false;
        return new File(AxisNativeLibraries.directory(context), libraryName).isFile();
    }

    private boolean supportsGles(int major) {
        ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
        ConfigurationInfo info = am == null ? null : am.getDeviceConfigurationInfo();
        int version = info == null ? 0 : info.reqGlEsVersion;
        return version >= (major << 16);
    }

    private boolean hasMinecraftNativeHostBridge() {
        return hasNativeLibrary("libaxisengine.so")
                && hasNativeLibrary("libpojavexec.so")
                && hasNativeLibrary("libopenal.so");
    }

    private boolean hasVulkanHardwareFeature() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return false;
        return context.getPackageManager().hasSystemFeature(PackageManager.FEATURE_VULKAN_HARDWARE_LEVEL);
    }

    private JSONArray getRendererInfo() {
        JSONArray result = new JSONArray();
        boolean gles2 = supportsGles(2);
        boolean gles3 = supportsGles(3);
        JSONObject vulkanProbe = AxisNativeEngine.probeVulkanCapabilities();
        boolean vulkan = vulkanProbe.optBoolean("available", false) || hasVulkanHardwareFeature();
        boolean zinkPreliminaryCandidate = vulkanProbe.optBoolean("zinkPreliminaryCandidate", false);
        boolean mobileGlues = hasNativeLibrary("libmobileglues.so");
        boolean gl4es = hasNativeLibrary("libGL.so");
        boolean mesaZink = hasNativeLibrary("libgallium_dri.so")
                && hasNativeLibrary("libEGL_mesa.so");
        boolean virgl = hasNativeLibrary("libvirglrenderer.so")
                && hasNativeLibrary("libaxis-virgl-host.so");
        boolean angle = hasNativeLibrary("libEGL_angle.so");
        boolean gameHostBridge = hasMinecraftNativeHostBridge();
        boolean mobileGluesSelectable = gles3 && mobileGlues && gameHostBridge;
        boolean gl4esSelectable = gles2 && gl4es && gameHostBridge;
        try {
            result.put(new JSONObject().put("id", "mobileglues").put("name", "MobileGlues")
                    .put("hardware", gles3).put("installed", mobileGlues)
                    .put("available", mobileGluesSelectable).put("selectable", mobileGluesSelectable)
                    .put("androidHostBridgeReady", mobileGluesSelectable).put("deviceVerified", false)
                    .put("minecraftGameBridgeReady", false)
                    .put("reason", !gles3 ? "Perangkat membutuhkan OpenGL ES 3.0 minimum." : !mobileGlues
                            ? "libmobileglues.so belum terpaket di APK ini." : !gameHostBridge
                            ? "Native host game ARM64 belum lengkap: axisengine, Amethyst/Pojav GLFW bridge, dan OpenAL harus tersedia."
                            : "MobileGlues tersedia untuk dipilih dan sudah terhubung ke jalur host GLFW/Surface AXIS; render world Minecraft tetap menunggu uji perangkat."));
            result.put(new JSONObject().put("id", "gl4es").put("name", "GL4ES")
                    .put("hardware", gles2).put("installed", gl4es)
                    .put("available", gl4esSelectable).put("selectable", gl4esSelectable)
                    .put("androidHostBridgeReady", gl4esSelectable).put("deviceVerified", false)
                    .put("minecraftGameBridgeReady", false)
                    .put("reason", !gles2 ? "OpenGL ES 2.0 tidak terdeteksi." : !gl4es
                            ? "libGL.so belum terpaket di APK ini." : !gameHostBridge
                            ? "Native host game ARM64 belum lengkap: axisengine, Amethyst/Pojav GLFW bridge, dan OpenAL harus tersedia."
                            : "GL4ES tersedia untuk dipilih dan sudah terhubung ke jalur host GLFW/Surface AXIS; render world Minecraft tetap menunggu uji perangkat."));
            result.put(new JSONObject().put("id", "zink").put("name", "Zink (OpenGL over Vulkan)")
                    .put("hardware", vulkan).put("installed", mesaZink)
                    .put("available", false).put("minecraftGameBridgeReady", false)
                    .put("zinkPreliminaryCandidate", zinkPreliminaryCandidate)
                    .put("fullProfileVerified", vulkanProbe.optBoolean("fullProfileVerified", false))
                    .put("reason", !vulkan ? "Vulkan physical device tidak terdeteksi oleh loader Android." : !mesaZink
                            ? "Mesa Zink belum dipaketkan. Probe Vulkan AXIS hanya kandidat awal, bukan validasi seluruh profil Mesa Zink."
                            : "Library Mesa terdeteksi, tetapi profil fitur lengkap dan jalur EGL/GLFW Minecraft belum tervalidasi."));
            result.put(new JSONObject().put("id", "vulkan").put("name", "Vulkan API")
                    .put("hardware", vulkan).put("installed", false).put("available", false)
                    .put("probe", vulkanProbe)
                    .put("reason", vulkan ? "Vulkan physical device terdeteksi; AXIS belum memiliki renderer Vulkan langsung untuk Minecraft." : "Vulkan physical device tidak terdeteksi."));
            result.put(new JSONObject().put("id", "virgl").put("name", "VirGL")
                    .put("hardware", false).put("installed", virgl).put("available", false)
                    .put("minecraftGameBridgeReady", false)
                    .put("reason", "VirGL memerlukan QEMU guest dan virtio host transport; AXIS belum menjalankan VM guest tersebut."));
            result.put(new JSONObject().put("id", "angle").put("name", "ANGLE")
                    .put("hardware", gles3).put("installed", angle).put("available", false)
                    .put("minecraftGameBridgeReady", false)
                    .put("reason", !angle ? "libEGL_angle.so belum dipaketkan." : "ANGLE terpasang, tetapi belum tersedia untuk gameplay karena native GLFW/LWJGL Minecraft belum terhubung."));
            result.put(new JSONObject().put("id", "android-gles").put("name", "Android OpenGL ES")
                    .put("hardware", gles2).put("installed", true).put("available", false)
                    .put("reason", "API grafis perangkat terdeteksi; native GLFW/LWJGL Android belum tersedia."));
        } catch (JSONException ignored) { }
        return result;
    }

    private String getThermalStatus() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return "Thermal API tidak tersedia";
        try {
            PowerManager pm = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
            if (pm == null) return "Tidak diketahui";
            switch (pm.getCurrentThermalStatus()) {
                case PowerManager.THERMAL_STATUS_NONE: return "Normal";
                case PowerManager.THERMAL_STATUS_LIGHT: return "Ringan";
                case PowerManager.THERMAL_STATUS_MODERATE: return "Sedang";
                case PowerManager.THERMAL_STATUS_SEVERE: return "Tinggi";
                case PowerManager.THERMAL_STATUS_CRITICAL: return "Kritis";
                case PowerManager.THERMAL_STATUS_EMERGENCY: return "Darurat";
                case PowerManager.THERMAL_STATUS_SHUTDOWN: return "Shutdown threshold";
                default: return "Tidak diketahui";
            }
        } catch (Exception e) {
            return "Tidak diketahui";
        }
    }

    String registerGuest(String username, String password) {
        JSONObject result = guestProfiles.register(username, password);
        if (result.optBoolean("ok")) {
            log("Created device-local guest profile");
            dispatchState();
        }
        return result.toString();
    }

    String loginGuest(String username, String password) {
        JSONObject result = guestProfiles.login(username, password);
        if (result.optBoolean("ok")) {
            log("Opened device-local guest profile");
            dispatchState();
        }
        return result.toString();
    }

    String logoutGuest() {
        guestProfiles.logout();
        log("Guest profile signed out locally");
        dispatchState();
        return success("Berhasil keluar dari guest profile lokal.", null);
    }

    void importRuntimeAsync(Uri uri) {
        try {
            io.execute(() -> {
                JSONObject result = runtimeManager.importRuntime(uri);
                if (result.optBoolean("ok")) log("Imported ARM64 runtime archive");
                else log("Runtime archive import failed: " + result.optString("message"));
                callback.onResult("runtimeImport", result);
                dispatchState();
            });
        } catch (RejectedExecutionException rejected) {
            callback.onResult("runtimeImport", message("Launcher sedang ditutup; import runtime dibatalkan."));
        }
    }

    void downloadRecommendedJava21() {
        if (Build.SUPPORTED_ABIS.length == 0 || !"arm64-v8a".equalsIgnoreCase(Build.SUPPORTED_ABIS[0])) {
            callback.onResult("runtimeImport", message("Download Java 21 rekomendasi AXIS saat ini hanya tersedia untuk Android ARM64 (arm64-v8a)."));
            return;
        }
        try {
            io.execute(() -> {
                JSONObject result = runtimeManager.downloadRecommendedJava21((downloaded, total) -> {
                    JSONObject progress = new JSONObject();
                    try {
                        progress.put("downloaded", downloaded);
                        progress.put("total", total);
                        progress.put("message", total > 0
                                ? String.format(Locale.ROOT, "Mengunduh Java 21 · %.1f / %.1f MB", downloaded / 1048576.0, total / 1048576.0)
                                : String.format(Locale.ROOT, "Mengunduh Java 21 · %.1f MB", downloaded / 1048576.0));
                    } catch (JSONException ignored) { }
                    callback.onResult("runtimeDownloadProgress", progress);
                });
                if (result.optBoolean("ok")) log("Downloaded and SHA-256 verified the recommended Android Java 21 runtime");
                else log("Recommended Java 21 download failed: " + result.optString("message"));
                callback.onResult("runtimeImport", result);
                dispatchState();
            });
        } catch (RejectedExecutionException rejected) {
            callback.onResult("runtimeImport", message("Launcher sedang ditutup; download runtime dibatalkan."));
        }
    }

    void importLwjglNativeBundle(Uri uri) {
        try {
            io.execute(() -> {
                JSONObject result = lwjglNativeBundles.importBundle(uri);
                if (result.optBoolean("ok")) log("Imported and verified Android/Bionic ARM64 LWJGL native bundle");
                else log("LWJGL native bundle import failed: " + result.optString("message"));
                callback.onResult("nativeBundleImport", result);
                dispatchState();
            });
        } catch (RejectedExecutionException rejected) {
            callback.onResult("nativeBundleImport", message("Launcher sedang ditutup; native bundle tidak diimpor."));
        }
    }

    void installMinecraftVersion(String instanceId, String versionId) {
        if (!guestProfiles.isLoggedIn()) {
            callback.onResult("gameInstallComplete", message("Masuk ke guest profile lokal sebelum memasang file game."));
            return;
        }
        io.execute(() -> {
            try {
                InstanceRef ref = findInstance(instanceId, getInstances());
                if (!ref.isValid) throw new IllegalArgumentException("Pilih instance yang valid terlebih dahulu.");
                if (Build.SUPPORTED_ABIS.length == 0 || !"arm64-v8a".equalsIgnoreCase(Build.SUPPORTED_ABIS[0])) {
                    throw new IllegalStateException("Installer ini ditujukan untuk Android ARM64 (arm64-v8a).");
                }
                MojangGameInstaller installer = new MojangGameInstaller(progress -> callback.onResult("gameProgress", progress));
                JSONObject result = installer.install(new File(instancesDir, instanceId), versionId);
                if (result.optBoolean("ok")) {
                    ref.item.put("filesInstalled", true);
                    ref.item.put("filesInstalledVersion", result.optString("version"));
                    ref.item.put("filesInstalledAt", System.currentTimeMillis());
                    writeAtomic(new File(new File(instancesDir, instanceId), "instance.json"), ref.item.toString(2).getBytes(StandardCharsets.UTF_8));
                    saveInstances(ref.item, instanceId, false);
                    log("Official game files installed for " + result.optString("version"));
                } else {
                    log("Game file installation failed: " + result.optString("message"));
                }
                callback.onResult("gameInstallComplete", result);
                dispatchState();
            } catch (Exception e) {
                log("Game installation error: " + safeMessage(e));
                callback.onResult("gameInstallComplete", message("Instalasi game gagal: " + safeMessage(e)));
            }
        });
    }

    String addServer(String name, String host, String portText) {
        if (!guestProfiles.isLoggedIn()) return error("Masuk ke guest profile terlebih dahulu.");
        String cleanName = cleanLabel(name, 32);
        String cleanHost = host == null ? "" : host.trim().toLowerCase(Locale.ROOT);
        if (cleanName.isEmpty()) return error("Nama server tidak boleh kosong.");
        if (cleanHost.length() > 253 || !cleanHost.matches("[a-z0-9.-]+")) return error("Host harus berupa domain atau IPv4 tanpa protokol.");
        int port;
        try { port = Integer.parseInt(portText); } catch (Exception e) { return error("Port harus berupa angka."); }
        if (port < 1 || port > 65535) return error("Port harus berada pada rentang 1–65535.");
        try {
            JSONArray servers = getServers();
            for (int i = 0; i < servers.length(); i++) {
                JSONObject current = servers.optJSONObject(i);
                if (current != null && cleanHost.equals(current.optString("host")) && port == current.optInt("port")) {
                    return error("Server ini sudah ada di daftar.");
                }
            }
            JSONObject item = new JSONObject();
            item.put("id", UUID.randomUUID().toString().replace("-", "").substring(0, 12));
            item.put("name", cleanName);
            item.put("host", cleanHost);
            item.put("port", port);
            item.put("status", "Belum diperiksa");
            servers.put(item);
            prefs.edit().putString(KEY_SERVERS, servers.toString()).apply();
            dispatchState();
            return success("Server disimpan sebagai bookmark. Pemeriksaan berikutnya hanya menguji koneksi TCP, bukan login Minecraft.", item);
        } catch (Exception e) {
            return error("Gagal menyimpan server: " + safeMessage(e));
        }
    }

    String removeServer(String id) {
        JSONArray current = getServers();
        JSONArray updated = new JSONArray();
        boolean removed = false;
        for (int i = 0; i < current.length(); i++) {
            JSONObject item = current.optJSONObject(i);
            if (item == null) continue;
            if (id.equals(item.optString("id"))) removed = true;
            else updated.put(item);
        }
        if (!removed) return error("Server tidak ditemukan.");
        prefs.edit().putString(KEY_SERVERS, updated.toString()).apply();
        dispatchState();
        return success("Bookmark server dihapus.", null);
    }

    void testServerConnection(String id) {
        io.execute(() -> {
            JSONObject result = new JSONObject();
            try {
                JSONObject target = null;
                JSONArray servers = getServers();
                for (int i = 0; i < servers.length(); i++) {
                    JSONObject item = servers.optJSONObject(i);
                    if (item != null && id.equals(item.optString("id"))) { target = item; break; }
                }
                if (target == null) throw new IllegalArgumentException("Server tidak ditemukan.");
                String host = target.getString("host");
                int port = target.getInt("port");
                long start = System.currentTimeMillis();
                try (Socket socket = new Socket()) {
                    socket.connect(new InetSocketAddress(host, port), 3500);
                }
                result.put("ok", true);
                result.put("id", id);
                result.put("latencyMs", System.currentTimeMillis() - start);
                result.put("message", "Port TCP dapat dijangkau. Ini bukan verifikasi Minecraft, belum menguji versi server, dan belum melakukan login.");
            } catch (Exception e) {
                try {
                    result.put("ok", false);
                    result.put("id", id);
                    result.put("message", "Port TCP tidak dapat dijangkau: " + safeMessage(e));
                } catch (JSONException ignored) {
                }
            }
            callback.onResult("serverTest", result);
        });
    }

    String setInviteRelayUrl(String url) {
        JSONObject result = inviteService.saveRelayUrl(url);
        dispatchState();
        return result.toString();
    }

    void startLanInviteHost(String portText) {
        runInviteAction(() -> inviteService.startLanHost(parseInvitePort(portText)), "lan");
    }

    void joinLanInvite(String code) {
        runInviteAction(() -> inviteService.resolveLanInvite(code), "lan");
    }

    void startOnlineInviteHost(String portText) {
        runInviteAction(() -> inviteService.createOnlineHost(parseInvitePort(portText)), "online");
    }

    void joinOnlineInvite(String code, String playerName) {
        runInviteAction(() -> inviteService.joinOnline(code, playerName), "online");
    }

    void stopInviteSession() {
        runInviteAction(inviteService::stop, "online");
    }

    private void runInviteAction(java.util.concurrent.Callable<JSONObject> action, String mode) {
        try {
            io.execute(() -> {
                JSONObject result;
                try {
                    result = action.call();
                } catch (Exception e) {
                    result = new JSONObject();
                    try { result.put("ok", false).put("mode", mode).put("message", safeMessage(e)); }
                    catch (JSONException ignored) { }
                }
                callback.onResult("inviteResult", result);
                dispatchState();
            });
        } catch (RejectedExecutionException e) {
            JSONObject result = message("Launcher sedang ditutup; aksi invite dibatalkan.");
            try { result.put("ok", false).put("mode", mode); } catch (JSONException ignored) { }
            callback.onResult("inviteResult", result);
        }
    }

    private static int parseInvitePort(String value) {
        try {
            int port = Integer.parseInt(value == null ? "" : value.trim());
            if (port < 1 || port > 65535) throw new NumberFormatException();
            return port;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Port server Minecraft harus 1–65535.");
        }
    }

    private JSONArray getServers() {
        try {
            JSONArray source = new JSONArray(prefs.getString(KEY_SERVERS, "[]"));
            JSONArray result = new JSONArray();
            for (int i = 0; i < source.length(); i++) {
                JSONObject item = source.optJSONObject(i);
                if (item == null) continue;
                String host = item.optString("host", "");
                int port = item.optInt("port", 0);
                if (isSafeId(item.optString("id", "")) && host.matches("[a-zA-Z0-9.-]{1,253}") && port > 0 && port <= 65535) result.put(item);
            }
            return result;
        } catch (JSONException e) {
            return new JSONArray();
        }
    }

    private void dispatchState() {
        callback.onResult("state", getInitialData());
    }

    JSONArray getInstances() {
        JSONArray result = new JSONArray();
        JSONArray saved;
        try {
            saved = new JSONArray(prefs.getString(KEY_INSTANCES, "[]"));
        } catch (JSONException e) {
            saved = new JSONArray();
        }
        for (int i = 0; i < saved.length(); i++) {
            JSONObject item = saved.optJSONObject(i);
            if (item == null) continue;
            String id = item.optString("id", "");
            if (isSafeId(id) && new File(instancesDir, id).isDirectory()) result.put(item);
        }
        return result;
    }

    private JSONArray getSkins() {
        JSONArray result = new JSONArray();
        File[] files = skinsDir.listFiles();
        if (files == null) return result;
        for (File f : files) {
            if (!f.isFile() || !f.getName().toLowerCase(Locale.ROOT).endsWith(".png")) continue;
            JSONObject s = new JSONObject();
            try {
                s.put("name", f.getName());
                s.put("size", f.length());
                s.put("updated", f.lastModified());
                result.put(s);
            } catch (JSONException ignored) {
            }
        }
        return result;
    }

    private String readText(File file) throws Exception {
        if (file == null || !file.isFile()) throw new IllegalArgumentException("File teks tidak ditemukan.");
        long size = file.length();
        if (size < 0 || size > 8L * 1024L * 1024L) throw new IllegalStateException("File metadata melewati batas 8 MB.");
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }

    private JSONArray readCachedVersions() {
        File f = new File(cacheDir, "versions.json");
        if (!f.isFile()) return new JSONArray();
        try {
            JSONObject manifest = new JSONObject(readText(f));
            JSONArray source = manifest.optJSONArray("versions");
            return source == null ? new JSONArray() : source;
        } catch (Exception e) {
            log("Cached version manifest could not be read: " + e.getMessage());
            return new JSONArray();
        }
    }

    void refreshVersions() {
        io.execute(() -> {
            try {
                String json = httpGet(VERSION_MANIFEST, 30_000);
                JSONObject manifest = new JSONObject(json);
                writeAtomic(new File(cacheDir, "versions.json"), json.getBytes(StandardCharsets.UTF_8));
                JSONArray versions = manifest.optJSONArray("versions");
                JSONObject result = new JSONObject();
                result.put("versions", versions == null ? new JSONArray() : versions);
                result.put("latestRelease", manifest.optJSONObject("latest") == null ? "" : manifest.optJSONObject("latest").optString("release"));
                result.put("latestSnapshot", manifest.optJSONObject("latest") == null ? "" : manifest.optJSONObject("latest").optString("snapshot"));
                result.put("count", versions == null ? 0 : versions.length());
                log("Official Minecraft version manifest refreshed");
                callback.onResult("versions", result);
            } catch (Exception e) {
                log("Version catalog refresh failed: " + e.getMessage());
                callback.onResult("notice", message("Tidak bisa memuat katalog Mojang: " + safeMessage(e)));
            }
        });
    }

    String createInstance(String name, String versionId, String loader) {
        String cleanName = cleanLabel(name, 32);
        String cleanVersion = cleanLabel(versionId, 32);
        String cleanLoader = cleanLabel(loader, 16).toLowerCase(Locale.ROOT);
        if (cleanName.isEmpty()) return error("Nama instance tidak boleh kosong.");
        if (cleanVersion.isEmpty()) return error("Pilih atau masukkan ID versi Minecraft terlebih dahulu.");
        if (!cleanLoader.equals("vanilla") && !cleanLoader.equals("fabric") && !cleanLoader.equals("forge") && !cleanLoader.equals("neoforge") && !cleanLoader.equals("quilt") && !cleanLoader.equals("curseforge") && !cleanLoader.equals("optifine")) {
            return error("Library profile tidak dikenal.");
        }
        String librarySource = cleanLoader;
        String gameLoader = (cleanLoader.equals("curseforge") || cleanLoader.equals("optifine")) ? "vanilla" : cleanLoader;
        String id = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        File dir = new File(instancesDir, id);
        try {
            if (!dir.mkdirs()) return error("Folder instance gagal dibuat.");
            String[] children = {"mods", "config", "resourcepacks", "shaderpacks", "saves", "screenshots", "logs", "mod-library", "controls/imported"};
            for (String child : children) {
                File childDir = new File(dir, child);
                if (!childDir.mkdirs() && !childDir.isDirectory()) throw new IllegalStateException("Tidak bisa membuat folder " + child);
            }
            JSONObject item = new JSONObject();
            item.put("id", id);
            item.put("name", cleanName);
            item.put("version", cleanVersion);
            item.put("loader", gameLoader);
            item.put("librarySource", librarySource);
            item.put("rendererPreference", "auto");
            item.put("fpsLimit", 60);
            item.put("renderScale", 1.0d);
            item.put("vsync", true);
            item.put("autoPerformanceEnabled", true);
            item.put("created", System.currentTimeMillis());
            item.put("status", "Local instance data only");
            writeAtomic(new File(dir, "instance.json"), item.toString(2).getBytes(StandardCharsets.UTF_8));
            JSONArray all = getInstances();
            all.put(item);
            prefs.edit().putString(KEY_INSTANCES, all.toString()).putString(KEY_ACTIVE, id).apply();
            log("Created instance " + cleanName + " (" + id + ")");
            return success("Instance lokal berhasil dibuat. Pilih Prepare selected library untuk menyiapkan loader atau impor paket.", item);
        } catch (Exception e) {
            deleteRecursively(dir);
            return error("Gagal membuat instance: " + safeMessage(e));
        }
    }

    void prepareLibrary(String instanceId, String source, String overrideVersion) {
        io.execute(() -> {
            JSONObject result = new JSONObject();
            try {
                InstanceRef ref = findInstance(instanceId, getInstances());
                if (!ref.isValid) throw new IllegalArgumentException("Instance tidak ditemukan.");
                String kind = cleanLabel(source, 24).toLowerCase(Locale.ROOT);
                String mcVersion = ref.item.optString("version", "");
                if (!mcVersion.matches("[0-9]+\\.[0-9]+(?:\\.[0-9]+)?")) throw new IllegalArgumentException("Minecraft version ID tidak valid.");
                File instanceDir = new File(instancesDir, instanceId);
                File metadataDir = new File(instanceDir, "loader-metadata");
                if (!metadataDir.exists() && !metadataDir.mkdirs()) throw new IllegalStateException("Folder metadata tidak dapat dibuat.");
                if ("vanilla".equals(kind)) {
                    ref.item.put("loader", "vanilla");
                    ref.item.put("librarySource", "vanilla");
                    ref.item.put("libraryStatus", "VANILLA_BASE_SELECTED");
                    ref.item.put("libraryMessage", "Basis Vanilla dipilih. Unduh client JAR, libraries dan assets dari Java & Files.");
                    writeAtomic(new File(instanceDir, "instance.json"), ref.item.toString(2).getBytes(StandardCharsets.UTF_8));
                    saveInstances(ref.item, instanceId, false);
                    result.put("ok", true).put("message", "Profil Vanilla dipilih. Selanjutnya pasang file game melalui Java & Files.");
                } else if ("fabric".equals(kind)) {
                    String listUrl = "https://meta.fabricmc.net/v2/versions/loader/" + mcVersion;
                    JSONArray loaders = new JSONArray(httpGet(listUrl, 20000));
                    JSONObject chosen = null;
                    String requested = cleanLabel(overrideVersion, 40);
                    for (int i = 0; i < loaders.length(); i++) {
                        JSONObject candidate = loaders.optJSONObject(i);
                        JSONObject loader = candidate == null ? null : candidate.optJSONObject("loader");
                        if (loader == null) continue;
                        if (!requested.isEmpty() && requested.equals(loader.optString("version")) && loader.optBoolean("stable", false)) { chosen = candidate; break; }
                        if (requested.isEmpty() && loader.optBoolean("stable", false)) { chosen = candidate; break; }
                    }
                    if (chosen == null) throw new IllegalStateException("Versi Fabric loader stabil tidak ditemukan untuk Minecraft " + mcVersion + ".");
                    String loaderVersion = chosen.optJSONObject("loader").optString("version");
                    String profileUrl = "https://meta.fabricmc.net/v2/versions/loader/" + mcVersion + "/" + loaderVersion + "/profile/json";
                    JSONObject profile = new JSONObject(httpGet(profileUrl, 25000));
                    writeAtomic(new File(metadataDir, "fabric-profile.json"), profile.toString(2).getBytes(StandardCharsets.UTF_8));
                    ref.item.put("loader", "fabric");
                    ref.item.put("librarySource", "fabric");
                    ref.item.put("loaderVersion", loaderVersion);
                    ref.item.put("libraryStatus", "FABRIC_PROFILE_READY");
                    ref.item.put("libraryMessage", "Fabric profile JSON tersimpan; pemasangan dependency/runtime ke classpath game menunggu JVM host.");
                    writeAtomic(new File(instanceDir, "instance.json"), ref.item.toString(2).getBytes(StandardCharsets.UTF_8));
                    saveInstances(ref.item, instanceId, false);
                    result.put("ok", true).put("message", "Fabric " + loaderVersion + " profile berhasil diambil dan disimpan. Dependency belum dieksekusi ke game karena JVM host belum aktif.");
                } else if ("neoforge".equals(kind)) {
                    String xml = httpGet("https://maven.neoforged.net/releases/net/neoforged/neoforge/maven-metadata.xml", 25000);
                    String[] parts = mcVersion.split("\\.");
                    String minor = parts[1];
                    String patch = parts.length > 2 ? parts[2] : "0";
                    String prefix = minor + "." + patch + ".";
                    String requested = cleanLabel(overrideVersion, 48);
                    java.util.regex.Matcher matcher = java.util.regex.Pattern.compile("<version>([^<]+)</version>").matcher(xml);
                    String selected = "";
                    while (matcher.find()) {
                        String candidate = matcher.group(1).trim();
                        if (!candidate.startsWith(prefix) || !candidate.matches("[0-9]+(?:\\.[0-9]+)+")) continue;
                        if (!requested.isEmpty()) { if (candidate.equals(requested)) selected = candidate; }
                        else selected = candidate;
                    }
                    if (selected.isEmpty()) throw new IllegalStateException("NeoForge release stabil untuk Minecraft " + mcVersion + " tidak ditemukan. Isi loader version override dari katalog resmi bila tersedia.");
                    String installerUrl = "https://maven.neoforged.net/releases/net/neoforged/neoforge/" + selected + "/neoforge-" + selected + "-installer.jar";
                    File pendingDir = new File(instanceDir, "pending-installers");
                    if (!pendingDir.exists() && !pendingDir.mkdirs()) throw new IllegalStateException("Folder installer tidak dapat dibuat.");
                    File installer = new File(pendingDir, "neoforge-" + selected + "-installer.jar");
                    downloadLimited(installerUrl, installer, 180L * 1024L * 1024L);
                    String expectedSha1 = httpGet(installerUrl + ".sha1", 15000).trim().split("\\s+")[0];
                    if (!expectedSha1.matches("(?i)[0-9a-f]{40}") || !expectedSha1.equalsIgnoreCase(digest(installer, "SHA-1"))) {
                        installer.delete();
                        throw new SecurityException("Checksum NeoForge installer tidak cocok; file ditolak.");
                    }
                    try (ZipFile zip = new ZipFile(installer)) {
                        if (zip.size() == 0 || (zip.getEntry("install_profile.json") == null && zip.getEntry("META-INF/MANIFEST.MF") == null)) throw new IllegalStateException("File NeoForge bukan installer JAR yang valid.");
                    }
                    ref.item.put("loader", "neoforge");
                    ref.item.put("librarySource", "neoforge");
                    ref.item.put("loaderVersion", selected);
                    ref.item.put("libraryStatus", "NEOFORGE_INSTALLER_DOWNLOADED");
                    ref.item.put("libraryMessage", "Installer valid telah diunduh; menjalankan installer membutuhkan JVM host.");
                    writeAtomic(new File(instanceDir, "instance.json"), ref.item.toString(2).getBytes(StandardCharsets.UTF_8));
                    saveInstances(ref.item, instanceId, false);
                    result.put("ok", true).put("message", "NeoForge installer " + selected + " berhasil diunduh dan diperiksa. Tahap menjalankan installer menunggu JVM host.");
                } else if ("forge".equals(kind)) {
                    JSONObject promotions = new JSONObject(httpGet("https://files.minecraftforge.net/net/minecraftforge/forge/promotions_slim.json", 25000));
                    JSONObject promo = promotions.optJSONObject("promos");
                    String recommended = promo == null ? "" : promo.optString(mcVersion + "-recommended", "");
                    String selected = !cleanLabel(overrideVersion, 48).isEmpty() ? cleanLabel(overrideVersion, 48) : recommended;
                    if (selected.isEmpty()) throw new IllegalStateException("Forge tidak menyediakan build recommended untuk Minecraft " + mcVersion + ". Pilih versi yang didukung dari metadata resmi; jangan gunakan build acak.");
                    if (!selected.matches("[0-9]+(?:\\.[0-9]+)+")) throw new IllegalArgumentException("Versi Forge tidak valid.");
                    String installerUrl = "https://maven.minecraftforge.net/net/minecraftforge/forge/" + mcVersion + "-" + selected + "/forge-" + mcVersion + "-" + selected + "-installer.jar";
                    File pendingDir = new File(instanceDir, "pending-installers");
                    if (!pendingDir.exists() && !pendingDir.mkdirs()) throw new IllegalStateException("Folder installer tidak dapat dibuat.");
                    File installer = new File(pendingDir, "forge-" + mcVersion + "-" + selected + "-installer.jar");
                    downloadLimited(installerUrl, installer, 180L * 1024L * 1024L);
                    String sha1 = httpGet(installerUrl + ".sha1", 15000).trim().split("\\s+")[0];
                    if (!sha1.matches("(?i)[0-9a-f]{40}") || !sha1.equalsIgnoreCase(digest(installer, "SHA-1"))) { installer.delete(); throw new SecurityException("Checksum Forge installer tidak cocok."); }
                    try (ZipFile zip = new ZipFile(installer)) { if (zip.size() == 0 || zip.getEntry("install_profile.json") == null) throw new IllegalStateException("Forge installer JAR tidak valid."); }
                    ref.item.put("loader", "forge"); ref.item.put("librarySource", "forge"); ref.item.put("loaderVersion", selected);
                    ref.item.put("libraryStatus", "FORGE_INSTALLER_DOWNLOADED");
                    ref.item.put("libraryMessage", "Forge installer terverifikasi; eksekusi installer membutuhkan JVM host.");
                    writeAtomic(new File(instanceDir, "instance.json"), ref.item.toString(2).getBytes(StandardCharsets.UTF_8));
                    saveInstances(ref.item, instanceId, false);
                    result.put("ok", true).put("message", "Forge " + selected + " installer berhasil diunduh dan checksum-nya cocok. Tahap instalasi game menunggu JVM host.");
                } else if ("quilt".equals(kind)) {
                    JSONArray loaders = new JSONArray(httpGet("https://meta.quiltmc.org/v3/versions/loader/" + mcVersion, 20000));
                    String requested = cleanLabel(overrideVersion, 40);
                    JSONObject chosen = null;
                    for (int i = 0; i < loaders.length(); i++) {
                        JSONObject candidate = loaders.optJSONObject(i);
                        JSONObject loader = candidate == null ? null : candidate.optJSONObject("loader");
                        if (loader == null || !loader.optBoolean("stable", false)) continue;
                        if (requested.isEmpty() || requested.equals(loader.optString("version"))) { chosen = candidate; break; }
                    }
                    if (chosen == null) throw new IllegalStateException("Quilt loader stable tidak ditemukan untuk Minecraft " + mcVersion + ".");
                    String selected = chosen.optJSONObject("loader").optString("version");
                    JSONObject profile = new JSONObject(httpGet("https://meta.quiltmc.org/v3/versions/loader/" + mcVersion + "/" + selected + "/profile/json", 25000));
                    writeAtomic(new File(metadataDir, "quilt-profile.json"), profile.toString(2).getBytes(StandardCharsets.UTF_8));
                    ref.item.put("loader", "quilt"); ref.item.put("librarySource", "quilt"); ref.item.put("loaderVersion", selected);
                    ref.item.put("libraryStatus", "QUILT_PROFILE_READY");
                    ref.item.put("libraryMessage", "Quilt profile JSON tersimpan; classpath final memerlukan JVM host.");
                    writeAtomic(new File(instanceDir, "instance.json"), ref.item.toString(2).getBytes(StandardCharsets.UTF_8));
                    saveInstances(ref.item, instanceId, false);
                    result.put("ok", true).put("message", "Quilt " + selected + " stable profile berhasil disimpan. Dependency runtime belum dijalankan.");
                } else if ("curseforge".equals(kind) || "optifine".equals(kind)) {
                    result.put("ok", false).put("message", "Gunakan tombol Import CurseForge ZIP atau Import OptiFine JAR untuk memilih file resmi.");
                } else {
                    throw new IllegalArgumentException("Jenis library tidak didukung.");
                }
            } catch (Exception e) {
                try { result.put("ok", false).put("message", safeMessage(e)); } catch (JSONException ignored) { }
                log("Library preparation failed: " + safeMessage(e));
            }
            callback.onResult("library", result);
        });
    }

    String setRendererPreference(String instanceId, String renderer) {
        InstanceRef ref = findInstance(instanceId, getInstances());
        if (!ref.isValid) return error("Instance tidak ditemukan.");
        String value = cleanLabel(renderer, 24).toLowerCase(Locale.ROOT);
        if (!value.matches("auto|mobileglues|gl4es|zink|virgl|angle|vulkan")) return error("Renderer preference tidak dikenal.");
        if ("mobileglues".equals(value)) {
            if (!hasNativeLibrary("libmobileglues.so") || !supportsGles(3)) {
                return error("MobileGlues memerlukan libmobileglues.so dan OpenGL ES 3.0+ pada perangkat.");
            }
            if (!hasMinecraftNativeHostBridge()) {
                return error("Native host game ARM64 belum lengkap. Pastikan libaxisengine.so, libpojavexec.so, dan libopenal.so tersedia di build APK.");
            }
        } else if ("gl4es".equals(value)) {
            if (!hasNativeLibrary("libGL.so") || !supportsGles(2)) {
                return error("GL4ES memerlukan libGL.so dan OpenGL ES 2.0+ pada perangkat.");
            }
            if (!hasMinecraftNativeHostBridge()) {
                return error("Native host game ARM64 belum lengkap. Pastikan libaxisengine.so, libpojavexec.so, dan libopenal.so tersedia di build APK.");
            }
        } else if ("zink".equals(value)) {
            return error("Zink belum dapat dipilih: renderer Minecraft Android belum dibangun dan diverifikasi di AXIS.");
        } else if ("virgl".equals(value)) {
            return error("VirGL belum dapat dipilih: QEMU guest dan virtio host transport belum menjadi bagian runtime AXIS.");
        } else if ("angle".equals(value)) {
            return error("ANGLE belum terintegrasi ke EGL/GLFW Minecraft AXIS; library saja tidak cukup.");
        } else if ("vulkan".equals(value)) {
            return error("Vulkan langsung belum memiliki renderer LWJGL Minecraft di AXIS.");
        }
        try {
            ref.item.put("rendererPreference", value);
            ref.item.put("rendererPreferenceStatus", "auto".equals(value)
                    ? "AUTO_DEVICE_DEFAULT" : "ENGINE_PATH_CONFIGURED_DEVICE_GAMEPLAY_NOT_VERIFIED");
            writeAtomic(new File(new File(instancesDir, instanceId), "instance.json"), ref.item.toString(2).getBytes(StandardCharsets.UTF_8));
            saveInstances(ref.item, instanceId, false);
            dispatchState();
            String message = "Preferensi " + value + " disimpan. Saat launch AXIS mencocokkan library renderer, LWJGL Android, dan Surface game; keberhasilan masuk world tetap harus dikonfirmasi pada perangkat ini.";
            return success(message, ref.item);
        } catch (Exception e) { return error("Gagal menyimpan renderer preference: " + safeMessage(e)); }
    }

    String saveInstanceGraphicsOptions(String id, String fpsText, String renderScaleText, String vsyncText, boolean autoPerformanceEnabled) {
        InstanceRef ref = findInstance(id, getInstances());
        if (!ref.isValid) return error("Instance tidak ditemukan.");
        try {
            int fps = Integer.parseInt(cleanLabel(fpsText, 4));
            if (!(fps == 30 || fps == 45 || fps == 60 || fps == 90 || fps == 120 || fps == 144 || fps == 165 || fps == 240)) {
                return error("FPS cap harus 30, 45, 60, 90, 120, 144, 165, atau 240.");
            }
            double scale = Double.parseDouble(cleanLabel(renderScaleText, 8));
            boolean supportedScale = scale >= 0.50d && scale <= 1.00d
                    && Math.abs(scale * 100.0d - Math.rint(scale * 100.0d)) < 0.0001d
                    && (((int) Math.rint(scale * 100.0d)) % 5 == 0);
            if (!supportedScale) return error("Render scale harus 50%–100% dengan kelipatan 5%.");
            String vsync = cleanLabel(vsyncText, 8).toLowerCase(Locale.ROOT);
            if (!"on".equals(vsync) && !"off".equals(vsync)) return error("Pilihan VSync tidak valid.");
            ref.item.put("fpsLimit", fps);
            ref.item.put("renderScale", scale);
            ref.item.put("vsync", "on".equals(vsync));
            ref.item.put("autoPerformanceEnabled", autoPerformanceEnabled);
            ref.item.put("graphicsOptionsStatus", "SAVED_ONLY;MINECRAFT_FRAME_LOOP_AND_FRAMEBUFFER_NOT_CONNECTED");
            if (!autoPerformanceEnabled) {
                File instanceDir = resolveInstanceDir(id);
                File gameDir = instanceDir == null ? null : new File(instanceDir, ".minecraft");
                if (gameDir != null && gameDir.isDirectory()) instanceAssets.restoreAutomaticPerformanceProfile(gameDir);
            }
            writeAtomic(new File(new File(instancesDir, id), "instance.json"), ref.item.toString(2).getBytes(StandardCharsets.UTF_8));
            saveInstances(ref.item, id, false);
            dispatchState();
            String message = autoPerformanceEnabled
                    ? "Preferensi grafis disimpan. AXIS memilih profil Low/Balanced/High/Thermal Safe dari RAM, CPU, suhu dan refresh rate saat launch, lalu menerapkannya sebelum client/world dimuat. Ini optimasi pra-muat, bukan FPS controller live."
                    : "Preferensi grafis disimpan. Auto performance dimatikan; opsi grafis asli dipulihkan tanpa menghapus pengaturan Minecraft lain. FPS cap manual belum mengendalikan render loop Minecraft.";
            return success(message, ref.item);
        } catch (NumberFormatException exception) {
            return error("FPS cap dan render scale harus berupa angka yang valid.");
        } catch (Exception exception) {
            return error("Gagal menyimpan profil grafis: " + safeMessage(exception));
        }
    }

    void importOptiFine(Uri uri, String instanceId) {
        io.execute(() -> {
            String result = importOptiFineNow(uri, instanceId);
            callback.onResult("library", parseResultObject(result));
            dispatchState();
        });
    }

    private JSONObject parseResultObject(String raw) {
        try { return new JSONObject(raw); }
        catch (Exception e) { JSONObject out = new JSONObject(); try { out.put("ok", false).put("message", "Hasil operasi tidak valid."); } catch (JSONException ignored) { } return out; }
    }

    private String importOptiFineNow(Uri uri, String instanceId) {
        InstanceRef ref = findInstance(instanceId, getInstances());
        if (!ref.isValid) return error("Instance tujuan tidak ditemukan.");
        File instanceDir = new File(instancesDir, instanceId);
        File pendingDir = new File(instanceDir, "pending-installers");
        if (!pendingDir.exists() && !pendingDir.mkdirs()) return error("Folder installer tidak dapat dibuat.");
        File temp = new File(pendingDir, "optifine-import.part");
        File destination = new File(pendingDir, "OptiFine-installer.jar");
        try (InputStream in = context.getContentResolver().openInputStream(uri); FileOutputStream out = new FileOutputStream(temp)) {
            if (in == null) throw new IllegalStateException("File tidak dapat dibuka.");
            copyLimited(in, out, 80L * 1024L * 1024L);
            out.getFD().sync();
        } catch (Exception e) { temp.delete(); return error("Gagal membaca OptiFine JAR: " + safeMessage(e)); }
        try (ZipFile zip = new ZipFile(temp)) {
            boolean found = zip.getEntry("optifine/Installer.class") != null || zip.getEntry("net/optifine/installer/Installer.class") != null;
            if (!found) throw new IllegalStateException("JAR tidak dikenali sebagai OptiFine installer.");
            Files.move(temp.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING);
            ref.item.put("librarySource", "optifine");
            ref.item.put("libraryStatus", "OPTIFINE_INSTALLER_IMPORTED");
            ref.item.put("libraryMessage", "OptiFine installer diimpor; eksekusi membutuhkan JVM host dan versi Minecraft yang cocok.");
            writeAtomic(new File(instanceDir, "instance.json"), ref.item.toString(2).getBytes(StandardCharsets.UTF_8));
            saveInstances(ref.item, instanceId, false);
            dispatchState();
            return success("OptiFine installer berhasil diperiksa dan disimpan. Belum dijalankan karena JVM host belum tersedia.", ref.item);
        } catch (Exception e) { temp.delete(); return error("OptiFine import gagal: " + safeMessage(e)); }
    }

    void importCurseForgePack(Uri uri, String instanceId) {
        io.execute(() -> {
            String result = importCurseForgePackNow(uri, instanceId);
            callback.onResult("library", parseResultObject(result));
            dispatchState();
        });
    }

    private String importCurseForgePackNow(Uri uri, String instanceId) {
        InstanceRef ref = findInstance(instanceId, getInstances());
        if (!ref.isValid) return error("Instance tujuan tidak ditemukan.");
        File instanceDir = new File(instancesDir, instanceId);
        File staging = new File(instanceDir, "curseforge-staging");
        deleteRecursively(staging);
        if (!staging.mkdirs()) return error("Folder staging tidak dapat dibuat.");
        long total = 0;
        int count = 0;
        try (InputStream raw = context.getContentResolver().openInputStream(uri)) {
            if (raw == null) throw new IllegalStateException("File ZIP tidak dapat dibuka.");
            try (ZipInputStream zip = new ZipInputStream(new BufferedInputStream(raw))) {
                ZipEntry entry;
                byte[] buffer = new byte[32768];
                while ((entry = zip.getNextEntry()) != null) {
                    if (++count > 5000) throw new IllegalStateException("Arsip terlalu banyak file.");
                    String name = entry.getName().replace('\\', '/');
                    if (name.startsWith("/") || name.contains("../") || name.equals("..") || name.contains(":") || name.indexOf('\0') >= 0) throw new SecurityException("Arsip berisi path tidak aman.");
                    File out = new File(staging, name);
                    String canonicalRoot = staging.getCanonicalPath() + File.separator;
                    if (!out.getCanonicalPath().startsWith(canonicalRoot)) throw new SecurityException("Path ZIP keluar dari folder staging.");
                    if (entry.isDirectory()) { out.mkdirs(); continue; }
                    File parent = out.getParentFile();
                    if (parent != null && !parent.exists() && !parent.mkdirs()) throw new IllegalStateException("Folder override tidak dapat dibuat.");
                    try (FileOutputStream file = new FileOutputStream(out)) {
                        int read;
                        while ((read = zip.read(buffer)) != -1) {
                            total += read;
                            if (total > 350L * 1024L * 1024L) throw new IllegalStateException("Arsip modpack melewati batas ekstraksi 350 MB.");
                            file.write(buffer, 0, read);
                        }
                    }
                }
            }
            File manifestFile = new File(staging, "manifest.json");
            if (!manifestFile.isFile() || manifestFile.length() > 2L * 1024L * 1024L) throw new IllegalStateException("manifest.json tidak ditemukan atau ukurannya tidak valid.");
            byte[] manifestBytes = Files.readAllBytes(manifestFile.toPath());
            JSONObject manifest = new JSONObject(new String(manifestBytes, StandardCharsets.UTF_8));
            if (!"minecraftModpack".equalsIgnoreCase(manifest.optString("manifestType"))) throw new IllegalStateException("File bukan CurseForge Minecraft modpack manifest.");
            JSONArray files = manifest.optJSONArray("files");
            if (files == null) throw new IllegalStateException("Daftar file pada manifest tidak valid.");
            String overrides = manifest.optString("overrides", "overrides");
            if (overrides.startsWith("/") || overrides.contains("..") || overrides.contains(":") || overrides.contains("\\")) throw new SecurityException("Nama folder overrides tidak valid.");
            File overrideDir = new File(staging, overrides);
            if (overrideDir.isDirectory()) copyDirectoryContents(overrideDir, instanceDir);
            File cfDir = new File(instanceDir, "curseforge");
            if (!cfDir.exists() && !cfDir.mkdirs()) throw new IllegalStateException("Folder manifest modpack tidak dapat dibuat.");
            writeAtomic(new File(cfDir, "manifest.json"), manifestBytes);
            JSONObject minecraft = manifest.optJSONObject("minecraft");
            if (minecraft != null) {
                String packVersion = minecraft.optString("version", "");
                if (!packVersion.isEmpty() && !packVersion.matches("[0-9]+\\.[0-9]+(?:\\.[0-9]+)?")) throw new IllegalStateException("Versi Minecraft di manifest tidak valid.");
                if (!packVersion.isEmpty()) ref.item.put("version", packVersion);
            }
            JSONArray loaders = minecraft == null ? null : minecraft.optJSONArray("modLoaders");
            String detected = "vanilla";
            if (loaders != null && loaders.length() > 0) {
                String id = loaders.optJSONObject(0) == null ? "" : loaders.optJSONObject(0).optString("id", "").toLowerCase(Locale.ROOT);
                if (id.contains("fabric")) detected = "fabric";
                else if (id.contains("neoforge")) detected = "neoforge";
                else if (id.contains("forge")) detected = "forge";
            }
            ref.item.put("loader", detected);
            ref.item.put("librarySource", "curseforge");
            ref.item.put("curseforgeFilesPending", files.length());
            ref.item.put("libraryStatus", "CURSEFORGE_MANIFEST_IMPORTED");
            ref.item.put("libraryMessage", "Manifest + overrides diimpor; unduhan modpack membutuhkan CurseForge API dan dependency yang belum tersedia.");
            ref.item.put("name", cleanLabel(manifest.optString("name", ref.item.optString("name")), 32));
            writeAtomic(new File(instanceDir, "instance.json"), ref.item.toString(2).getBytes(StandardCharsets.UTF_8));
            saveInstances(ref.item, instanceId, false);
            deleteRecursively(staging);
            dispatchState();
            return success("CurseForge manifest dan overrides berhasil diimpor. " + files.length() + " file dependency masih menunggu API CurseForge; modpack belum runnable.", ref.item);
        } catch (Exception e) {
            deleteRecursively(staging);
            log("CurseForge pack import failed: " + safeMessage(e));
            return error("CurseForge import gagal: " + safeMessage(e));
        }
    }

    private void copyDirectoryContents(File source, File target) throws Exception {
        File[] children = source.listFiles();
        if (children == null) return;
        for (File child : children) {
            File dest = new File(target, child.getName());
            if (child.isDirectory()) {
                if (!dest.exists() && !dest.mkdirs()) throw new IllegalStateException("Tidak bisa membuat folder " + dest.getName());
                copyDirectoryContents(child, dest);
            } else {
                File parent = dest.getParentFile();
                if (parent != null && !parent.exists() && !parent.mkdirs()) throw new IllegalStateException("Tidak bisa membuat folder tujuan.");
                try (InputStream in = new FileInputStream(child); FileOutputStream out = new FileOutputStream(dest)) {
                    byte[] b = new byte[32768]; int r;
                    while ((r = in.read(b)) != -1) out.write(b, 0, r);
                    out.getFD().sync();
                }
            }
        }
    }

    private void downloadLimited(String address, File destination, long limit) throws Exception {
        URL url = new URL(address);
        if (!"https".equalsIgnoreCase(url.getProtocol())) throw new SecurityException("Installer harus diunduh melalui HTTPS.");
        HttpURLConnection connection = (HttpURLConnection) url.openConnection();
        connection.setConnectTimeout(20000);
        connection.setReadTimeout(45000);
        connection.setRequestProperty("User-Agent", "IMZYY-AXIS-LAUNCHER/1.5.0");
        try {
            int code = connection.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK) throw new IllegalStateException("Server installer merespons HTTP " + code);
            if (connection.getContentLengthLong() > limit) throw new IllegalStateException("Installer melewati batas ukuran.");
            File partial = new File(destination.getParentFile(), destination.getName() + ".part");
            try (InputStream in = new BufferedInputStream(connection.getInputStream()); FileOutputStream out = new FileOutputStream(partial)) {
                copyLimited(in, out, limit);
                out.getFD().sync();
            }
            try (ZipFile zip = new ZipFile(partial)) { if (zip.size() == 0) throw new IllegalStateException("Installer JAR kosong atau rusak."); }
            Files.move(partial.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } finally { connection.disconnect(); }
    }

    private long copyLimited(InputStream in, FileOutputStream out, long limit) throws Exception {
        byte[] buffer = new byte[32768];
        long total = 0;
        int read;
        while ((read = in.read(buffer)) != -1) {
            total += read;
            if (total > limit) throw new IllegalStateException("File melewati batas ukuran yang diizinkan.");
            out.write(buffer, 0, read);
        }
        return total;
    }

    String selectInstance(String id) {
        if (!findInstance(id, getInstances()).isValid) return error("Instance tidak ditemukan.");
        prefs.edit().putString(KEY_ACTIVE, id).apply();
        return success("Instance aktif diperbarui.", findInstance(id, getInstances()).item);
    }

    String renameInstance(String id, String name) {
        InstanceRef ref = findInstance(id, getInstances());
        if (!ref.isValid) return error("Instance tidak ditemukan.");
        String clean = cleanLabel(name, 32);
        if (clean.isEmpty()) return error("Nama instance tidak boleh kosong.");
        try {
            ref.item.put("name", clean);
            File dir = new File(instancesDir, id);
            writeAtomic(new File(dir, "instance.json"), ref.item.toString(2).getBytes(StandardCharsets.UTF_8));
            saveInstances(ref.item, id, false);
            return success("Nama instance diperbarui.", ref.item);
        } catch (Exception e) {
            return error("Gagal mengubah nama: " + safeMessage(e));
        }
    }

    String cloneInstance(String id, String requestedName) {
        InstanceRef ref = findInstance(id, getInstances());
        if (!ref.isValid) return error("Instance sumber tidak ditemukan.");
        String name = cleanLabel(requestedName, 32);
        if (name.isEmpty()) name = cleanLabel(ref.item.optString("name", "Instance") + " Copy", 32);
        String newId = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        File staging = new File(instancesDir, ".clone-" + UUID.randomUUID().toString().replace("-", ""));
        File destination = new File(instancesDir, newId);
        try {
            instanceBackups.copyInstance(new File(instancesDir, id), staging);
            JSONObject cloned = new JSONObject(readText(new File(staging, "instance.json")));
            cloned.put("id", newId);
            cloned.put("name", name);
            cloned.put("created", System.currentTimeMillis());
            cloned.put("clonedFrom", id);
            cloned.put("status", "Cloned local instance");
            writeAtomic(new File(staging, "instance.json"), cloned.toString(2).getBytes(StandardCharsets.UTF_8));
            if (!staging.renameTo(destination)) throw new IllegalStateException("Folder clone gagal dipindahkan ke lokasi final.");
            JSONArray items = getInstances();
            items.put(cloned);
            prefs.edit().putString(KEY_INSTANCES, items.toString()).putString(KEY_ACTIVE, newId).apply();
            log("Cloned instance " + id + " into " + newId);
            return success("Instance berhasil digandakan. File dan konfigurasi dipisahkan dari sumber.", cloned);
        } catch (Exception e) {
            deleteRecursively(staging);
            deleteRecursively(destination);
            return error("Gagal menggandakan instance: " + safeMessage(e));
        }
    }

    void exportInstanceBackup(String instanceId, Uri destination) {
        io.execute(() -> {
            JSONObject result;
            try {
                InstanceRef ref = findInstance(instanceId, getInstances());
                if (!ref.isValid) throw new IllegalArgumentException("Instance yang akan di-backup tidak ditemukan.");
                result = instanceBackups.exportBackup(new File(instancesDir, instanceId), destination);
                result.put("instanceId", instanceId);
                result.put("instanceName", ref.item.optString("name", "Instance"));
                log("Exported instance backup " + instanceId);
            } catch (Exception e) {
                result = message("Backup gagal: " + safeMessage(e));
                try { result.put("ok", false); } catch (JSONException ignored) { }
                log("Instance backup export failed: " + safeMessage(e));
            }
            callback.onResult("instanceBackup", result);
        });
    }

    void importInstanceBackup(Uri source) {
        io.execute(() -> {
            File staging = new File(instancesDir, ".import-backup-" + UUID.randomUUID().toString().replace("-", ""));
            File destination = null;
            JSONObject result;
            try {
                JSONObject imported = instanceBackups.importBackup(source, staging);
                String newId = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
                String originalName = cleanLabel(imported.optString("name", "Imported instance"), 32);
                imported.put("id", newId);
                imported.put("name", cleanLabel(originalName + " Import", 32));
                imported.put("created", System.currentTimeMillis());
                imported.put("importedAt", System.currentTimeMillis());
                imported.put("status", "Restored from AXIS backup");
                writeAtomic(new File(staging, "instance.json"), imported.toString(2).getBytes(StandardCharsets.UTF_8));
                destination = new File(instancesDir, newId);
                if (!staging.renameTo(destination)) throw new IllegalStateException("Folder backup tervalidasi tetapi gagal dipindahkan.");
                JSONArray items = getInstances();
                items.put(imported);
                prefs.edit().putString(KEY_INSTANCES, items.toString()).putString(KEY_ACTIVE, newId).apply();
                result = message("Backup berhasil dipulihkan sebagai instance baru: " + imported.optString("name") + ".");
                result.put("ok", true).put("instance", imported);
                log("Imported instance backup into " + newId);
            } catch (Exception e) {
                deleteRecursively(staging);
                if (destination != null) deleteRecursively(destination);
                result = message("Import backup gagal: " + safeMessage(e));
                try { result.put("ok", false); } catch (JSONException ignored) { }
                log("Instance backup import failed: " + safeMessage(e));
            }
            callback.onResult("instanceBackup", result);
            dispatchState();
        });
    }

    String saveInstanceLaunchOptions(String id, String minRamText, String maxRamText, String jvmArgs) {
        InstanceRef ref = findInstance(id, getInstances());
        if (!ref.isValid) return error("Instance tidak ditemukan.");
        try {
            int minRam = Integer.parseInt(cleanLabel(minRamText, 8));
            int maxRam = Integer.parseInt(cleanLabel(maxRamText, 8));
            ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
            ActivityManager.MemoryInfo memory = new ActivityManager.MemoryInfo();
            if (am != null) am.getMemoryInfo(memory);
            long totalMb = memory.totalMem > 0 ? memory.totalMem / (1024L * 1024L) : 2048L;
            int safeMax = (int) Math.max(512L, Math.min(32768L, (long) (totalMb * 0.75d)));
            if (minRam < 256 || minRam > 8192 || maxRam < 512 || maxRam > safeMax || minRam > maxRam) {
                return error("RAM tidak valid. Minimum 256 MB; maksimum perangkat untuk launcher ini sekitar " + safeMax + " MB.");
            }
            String args = jvmArgs == null ? "" : jvmArgs.trim();
            if (args.length() > 512 || args.indexOf('\n') >= 0 || args.indexOf('\r') >= 0 || args.indexOf('\0') >= 0) {
                return error("JVM arguments terlalu panjang atau berisi karakter baris yang tidak didukung.");
            }
            String lower = args.toLowerCase(Locale.ROOT);
            if (lower.contains("-javaagent") || lower.contains("-agentlib") || lower.contains("-agentpath") || lower.contains("-xbootclasspath")) {
                return error("Opsi agent dan boot-classpath ditolak untuk keamanan profil launcher.");
            }
            ref.item.put("minRamMb", minRam);
            ref.item.put("maxRamMb", maxRam);
            ref.item.put("jvmArgs", args);
            ref.item.put("launchOptionsStatus", "SAVED_NOT_APPLIED_JVM_HOST_PENDING");
            writeAtomic(new File(new File(instancesDir, id), "instance.json"), ref.item.toString(2).getBytes(StandardCharsets.UTF_8));
            saveInstances(ref.item, id, false);
            dispatchState();
            return success("Profil RAM dan JVM disimpan per instance. Pengaturan akan diterapkan setelah JVM host tersedia.", ref.item);
        } catch (NumberFormatException e) {
            return error("RAM harus berupa angka dalam MB.");
        } catch (Exception e) {
            return error("Gagal menyimpan profil launch: " + safeMessage(e));
        }
    }

    String deleteInstance(String id) {
        InstanceRef ref = findInstance(id, getInstances());
        if (!ref.isValid || !isSafeId(id)) return error("Instance tidak ditemukan.");
        File dir = new File(instancesDir, id);
        if (!deleteRecursively(dir)) return error("Sebagian file instance tidak bisa dihapus.");
        JSONArray current = getInstances();
        JSONArray updated = new JSONArray();
        for (int i = 0; i < current.length(); i++) {
            JSONObject item = current.optJSONObject(i);
            if (item != null && !id.equals(item.optString("id"))) updated.put(item);
        }
        SharedPreferences.Editor editor = prefs.edit().putString(KEY_INSTANCES, updated.toString());
        if (id.equals(prefs.getString(KEY_ACTIVE, ""))) editor.putString(KEY_ACTIVE, updated.length() > 0 ? updated.optJSONObject(0).optString("id", "") : "");
        editor.apply();
        log("Deleted instance " + id);
        return success("Instance dan file lokalnya dihapus.", null);
    }

    private void saveInstances(JSONObject replacement, String id, boolean remove) throws JSONException {
        JSONArray old = getInstances();
        JSONArray next = new JSONArray();
        boolean inserted = false;
        for (int i = 0; i < old.length(); i++) {
            JSONObject item = old.optJSONObject(i);
            if (item == null) continue;
            if (id.equals(item.optString("id"))) {
                if (!remove) next.put(replacement);
                inserted = true;
            } else next.put(item);
        }
        if (!inserted && !remove) next.put(replacement);
        prefs.edit().putString(KEY_INSTANCES, next.toString()).apply();
    }

    private static final class InstanceRef {
        final boolean isValid;
        final JSONObject item;
        InstanceRef(boolean valid, JSONObject value) { isValid = valid; item = value; }
    }

    private InstanceRef findInstance(String id, JSONArray items) {
        for (int i = 0; i < items.length(); i++) {
            JSONObject item = items.optJSONObject(i);
            if (item != null && id.equals(item.optString("id")) && isSafeId(id)) return new InstanceRef(true, item);
        }
        return new InstanceRef(false, null);
    }

    void searchMods(String query, String gameVersion, String loader) {
        io.execute(() -> {
            try {
                String q = cleanLabel(query, 100);
                if (q.isEmpty()) {
                    callback.onResult("mods", new JSONObject().put("results", new JSONArray()).put("query", ""));
                    return;
                }
                String url = "https://api.modrinth.com/v2/search?query=" + URLEncoder.encode(q, "UTF-8") + "&limit=12&facets=%5B%5B%22project_type%3Amod%22%5D%5D";
                JSONObject response = new JSONObject(httpGet(url, 25_000));
                JSONArray hits = response.optJSONArray("hits");
                JSONArray results = new JSONArray();
                String safeLoader = normalizeLoader(loader);
                String safeGameVersion = cleanLabel(gameVersion, 32);
                if (hits != null) {
                    int limit = Math.min(hits.length(), 12);
                    for (int i = 0; i < limit; i++) {
                        JSONObject hit = hits.optJSONObject(i);
                        if (hit == null) continue;
                        JSONObject item = new JSONObject();
                        item.put("projectId", hit.optString("project_id"));
                        item.put("slug", hit.optString("slug"));
                        item.put("title", hit.optString("title", "Untitled mod"));
                        item.put("description", hit.optString("description", ""));
                        item.put("iconUrl", hit.optString("icon_url", ""));
                        item.put("downloads", hit.optLong("downloads", 0));
                        item.put("categories", hit.optJSONArray("categories") == null ? new JSONArray() : hit.optJSONArray("categories"));
                        String versionsUrl = "https://api.modrinth.com/v2/project/" + URLEncoder.encode(hit.optString("project_id"), "UTF-8") + "/version?loaders=" + URLEncoder.encode("[\"" + safeLoader + "\"]", "UTF-8");
                        if (!safeGameVersion.isEmpty()) versionsUrl += "&game_versions=" + URLEncoder.encode("[\"" + safeGameVersion + "\"]", "UTF-8");
                        try {
                            JSONArray projectVersions = new JSONArray(httpGet(versionsUrl, 12_000));
                            for (int versionIndex = 0; versionIndex < projectVersions.length(); versionIndex++) {
                                JSONObject candidate = projectVersions.optJSONObject(versionIndex);
                                if (candidate == null || !"release".equalsIgnoreCase(candidate.optString("version_type", ""))) continue;
                                item.put("latestVersionId", candidate.optString("id", ""));
                                item.put("latestVersion", candidate.optString("version_number", ""));
                                item.put("gameVersions", candidate.optJSONArray("game_versions") == null ? new JSONArray() : candidate.optJSONArray("game_versions"));
                                break;
                            }
                        } catch (Exception ignored) {
                            item.put("latestVersionId", "");
                        }
                        results.put(item);
                    }
                }
                JSONObject payload = new JSONObject();
                payload.put("query", q);
                payload.put("loader", safeLoader);
                payload.put("gameVersion", safeGameVersion);
                payload.put("results", results);
                log("Modrinth search completed for: " + q);
                callback.onResult("mods", payload);
            } catch (Exception e) {
                callback.onResult("notice", message("Pencarian Modrinth gagal: " + safeMessage(e)));
            }
        });
    }

    void installMod(String versionId, String instanceId) {
        io.execute(() -> {
            File staging = null;
            ArrayList<File> committed = new ArrayList<>();
            try {
                InstanceRef ref = findInstance(instanceId, getInstances());
                if (!ref.isValid) throw new IllegalArgumentException("Pilih instance yang valid terlebih dahulu.");
                String loader = cleanLabel(ref.item.optString("loader", "vanilla"), 16).toLowerCase(Locale.ROOT);
                if (loader.equals("vanilla")) throw new IllegalStateException("Instance ini masih Vanilla. Siapkan Fabric, Forge, NeoForge, atau Quilt sebelum memasang mod.");
                File instanceDir = new File(instancesDir, instanceId);
                File modsDir = new File(instanceDir, "mods");
                if (!modsDir.exists() && !modsDir.mkdirs()) throw new IllegalStateException("Folder mods tidak dapat dibuat.");
                staging = new File(instanceDir, ".axis-modrinth-stage-" + UUID.randomUUID());
                if (!staging.mkdirs()) throw new IllegalStateException("Folder staging mod tidak dapat dibuat.");

                JSONArray stagedNames = new JSONArray();
                Set<String> visited = new HashSet<>();
                installModVersionRecursive(cleanLabel(versionId, 80), ref.item.optString("version", ""), loader, staging, visited, stagedNames, 0);

                JSONArray installed;
                try {
                    installed = commitStagedMods(staging, stagedNames, modsDir, committed);
                } catch (Exception commitError) {
                    for (File file : committed) file.delete();
                    throw new IllegalStateException("Pemasangan dibatalkan; file yang sempat dipindahkan sudah dibersihkan. " + safeMessage(commitError), commitError);
                }

                JSONObject payload = new JSONObject();
                payload.put("ok", true);
                payload.put("count", installed.length());
                payload.put("files", installed);
                payload.put("message", installed.length() + " file mod/dependency baru berhasil dipasang dan checksum diverifikasi di folder mods/. File yang sudah ada (hash atau ID mod sama) dilewati agar tidak terjadi mod ganda.");
                callback.onResult("modInstall", payload);
                callback.onResult("instanceAssets", getInstanceAssets(instanceId));
                autoInstallModMenu(instanceId, instanceDir, ref.item.optString("version", ""), loader);
            } catch (Exception e) {
                JSONObject payload = new JSONObject();
                try { payload.put("ok", false).put("message", safeMessage(e)); } catch (JSONException ignored) { }
                callback.onResult("modInstall", payload);
                log("Mod install failed: " + safeMessage(e));
            } finally {
                if (staging != null) deleteRecursively(staging);
            }
        });
    }

    /** Reads the Fabric mod id ("id" in fabric.mod.json) of a JAR, or "" for non-Fabric/unreadable files. */
    private String fabricModId(File jar) {
        try (ZipFile zip = new ZipFile(jar)) {
            ZipEntry entry = zip.getEntry("fabric.mod.json");
            if (entry == null || entry.isDirectory() || entry.getSize() > 1024L * 1024L) return "";
            try (InputStream in = zip.getInputStream(entry)) {
                java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
                byte[] buffer = new byte[8192];
                int read;
                while ((read = in.read(buffer)) != -1) {
                    if (out.size() + read > 1024 * 1024) return "";
                    out.write(buffer, 0, read);
                }
                String text = new String(out.toByteArray(), StandardCharsets.UTF_8);
                if (text.startsWith("﻿")) text = text.substring(1);
                return new JSONObject(text).optString("id", "");
            }
        } catch (Exception ignored) {
            return "";
        }
    }

    private Set<String> installedFabricModIds(File modsDir) {
        Set<String> ids = new HashSet<>();
        File[] jars = modsDir.listFiles();
        if (jars == null) return ids;
        for (File jar : jars) {
            if (!jar.isFile() || !jar.getName().toLowerCase(Locale.ROOT).endsWith(".jar")) continue;
            String id = fabricModId(jar);
            if (!id.isEmpty()) ids.add(id);
        }
        return ids;
    }

    /**
     * Moves verified staged mod JARs into mods/. Skips a file when an identical file (SHA-1) is already
     * present or when a Fabric mod with the same mod id is already installed: two JARs with one id make
     * Fabric Loader refuse to start the game ("duplicate mod"), which is what a shared dependency such as
     * Fabric API would cause when it is pulled in again by a second mod.
     */
    private JSONArray commitStagedMods(File staging, JSONArray stagedNames, File modsDir, ArrayList<File> committed) throws Exception {
        JSONArray installed = new JSONArray();
        Set<String> presentIds = installedFabricModIds(modsDir);
        for (int i = 0; i < stagedNames.length(); i++) {
            String stagedName = stagedNames.optString(i, "");
            File stagedFile = new File(staging, stagedName);
            if (!stagedFile.isFile()) throw new IllegalStateException("File mod staging hilang: " + stagedName);
            String hash = digest(stagedFile, "SHA-1");
            boolean duplicate = false;
            File[] existingFiles = modsDir.listFiles();
            if (existingFiles != null) {
                for (File existing : existingFiles) {
                    if (!existing.isFile() || !existing.getName().toLowerCase(Locale.ROOT).endsWith(".jar") || existing.length() != stagedFile.length()) continue;
                    if (hash.equalsIgnoreCase(digest(existing, "SHA-1"))) { duplicate = true; break; }
                }
            }
            if (duplicate) continue;
            String stagedId = fabricModId(stagedFile);
            if (!stagedId.isEmpty() && !presentIds.add(stagedId)) {
                log("Skipped " + stagedName + ": mod id '" + stagedId + "' already installed");
                continue;
            }
            String targetName = sanitizeFileName(stagedName);
            File destination = new File(modsDir, targetName);
            if (destination.exists()) {
                int dot = targetName.lastIndexOf('.');
                String base = dot > 0 ? targetName.substring(0, dot) : targetName;
                String ext = dot > 0 ? targetName.substring(dot) : ".jar";
                int suffix = 2;
                while (new File(modsDir, base + "-" + suffix + ext).exists()) suffix++;
                destination = new File(modsDir, base + "-" + suffix + ext);
            }
            try {
                Files.move(stagedFile.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (java.nio.file.AtomicMoveNotSupportedException e) {
                Files.move(stagedFile.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
            committed.add(destination);
            installed.put(destination.getName());
        }
        return installed;
    }

    /**
     * Fabric has no built-in "Mods" screen. When a Fabric instance has mods but no Mod Menu, the official
     * Modrinth release of Mod Menu (plus its required dependencies, deduplicated by mod id) is installed so
     * the Mods button appears in the game. Forge and NeoForge already ship their own Mods menu. Best effort:
     * it never fails the user's own install/import, and is skipped silently when offline.
     */
    private void autoInstallModMenu(String instanceId, File instanceDir, String gameVersion, String loader) {
        File staging = null;
        ArrayList<File> committed = new ArrayList<>();
        try {
            if (!"fabric".equalsIgnoreCase(loader) || gameVersion == null || gameVersion.isEmpty()) return;
            File modsDir = new File(instanceDir, "mods");
            File[] jars = modsDir.listFiles((dir, name) -> name.toLowerCase(Locale.ROOT).endsWith(".jar"));
            if (jars == null || jars.length == 0) return;
            if (installedFabricModIds(modsDir).contains("modmenu")) return;
            String versionsUrl = "https://api.modrinth.com/v2/project/modmenu/version?loaders="
                    + URLEncoder.encode("[\"fabric\"]", "UTF-8") + "&game_versions="
                    + URLEncoder.encode("[\"" + gameVersion + "\"]", "UTF-8");
            JSONArray candidates = new JSONArray(httpGet(versionsUrl, 20000));
            String versionId = "";
            for (int i = 0; i < candidates.length(); i++) {
                JSONObject candidate = candidates.optJSONObject(i);
                if (candidate != null && "release".equalsIgnoreCase(candidate.optString("version_type", ""))) {
                    versionId = candidate.optString("id", "");
                    break;
                }
            }
            if (versionId.isEmpty()) {
                log("Mod Menu: no stable release for Minecraft " + gameVersion);
                return;
            }
            staging = new File(instanceDir, ".axis-modmenu-stage-" + UUID.randomUUID());
            if (!staging.mkdirs()) return;
            JSONArray stagedNames = new JSONArray();
            installModVersionRecursive(versionId, gameVersion, "fabric", staging, new HashSet<>(), stagedNames, 0);
            JSONArray installed = commitStagedMods(staging, stagedNames, modsDir, committed);
            if (installed.length() > 0) {
                log("Auto-installed Mod Menu for instance " + instanceId + ": " + installed);
                callback.onResult("notice", message("Mod Menu dipasang otomatis (" + installed.length() + " file) supaya menu Mods muncul di dalam game Fabric."));
                callback.onResult("instanceAssets", getInstanceAssets(instanceId));
            }
        } catch (Exception e) {
            for (File file : committed) file.delete();
            log("Mod Menu auto-install skipped: " + safeMessage(e));
        } finally {
            if (staging != null) deleteRecursively(staging);
        }
    }

    private static final long MOD_MENU_RECHECK_MS = 6L * 60L * 60L * 1000L;

    /**
     * Safety net for Fabric instances whose mods were added before Mod Menu was installed automatically, or
     * while the device was offline: if the instance has mods but no Mod Menu, try once more right before the
     * game starts so the Mods button is in the game. Rechecks at most every six hours (an offline attempt must
     * not slow down every launch) and never blocks or fails the launch.
     */
    private void ensureModMenuBeforeLaunch(String instanceId, File instanceDir, String gameVersion, String loader) {
        try {
            if (!"fabric".equalsIgnoreCase(loader)) return;
            File modsDir = new File(instanceDir, "mods");
            File[] jars = modsDir.listFiles((dir, name) -> name.toLowerCase(Locale.ROOT).endsWith(".jar"));
            if (jars == null || jars.length == 0) return;
            if (installedFabricModIds(modsDir).contains("modmenu")) return;
            File marker = new File(instanceDir, ".axis-modmenu-check");
            long now = System.currentTimeMillis();
            if (marker.isFile() && now - marker.lastModified() >= 0 && now - marker.lastModified() < MOD_MENU_RECHECK_MS) return;
            Files.write(marker.toPath(), Long.toString(now).getBytes(StandardCharsets.UTF_8));
            autoInstallModMenu(instanceId, instanceDir, gameVersion, loader);
        } catch (Exception e) {
            log("Mod Menu pre-launch check skipped: " + safeMessage(e));
        }
    }

    private void installModVersionRecursive(String versionId, String gameVersion, String loader, File modsDir,
                                            Set<String> visited, JSONArray installed, int depth) throws Exception {
        if (depth > 12 || visited.size() > 40) throw new IllegalStateException("Dependency modpack terlalu dalam/banyak; pemasangan dihentikan agar tidak terjadi loop.");
        String safeVersionId = cleanLabel(versionId, 80);
        if (safeVersionId.isEmpty() || visited.contains(safeVersionId)) return;
        visited.add(safeVersionId);
        JSONObject version = new JSONObject(httpGet("https://api.modrinth.com/v2/version/" + URLEncoder.encode(safeVersionId, "UTF-8"), 25000));
        if (!"release".equalsIgnoreCase(version.optString("version_type", ""))) throw new IllegalStateException("Hanya versi mod bertipe Release yang diizinkan pada pemasangan stabil.");
        JSONArray gameVersions = version.optJSONArray("game_versions");
        boolean gameCompatible = false;
        if (gameVersions != null) for (int i = 0; i < gameVersions.length(); i++) if (gameVersion.equals(gameVersions.optString(i))) gameCompatible = true;
        if (!gameCompatible) throw new IllegalStateException("Versi mod " + safeVersionId + " tidak cocok dengan Minecraft " + gameVersion + ".");
        JSONArray loaders = version.optJSONArray("loaders");
        boolean loaderCompatible = false;
        if (loaders != null) for (int i = 0; i < loaders.length(); i++) if (loader.equalsIgnoreCase(loaders.optString(i))) loaderCompatible = true;
        if (!loaderCompatible) throw new IllegalStateException("Mod " + safeVersionId + " tidak menyediakan build untuk loader " + loader + ".");

        JSONArray dependencies = version.optJSONArray("dependencies");
        if (dependencies != null) {
            for (int i = 0; i < dependencies.length(); i++) {
                JSONObject dep = dependencies.optJSONObject(i);
                if (dep == null || !"required".equalsIgnoreCase(dep.optString("dependency_type", ""))) continue;
                String depVersion = dep.optString("version_id", "");
                if (depVersion.isEmpty()) {
                    String projectId = dep.optString("project_id", "");
                    if (projectId.isEmpty()) throw new IllegalStateException("Dependency wajib tidak memiliki project/version ID.");
                    String versionsUrl = "https://api.modrinth.com/v2/project/" + URLEncoder.encode(projectId, "UTF-8")
                            + "/version?loaders=" + URLEncoder.encode("[\"" + loader + "\"]", "UTF-8")
                            + "&game_versions=" + URLEncoder.encode("[\"" + gameVersion + "\"]", "UTF-8");
                    JSONArray candidates = new JSONArray(httpGet(versionsUrl, 20000));
                    for (int j = 0; j < candidates.length(); j++) {
                        JSONObject candidate = candidates.optJSONObject(j);
                        if (candidate != null && "release".equalsIgnoreCase(candidate.optString("version_type", ""))) { depVersion = candidate.optString("id", ""); break; }
                    }
                }
                if (depVersion.isEmpty()) throw new IllegalStateException("Tidak ditemukan rilis stabil untuk dependency " + dep.optString("project_id", "wajib") + ".");
                installModVersionRecursive(depVersion, gameVersion, loader, modsDir, visited, installed, depth + 1);
            }
        }

        JSONArray files = version.optJSONArray("files");
        JSONObject chosen = null;
        if (files != null) for (int i = 0; i < files.length(); i++) {
            JSONObject candidate = files.optJSONObject(i);
            if (candidate == null) continue;
            if (chosen == null) chosen = candidate;
            if (candidate.optBoolean("primary", false)) { chosen = candidate; break; }
        }
        if (chosen == null) throw new IllegalStateException("Modrinth tidak menyediakan file unduhan untuk " + safeVersionId + ".");
        String address = chosen.optString("url", "");
        URL parsed = new URL(address);
        String host = parsed.getHost().toLowerCase(Locale.ROOT);
        if (!"https".equalsIgnoreCase(parsed.getProtocol()) || !(host.equals("modrinth.com") || host.endsWith(".modrinth.com"))) throw new SecurityException("Host unduhan mod bukan domain HTTPS Modrinth yang diizinkan.");
        long expectedSize = chosen.optLong("size", -1L);
        if (expectedSize < 0 || expectedSize > MAX_MOD_BYTES) throw new IllegalStateException("Ukuran file mod tidak valid atau melewati batas 250 MB.");
        String filename = sanitizeFileName(chosen.optString("filename", "mod.jar"));
        if (!filename.toLowerCase(Locale.ROOT).endsWith(".jar")) throw new IllegalStateException("File utama Modrinth bukan JAR mod.");
        File destination = new File(modsDir, filename);
        if (destination.exists()) {
            JSONObject hashes = chosen.optJSONObject("hashes");
            String existingSha1 = hashes == null ? "" : hashes.optString("sha1", "");
            if (!existingSha1.isEmpty() && existingSha1.equalsIgnoreCase(digest(destination, "SHA-1"))) return;
            int dot = filename.lastIndexOf('.');
            String base = dot > 0 ? filename.substring(0, dot) : filename;
            String ext = dot > 0 ? filename.substring(dot) : ".jar";
            int suffix = 2;
            while (new File(modsDir, base + "-" + suffix + ext).exists()) suffix++;
            destination = new File(modsDir, base + "-" + suffix + ext);
        }
        File partial = new File(modsDir, destination.getName() + ".part");
        JSONObject hashes = chosen.optJSONObject("hashes");
        String sha512 = hashes == null ? "" : hashes.optString("sha512", "");
        String sha1 = hashes == null ? "" : hashes.optString("sha1", "");
        if (sha1.isEmpty() && sha512.isEmpty()) throw new SecurityException("Metadata file tidak menyediakan checksum yang dapat diverifikasi.");
        downloadVerifiedModrinth(address, partial, expectedSize, sha1, sha512, safeVersionId);
        if (!sha512.isEmpty() && !sha512.equalsIgnoreCase(digest(partial, "SHA-512"))) { partial.delete(); throw new SecurityException("Checksum SHA-512 mod tidak cocok."); }
        if (!sha1.isEmpty() && !sha1.equalsIgnoreCase(digest(partial, "SHA-1"))) { partial.delete(); throw new SecurityException("Checksum SHA-1 mod tidak cocok."); }
        try (ZipFile jar = new ZipFile(partial)) { if (jar.size() == 0) throw new IllegalStateException("File mod kosong/rusak."); }
        try { Files.move(partial.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE); }
        catch (java.nio.file.AtomicMoveNotSupportedException e) { Files.move(partial.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING); }
        installed.put(destination.getName());
        log("Installed Modrinth file " + destination.getName());
    }

    void importModPackage(Uri uri, String instanceId) {
        io.execute(() -> {
            JSONObject result;
            try {
                InstanceRef ref = findInstance(instanceId, getInstances());
                if (!ref.isValid) throw new IllegalArgumentException("Instance tujuan tidak ditemukan.");
                result = instanceAssets.importModPackage(uri, new File(instancesDir, instanceId));
                if (result.optBoolean("ok", false) && "mods".equals(result.optString("kind", ""))
                        && "vanilla".equalsIgnoreCase(ref.item.optString("loader", "vanilla"))) {
                    result.put("message", result.optString("message", "")
                            + " Catatan: instance ini Vanilla, jadi mod belum dimuat dan menu Mods belum muncul. Pakai instance Fabric, Forge, NeoForge, atau Quilt.");
                }
                callback.onResult("assetImport", result);
                callback.onResult("instanceAssets", getInstanceAssets(instanceId));
                if (result.optBoolean("ok", false) && "mods".equals(result.optString("kind", ""))) {
                    autoInstallModMenu(instanceId, new File(instancesDir, instanceId),
                            ref.item.optString("version", ""), ref.item.optString("loader", "vanilla"));
                }
            } catch (Exception e) {
                result = message(safeMessage(e));
                try { result.put("ok", false).put("kind", "mods"); } catch (JSONException ignored) { }
                callback.onResult("assetImport", result);
            }
        });
    }

    void importMrpack(Uri uri, String instanceId) {
        io.execute(() -> {
            try {
                InstanceRef ref = findInstance(instanceId, getInstances());
                if (!ref.isValid) throw new IllegalArgumentException("Instance tujuan tidak ditemukan.");
                JSONObject result = instanceAssets.importMrpack(uri, new File(instancesDir, instanceId), ref.item.optString("version", ""), ref.item.optString("loader", "vanilla"));
                callback.onResult("assetImport", result);
                callback.onResult("instanceAssets", getInstanceAssets(instanceId));
                if (result.optBoolean("ok", false)) {
                    autoInstallModMenu(instanceId, new File(instancesDir, instanceId),
                            ref.item.optString("version", ""), ref.item.optString("loader", "vanilla"));
                }
            } catch (Exception e) {
                JSONObject result = message(safeMessage(e));
                try { result.put("ok", false).put("kind", "mrpack"); } catch (JSONException ignored) { }
                callback.onResult("assetImport", result);
            }
        });
    }

    void importControlLayout(Uri uri, String instanceId) {
        io.execute(() -> {
            try {
                InstanceRef ref = findInstance(instanceId, getInstances());
                if (!ref.isValid) throw new IllegalArgumentException("Instance tujuan tidak ditemukan.");
                JSONObject result = instanceAssets.importControlLayout(uri, new File(instancesDir, instanceId));
                callback.onResult("assetImport", result);
                callback.onResult("instanceAssets", getInstanceAssets(instanceId));
            } catch (Exception e) {
                JSONObject result = message(safeMessage(e));
                try { result.put("ok", false).put("kind", "control"); } catch (JSONException ignored) { }
                callback.onResult("assetImport", result);
            }
        });
    }

    void searchShaders(String query, String instanceId) {
        io.execute(() -> {
            try {
                InstanceRef ref = findInstance(instanceId, getInstances());
                if (!ref.isValid) throw new IllegalArgumentException("Pilih instance terlebih dahulu.");
                JSONObject result = instanceAssets.searchShaders(query, ref.item.optString("version", ""));
                result.put("instanceId", instanceId);
                callback.onResult("shaders", result);
            } catch (Exception e) { callback.onResult("notice", message("Pencarian shader gagal: " + safeMessage(e))); }
        });
    }

    void installShader(String versionId, String instanceId) {
        io.execute(() -> {
            try {
                InstanceRef ref = findInstance(instanceId, getInstances());
                if (!ref.isValid) throw new IllegalArgumentException("Pilih instance terlebih dahulu.");
                JSONObject result = instanceAssets.installShader(versionId, new File(instancesDir, instanceId), ref.item.optString("version", ""));
                callback.onResult("shaderInstall", result);
                callback.onResult("instanceAssets", getInstanceAssets(instanceId));
            } catch (Exception e) { callback.onResult("shaderInstall", message("Instalasi shader gagal: " + safeMessage(e))); }
        });
    }

    String setShaderOptimization(String instanceId, boolean enabled) {
        InstanceRef ref = findInstance(instanceId, getInstances());
        if (!ref.isValid) return error("Pilih instance yang valid.");
        try {
            JSONObject result = instanceAssets.setShaderOptimizationState(new File(instancesDir, instanceId), enabled);
            callback.onResult("instanceAssets", getInstanceAssets(instanceId));
            return result.toString();
        } catch (Exception e) { return error("Gagal mengubah optimasi shader: " + safeMessage(e)); }
    }

    String removeInstanceAsset(String instanceId, String type, String name) {
        InstanceRef ref = findInstance(instanceId, getInstances());
        if (!ref.isValid) return error("Instance tidak ditemukan.");
        try {
            JSONObject result = instanceAssets.removeAsset(new File(instancesDir, instanceId), type, name);
            callback.onResult("instanceAssets", getInstanceAssets(instanceId));
            return result.toString();
        } catch (Exception e) { return error("Gagal menghapus aset: " + safeMessage(e)); }
    }

    JSONObject getInstanceAssets(String instanceId) {
        try {
            InstanceRef ref = findInstance(instanceId, getInstances());
            if (!ref.isValid) return new JSONObject().put("ok", false).put("message", "Instance tidak ditemukan.");
            JSONObject out = instanceAssets.listAssets(new File(instancesDir, instanceId));
            out.put("instanceId", instanceId);
            out.put("ok", true);
            return out;
        } catch (Exception e) { return message("Gagal membaca aset instance: " + safeMessage(e)); }
    }

    private void downloadVerifiedModrinth(String address, File partial, long expectedSize,
                                           String sha1, String sha512, String versionId) throws Exception {
        if (expectedSize < 0 || expectedSize > MAX_MOD_BYTES) throw new IllegalArgumentException("Ukuran file mod tidak valid.");
        URL initial = new URL(address);
        if (!isAllowedModrinthDownloadHost(initial)) throw new SecurityException("URL file mod bukan HTTPS dari domain Modrinth yang diizinkan.");
        Exception last = null;
        for (int attempt = 1; attempt <= 3; attempt++) {
            HttpURLConnection connection = null;
            try {
                URL current = initial;
                boolean downloaded = false;
                for (int redirects = 0; redirects <= 5; redirects++) {
                    if (!isAllowedModrinthDownloadHost(current)) throw new SecurityException("Redirect unduhan keluar dari domain Modrinth yang diizinkan.");
                    connection = (HttpURLConnection) current.openConnection();
                    connection.setConnectTimeout(20_000);
                    connection.setReadTimeout(45_000);
                    connection.setInstanceFollowRedirects(false);
                    connection.setRequestProperty("User-Agent", "IMZYY-AXIS-LAUNCHER/1.5.0");
                    connection.setRequestProperty("Accept-Encoding", "identity");
                    int code = connection.getResponseCode();
                    if (code >= 300 && code < 400) {
                        String location = connection.getHeaderField("Location");
                        connection.disconnect();
                        connection = null;
                        if (location == null) throw new IllegalStateException("Redirect unduhan tidak memiliki Location.");
                        current = new URL(current, location);
                        continue;
                    }
                    if (code != HttpURLConnection.HTTP_OK) throw new IllegalStateException("Server file mod merespons HTTP " + code + ".");
                    long contentLength = connection.getContentLengthLong();
                    if (contentLength >= 0 && contentLength != expectedSize) throw new IllegalStateException("Ukuran file mod tidak sesuai metadata Modrinth.");
                    partial.delete();
                    try (InputStream in = new BufferedInputStream(connection.getInputStream()); FileOutputStream out = new FileOutputStream(partial)) {
                        byte[] buffer = new byte[64 * 1024];
                        long count = 0;
                        int read;
                        while ((read = in.read(buffer)) != -1) {
                            count += read;
                            if (count > expectedSize || count > MAX_MOD_BYTES) throw new IllegalStateException("Unduhan file mod melebihi ukuran metadata.");
                            out.write(buffer, 0, read);
                        }
                        out.getFD().sync();
                        if (count != expectedSize) throw new IllegalStateException("Unduhan file mod terpotong: " + count + "/" + expectedSize + " byte.");
                    }
                    if (!sha1.isEmpty() && !sha1.equalsIgnoreCase(digest(partial, "SHA-1"))) throw new SecurityException("Checksum SHA-1 mod tidak cocok.");
                    if (!sha512.isEmpty() && !sha512.equalsIgnoreCase(digest(partial, "SHA-512"))) throw new SecurityException("Checksum SHA-512 mod tidak cocok.");
                    downloaded = true;
                    break;
                }
                if (!downloaded) throw new IllegalStateException("Terlalu banyak redirect file mod.");
                return;
            } catch (Exception e) {
                last = e;
                partial.delete();
                if (attempt < 3) {
                    log("Retry mod download " + attempt + " for " + versionId + ": " + safeMessage(e));
                    try { Thread.sleep(500L * attempt); } catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); throw interrupted; }
                }
            } finally {
                if (connection != null) connection.disconnect();
            }
        }
        throw last == null ? new IllegalStateException("Unduhan mod gagal.") : last;
    }

    private boolean isAllowedModrinthDownloadHost(URL url) {
        if (!"https".equalsIgnoreCase(url.getProtocol())) return false;
        String host = url.getHost().toLowerCase(Locale.ROOT);
        return host.equals("cdn.modrinth.com") || host.equals("modrinth.com") || host.endsWith(".modrinth.com");
    }

    private void downloadResumable(String url, File partial, long expectedSize, String versionId) throws Exception {
        Exception last = null;
        for (int attempt = 1; attempt <= 3; attempt++) {
            HttpURLConnection connection = null;
            try {
                long existing = partial.isFile() ? partial.length() : 0;
                connection = (HttpURLConnection) new URL(url).openConnection();
                connection.setConnectTimeout(20_000);
                connection.setReadTimeout(30_000);
                connection.setRequestProperty("User-Agent", "IMZYY-Axis-Launcher-Lite/1.0.0");
                connection.setRequestProperty("Accept-Encoding", "identity");
                if (existing > 0) connection.setRequestProperty("Range", "bytes=" + existing + "-");
                int code = connection.getResponseCode();
                if (code != HttpURLConnection.HTTP_OK && code != HttpURLConnection.HTTP_PARTIAL) throw new IllegalStateException("Server download merespons HTTP " + code);
                boolean append = existing > 0 && code == HttpURLConnection.HTTP_PARTIAL;
                if (!append) existing = 0;
                long contentLength = connection.getContentLengthLong();
                if (contentLength > MAX_MOD_BYTES || existing + contentLength > MAX_MOD_BYTES) throw new IllegalStateException("File unduhan melewati batas 250 MB.");
                try (InputStream in = new BufferedInputStream(connection.getInputStream());
                     FileOutputStream out = new FileOutputStream(partial, append)) {
                    byte[] buffer = new byte[64 * 1024];
                    long total = existing;
                    int read;
                    while ((read = in.read(buffer)) != -1) {
                        total += read;
                        if (total > MAX_MOD_BYTES) throw new IllegalStateException("File unduhan melewati batas 250 MB.");
                        out.write(buffer, 0, read);
                    }
                    out.getFD().sync();
                }
                if (expectedSize > 0 && partial.length() != expectedSize) {
                    long actualSize = partial.length();
                    partial.delete();
                    throw new IllegalStateException("Ukuran file tidak cocok (" + actualSize + "/" + expectedSize + " byte). Unduhan akan dicoba ulang dari awal.");
                }
                return;
            } catch (Exception e) {
                last = e;
                if (attempt == 3) break;
                log("Download retry " + attempt + " for " + versionId + ": " + safeMessage(e));
                Thread.sleep(600L * attempt);
            } finally {
                if (connection != null) connection.disconnect();
            }
        }
        throw last == null ? new IllegalStateException("Download gagal.") : last;
    }

    private String digest(File file, String algorithm) throws Exception {
        MessageDigest md = MessageDigest.getInstance(algorithm);
        try (InputStream in = new BufferedInputStream(new FileInputStream(file))) {
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = in.read(buffer)) != -1) md.update(buffer, 0, read);
        }
        StringBuilder out = new StringBuilder();
        for (byte b : md.digest()) out.append(String.format(Locale.ROOT, "%02x", b & 0xff));
        return out.toString();
    }

    String getSkinPreview(String fileName) {
        if (fileName == null || !fileName.matches("skin-[0-9]{10,20}\\.png")) return "";
        Bitmap source = null;
        Bitmap normalized = null;
        try {
            File root = skinsDir.getCanonicalFile();
            File file = new File(root, fileName).getCanonicalFile();
            if (!root.equals(file.getParentFile()) || !file.isFile()
                    || file.length() <= 0L || file.length() > 2L * 1024L * 1024L) return "";
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);
            boolean supported = (bounds.outWidth == 64 && (bounds.outHeight == 64 || bounds.outHeight == 32))
                    || (bounds.outWidth == 128 && (bounds.outHeight == 128 || bounds.outHeight == 64));
            if (!"image/png".equalsIgnoreCase(bounds.outMimeType) || !supported) return "";
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inPreferredConfig = Bitmap.Config.ARGB_8888;
            options.inScaled = false;
            source = BitmapFactory.decodeFile(file.getAbsolutePath(), options);
            if (source == null) return "";
            normalized = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(normalized);
            Paint paint = new Paint();
            paint.setFilterBitmap(false);
            paint.setAntiAlias(false);
            int targetHeight = source.getHeight() * 64 / source.getWidth();
            canvas.drawBitmap(source, new Rect(0, 0, source.getWidth(), source.getHeight()),
                    new Rect(0, 0, 64, targetHeight), paint);
            if (targetHeight == 32) {
                // Legacy 64x32 skins have only the right-side limb UVs. Copy those
                // textures into modern left-arm/left-leg UV slots so the preview
                // renders a complete character instead of transparent limbs.
                Bitmap legacy = normalized.copy(Bitmap.Config.ARGB_8888, false);
                if (legacy != null) {
                    try {
                        copyLegacySkinUv(canvas, legacy, paint, 44, 20, 36, 52, 4, 12);
                        copyLegacySkinUv(canvas, legacy, paint, 52, 20, 44, 52, 4, 12);
                        copyLegacySkinUv(canvas, legacy, paint, 40, 20, 32, 52, 4, 12);
                        copyLegacySkinUv(canvas, legacy, paint, 48, 20, 40, 52, 4, 12);
                        copyLegacySkinUv(canvas, legacy, paint, 44, 16, 36, 48, 4, 4);
                        copyLegacySkinUv(canvas, legacy, paint, 48, 16, 40, 48, 4, 4);
                        copyLegacySkinUv(canvas, legacy, paint, 4, 20, 20, 52, 4, 12);
                        copyLegacySkinUv(canvas, legacy, paint, 12, 20, 28, 52, 4, 12);
                        copyLegacySkinUv(canvas, legacy, paint, 0, 20, 16, 52, 4, 12);
                        copyLegacySkinUv(canvas, legacy, paint, 8, 20, 24, 52, 4, 12);
                        copyLegacySkinUv(canvas, legacy, paint, 4, 16, 20, 48, 4, 4);
                        copyLegacySkinUv(canvas, legacy, paint, 8, 16, 24, 48, 4, 4);
                    } finally {
                        legacy.recycle();
                    }
                }
            }
            ByteArrayOutputStream encoded = new ByteArrayOutputStream(8192);
            if (!normalized.compress(Bitmap.CompressFormat.PNG, 100, encoded)) return "";
            return "data:image/png;base64," + Base64.encodeToString(encoded.toByteArray(), Base64.NO_WRAP);
        } catch (Exception ignored) {
            return "";
        } finally {
            if (source != null && !source.isRecycled()) source.recycle();
            if (normalized != null && !normalized.isRecycled()) normalized.recycle();
        }
    }

    private static void copyLegacySkinUv(Canvas canvas, Bitmap source, Paint paint,
                                         int sourceX, int sourceY, int targetX, int targetY,
                                         int width, int height) {
        canvas.drawBitmap(source,
                new Rect(sourceX, sourceY, sourceX + width, sourceY + height),
                new Rect(targetX, targetY, targetX + width, targetY + height), paint);
    }

    String saveSkin(Uri uri) {
        if (uri == null) return error("File skin tidak dipilih.");
        File temp = new File(skinsDir, "skin-import.part");
        try (InputStream in = context.getContentResolver().openInputStream(uri);
             FileOutputStream out = new FileOutputStream(temp)) {
            if (in == null) return error("File skin tidak bisa dibuka.");
            byte[] buffer = new byte[8192];
            long total = 0;
            int read;
            while ((read = in.read(buffer)) != -1) {
                total += read;
                if (total > 2L * 1024L * 1024L) throw new IllegalArgumentException("Ukuran skin maksimal 2 MB.");
                out.write(buffer, 0, read);
            }
            out.getFD().sync();
        } catch (Exception e) {
            temp.delete();
            return error("Gagal membaca skin: " + safeMessage(e));
        }
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(temp.getAbsolutePath(), bounds);
        boolean dimensions = (bounds.outWidth == 64 && (bounds.outHeight == 64 || bounds.outHeight == 32))
                || (bounds.outWidth == 128 && (bounds.outHeight == 128 || bounds.outHeight == 64));
        if (!"image/png".equalsIgnoreCase(bounds.outMimeType) || !dimensions) {
            temp.delete();
            return error("Skin harus PNG dengan dimensi 64x64, 64x32, 128x128, atau 128x64.");
        }
        String name = "skin-" + System.currentTimeMillis() + ".png";
        File target = new File(skinsDir, name);
        if (!temp.renameTo(target)) {
            temp.delete();
            return error("Skin valid, tetapi gagal disimpan.");
        }
        log("Imported skin " + name);
        try {
            JSONObject payload = new JSONObject();
            payload.put("name", name);
            payload.put("size", target.length());
            callback.onResult("skinImported", payload);
        } catch (JSONException ignored) {
        }
        return success("Skin PNG berhasil diimpor ke koleksi lokal.", null);
    }

    String setProfileName(String name) {
        String clean = cleanLabel(name, 24);
        if (clean.isEmpty()) return error("Nama profil tidak boleh kosong.");
        prefs.edit().putString(KEY_PROFILE, clean).apply();
        return success("Nama profil lokal diperbarui. Ini bukan login akun Microsoft.", null);
    }

    String setPerformancePreset(String preset) {
        String[] allowed = {"Battery Saver", "Balanced", "Performance", "Extreme Performance", "Custom"};
        boolean valid = false;
        for (String candidate : allowed) if (candidate.equals(preset)) valid = true;
        if (!valid) return error("Preset tidak dikenal.");
        prefs.edit().putString(KEY_PRESET, preset).apply();
        log("Saved performance profile: " + preset);
        return success("Preset disimpan sebagai profil konfigurasi. Belum mengubah FPS atau pengaturan sistem Android.", null);
    }

    String clearCache() {
        boolean ok = deleteRecursively(cacheDir);
        cacheDir.mkdirs();
        log("Launcher cache cleared");
        return ok ? success("Cache launcher dibersihkan. Instance dan skin tidak dihapus.", null) : error("Sebagian cache tidak dapat dihapus.");
    }

    String testRuntimeHost(String runtimeId) {
        if (!isSafeRuntimeId(runtimeId)) return error("ID runtime tidak valid.");
        synchronized (this) {
            if (runtimeProbeActive) return error("Tes JVM lain masih berlangsung.");
            runtimeProbeActive = true;
        }
        try {
            io.execute(() -> {
                JSONObject result = new JSONObject();
                File metadataFile = null;
                JSONObject metadata = null;
                String token = UUID.randomUUID().toString().replace("-", "");
                try {
                    File base = new File(runtimesDir, runtimeId).getCanonicalFile();
                    if (!base.isDirectory() || !base.getParentFile().equals(runtimesDir.getCanonicalFile())) {
                        throw new IllegalArgumentException("Paket runtime tidak ditemukan.");
                    }
                    metadataFile = new File(base, "axis-runtime.json");
                    metadata = new JSONObject(readText(metadataFile));
                    if (!"/system/bin/linker64".equals(metadata.optString("bionicInterpreter", ""))
                            || !metadata.optBoolean("bionicCompatible", false)
                            || !metadata.optBoolean("jliLaunchExportVerified", false)) {
                        throw new IllegalStateException("Runtime belum lolos validasi Android/Bionic dan ekspor JLI_Launch. Impor ulang JRE ARM64 dari engine Amethyst.");
                    }
                    File resultFile = AxisJvmProbeService.resultFile(context, runtimeId, token);
                    File resultParent = resultFile.getParentFile();
                    if (resultParent == null || (!resultParent.isDirectory() && !resultParent.mkdirs())) {
                        throw new IllegalStateException("Folder hasil tes embedded JLI tidak dapat dibuat.");
                    }
                    if (resultFile.exists() && !resultFile.delete()) {
                        throw new IllegalStateException("Hasil tes JLI sebelumnya tidak dapat dibersihkan.");
                    }
                    AxisJvmProbeService.start(context, runtimeId, token);

                    long deadline = System.currentTimeMillis() + 60_000L;
                    while (!resultFile.isFile() && System.currentTimeMillis() < deadline) {
                        try {
                            Thread.sleep(200L);
                        } catch (InterruptedException interrupted) {
                            Thread.currentThread().interrupt();
                            throw new IllegalStateException("Tes embedded JLI dibatalkan.", interrupted);
                        }
                    }
                    if (!resultFile.isFile()) {
                        throw new IllegalStateException("Proses Android embedded JLI tidak mengembalikan hasil dalam 60 detik. Periksa logcat tag AXIS dan folder cache/axis/jvm-probes.");
                    }
                    result = new JSONObject(readText(resultFile));
                    result.put("runtimeId", runtimeId);
                    metadata.put("executionVerified", result.optBoolean("runtimeExecutionVerified", false));
                    metadata.put("executionMode", "ANDROID_BIONIC_EMBEDDED_JLI");
                    metadata.put("binJavaExecutableRequired", false);
                    metadata.put("lastProbeAt", System.currentTimeMillis());
                    metadata.put("lastProbe", result);
                    metadata.put("launchReady", false);
                    metadata.put("note", result.optBoolean("runtimeExecutionVerified", false)
                            ? "Embedded Android/Bionic JLI berhasil menjalankan -version pada proses terisolasi. Ini bukan bukti gameplay Minecraft."
                            : result.optString("message", "Embedded JLI probe failed."));
                    writeAtomic(metadataFile, metadata.toString(2).getBytes(StandardCharsets.UTF_8));
                } catch (Exception exception) {
                    try {
                        result.put("ok", false);
                        result.put("runtimeExecutionVerified", false);
                        result.put("executionMode", "ANDROID_BIONIC_EMBEDDED_JLI");
                        result.put("runtimeId", runtimeId);
                        result.put("message", safeMessage(exception));
                        if (metadata != null && metadataFile != null) {
                            metadata.put("executionVerified", false);
                            metadata.put("executionMode", "ANDROID_BIONIC_EMBEDDED_JLI");
                            metadata.put("lastProbeAt", System.currentTimeMillis());
                            metadata.put("lastProbe", result);
                            metadata.put("note", safeMessage(exception));
                            writeAtomic(metadataFile, metadata.toString(2).getBytes(StandardCharsets.UTF_8));
                        }
                    } catch (Exception ignored) { }
                } finally {
                    synchronized (AxisBackend.this) { runtimeProbeActive = false; }
                }
                callback.onResult("runtimeHostProbe", result);
                dispatchState();
            });
        } catch (RejectedExecutionException rejected) {
            synchronized (this) { runtimeProbeActive = false; }
            return error("Executor launcher sudah ditutup; tes embedded JLI tidak dapat dimulai.");
        }
        return success("Tes embedded OpenJDK JLI dimulai pada proses Android terisolasi. AXIS akan menampilkan hasil setelah libjli.so memanggil JLI_Launch -version.", null);
    }

    String startMicrosoftLogin() {
        if (shuttingDown) return error("Launcher sedang ditutup.");
        final String clientId = BuildConfig.AXIS_MICROSOFT_CLIENT_ID.trim();
        if (clientId.isEmpty()) {
            return error("Microsoft OAuth belum dikonfigurasi. Tambahkan AXIS_MICROSOFT_CLIENT_ID di GitHub Actions setelah mendaftarkan aplikasi OAuth Microsoft.");
        }
        synchronized (this) {
            if (microsoftLoginActive) return error("Proses login Microsoft masih berjalan.");
            if (shuttingDown) return error("Launcher sedang ditutup.");
            microsoftLoginActive = true;
            FutureTask<Void> task = new FutureTask<>(() -> {
                try {
                    JSONObject account = microsoftAuth.login(clientId, safeCode -> {
                        if (!shuttingDown && !Thread.currentThread().isInterrupted()) {
                            callback.onResult("microsoftDeviceCode", safeCode);
                        }
                    });
                    if (!shuttingDown) {
                        JSONObject payload = new JSONObject();
                        payload.put("ok", true);
                        payload.put("message", "Akun Microsoft dan profil Minecraft berhasil diverifikasi.");
                        payload.put("account", account);
                        callback.onResult("microsoftAuthComplete", payload);
                        dispatchState();
                    }
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    if (!shuttingDown) {
                        JSONObject payload = message("Login Microsoft dihentikan.");
                        try { payload.put("ok", false); } catch (JSONException ignored) { }
                        callback.onResult("microsoftAuthComplete", payload);
                    }
                } catch (Exception exception) {
                    if (!shuttingDown) {
                        JSONObject payload = message("Login Microsoft gagal: " + safeMessage(exception));
                        try { payload.put("ok", false); } catch (JSONException ignored) { }
                        callback.onResult("microsoftAuthComplete", payload);
                    }
                } finally {
                    synchronized (AxisBackend.this) {
                        microsoftLoginActive = false;
                        microsoftLoginFuture = null;
                    }
                }
                return null;
            });
            microsoftLoginFuture = task;
            try {
                io.execute(task);
            } catch (RejectedExecutionException rejected) {
                microsoftLoginFuture = null;
                microsoftLoginActive = false;
                return error("Executor launcher sudah ditutup; login Microsoft tidak dapat dimulai.");
            }
        }
        return success("Permintaan login Microsoft dimulai. Kode verifikasi akan muncul di launcher.", null);
    }

    String logoutMicrosoft() {
        synchronized (this) {
            if (microsoftLoginActive) return error("Selesaikan atau batalkan proses login Microsoft sebelum logout.");
        }
        try {
            microsoftAuth.logout();
            dispatchState();
            return success("Akun Microsoft dikeluarkan dari penyimpanan aman perangkat.", null);
        } catch (Exception exception) {
            return error("Akun tidak dapat dikeluarkan dari penyimpanan aman: " + safeMessage(exception));
        }
    }

    JSONObject getMicrosoftAccountForLaunch() throws Exception {
        return microsoftAuth.getAccountForLaunch();
    }

    String launchMinecraft() {
        return scheduleMinecraftLaunch("");
    }

    String launchMinecraftToServer(String serverAddress) {
        try {
            // Validate before scheduling, so malformed UI payloads never reach process argv.
            MinecraftLaunchSpecBuilder.validateServerAddressForLauncher(serverAddress);
        } catch (Exception error) {
            return error("Alamat server untuk join tidak valid: " + safeMessage(error));
        }
        return scheduleMinecraftLaunch(serverAddress);
    }

    String stopMinecraft() {
        if (!gameLaunchActive && !AxisGameRuntimeService.isActive(context)) {
            return error("Tidak ada proses Minecraft AXIS yang sedang berjalan.");
        }
        if (!AxisGameRuntimeService.requestStop(context)) {
            if (!jvmHost.hasActiveSession()) {
                return error("Service runtime tidak aktif dan tidak ada sesi child JVM yang bisa dihentikan.");
            }
            jvmHost.stopActive(false);
            return success("Service notifikasi tidak tersedia; sinyal native dikirim dan AXIS akan memaksa berhenti jika child tidak keluar dalam lima detik.", null);
        }
        return success("Permintaan berhenti dikirim. AXIS menunggu proses game terisolasi keluar, lalu membersihkan input IPC dan notifikasi.", null);
    }

    private String scheduleMinecraftLaunch(String serverAddress) {
        if (shuttingDown) return error("Launcher sedang ditutup.");
        synchronized (this) {
            if (gameLaunchActive || AxisGameRuntimeService.isActive(context)) {
                return error("Minecraft masih berjalan atau sedang disiapkan.");
            }
            gameLaunchActive = true;
        }
        if (!AxisGameRuntimeService.start(context)) {
            synchronized (this) { gameLaunchActive = false; }
            return error("Service notifikasi LAUNCHER BY IMZYY tidak dapat dijalankan. Periksa izin foreground service perangkat.");
        }
        try {
            io.execute(() -> runMinecraftLaunch(serverAddress == null ? "" : serverAddress));
            return success(serverAddress == null || serverAddress.isEmpty()
                    ? "Permintaan launch Minecraft diterima. AXIS sedang menyiapkan proses JVM."
                    : "Permintaan launch + join diterima. AXIS sedang menyiapkan client untuk " + serverAddress + ".", null);
        } catch (RejectedExecutionException exception) {
            synchronized (this) { gameLaunchActive = false; }
            AxisGameRuntimeService.finish(context);
            completeDeferredShutdown();
            return error("Executor launcher sudah ditutup; proses Minecraft tidak dimulai.");
        }
    }

    private void runMinecraftLaunch(String serverAddress) {
        AxisEmbeddedGameHost.SessionFiles gameSession = null;
        int gamePid = -1;
        try {
            if (!AxisNativeEngine.isLoaded()) {
                throw new IllegalStateException("Native AXIS engine tidak termuat. APK harus memuat libaxisengine.so ARM64.");
            }
            JSONObject engine = getEngineStatus();
            int required = engine.optInt("requiredJavaMajor", 0);
            if (required < 8) {
                throw new IllegalStateException("Pilih instance Minecraft yang memiliki metadata resmi dan client JAR lengkap.");
            }
            JSONArray installedRuntimes = runtimeManager.listRuntimes();
            // Test JVM and Minecraft both use the same embedded Android/Bionic JLI entry point.
            // A runtime that passed the isolated -version probe is preferred; a structurally valid
            // runtime may still be tried so the game process can report the actual JLI/JVM failure.
            JSONObject selected = MinecraftRuntimeProfile.findExactBionicRuntime(installedRuntimes, required, true);
            if (selected == null) {
                selected = MinecraftRuntimeProfile.findExactBionicRuntime(installedRuntimes, required, false);
                if (selected != null) {
                    log("Runtime Java " + required + " belum lulus embedded JLI Test JVM; launch tetap dicoba melalui JLI pada proses game.");
                }
            }
            if (selected == null) {
                throw new IllegalStateException("Runtime Android/Bionic Java " + required
                        + " belum terpasang atau tidak valid. Download atau impor Java " + required + " di halaman Java Core.");
            }
            String runtimeId = selected.optString("id", "");
            if (!isSafeRuntimeId(runtimeId)) throw new SecurityException("ID runtime tidak valid.");
            File runtimeBase = new File(runtimesDir, runtimeId).getCanonicalFile();
            if (!runtimeBase.isDirectory() || !runtimeBase.getParentFile().equals(runtimesDir.getCanonicalFile())) {
                throw new IllegalStateException("Folder runtime tidak ditemukan atau keluar dari penyimpanan AXIS.");
            }
            JSONObject runtimeMetadata = new JSONObject(readText(new File(runtimeBase, "axis-runtime.json")));
            String rootRelative = runtimeMetadata.optString("root", "").trim();
            File runtimeRoot = (rootRelative.isEmpty() ? runtimeBase : new File(runtimeBase, rootRelative)).getCanonicalFile();
            if (!runtimeRoot.equals(runtimeBase) && !isCanonicalChild(runtimeRoot, runtimeBase)) {
                throw new SecurityException("Root JVM keluar dari paket runtime.");
            }
            String jvmRelative = runtimeMetadata.optString("jvmInRoot", "").trim();
            String jliRelative = runtimeMetadata.optString("jliInRoot", "").trim();
            if (jvmRelative.isEmpty() || jliRelative.isEmpty()
                    || !runtimeMetadata.optBoolean("jliLaunchExportVerified", false)) {
                throw new IllegalStateException("Runtime belum memuat libjvm.so dan libjli.so yang mengekspor JLI_Launch. Import ulang JRE Android 21 yang mendukung JLI.");
            }
            File jvmLibrary = new File(runtimeRoot, jvmRelative).getCanonicalFile();
            File jliLibrary = new File(runtimeRoot, jliRelative).getCanonicalFile();
            if (!isCanonicalChild(jvmLibrary, runtimeRoot) || !jvmLibrary.isFile()
                    || !isCanonicalChild(jliLibrary, runtimeRoot) || !jliLibrary.isFile()) {
                throw new IllegalStateException("libjvm.so atau libjli.so tidak ditemukan di root JRE yang dipilih.");
            }
            JSONObject jliProbe = AxisNativeEngine.inspectElf(jliLibrary.getAbsolutePath(), false);
            if (!jliProbe.optBoolean("ok", false) || !jliProbe.optBoolean("jliLaunchExport", false)) {
                throw new IllegalStateException("libjli.so tidak menyediakan simbol JLI_Launch untuk embedded JVM.");
            }

            JSONObject account;
            JSONObject savedAccount = microsoftAuth.getSavedAccount();
            if (savedAccount.optBoolean("signedIn", false)) {
                account = microsoftAuth.getAccountForLaunch();
                if (!account.has("accessToken") || !account.has("id")) {
                    throw new IllegalStateException("Sesi Microsoft tidak menghasilkan profil Minecraft Java yang valid. Login ulang diperlukan.");
                }
            } else {
                String offlineName = guestProfiles.isLoggedIn() ? guestProfiles.username()
                        : prefs.getString(KEY_PROFILE, "Player");
                if (!offlineName.matches("[A-Za-z0-9_]{1,16}")) offlineName = "Player";
                account = new JSONObject().put("name", offlineName).put("userType", "legacy").put("accessToken", "0");
            }

            MinecraftLaunchSpecBuilder.LaunchSpec spec = buildMinecraftLaunchPreflight(account, serverAddress);
            String instanceId = prefs.getString(KEY_ACTIVE, "");
            File instanceDir = resolveInstanceDir(instanceId);
            if (instanceDir == null) throw new IllegalStateException("Folder instance aktif tidak valid.");
            File gameDir = new File(instanceDir, ".minecraft").getCanonicalFile();
            if (!isCanonicalChild(gameDir, instanceDir.getCanonicalFile())) throw new SecurityException("Folder game keluar dari instance.");
            File nativeLibraryDir = new File(spec.nativeLibraryPath).getCanonicalFile();
            File bridgeJar = ensureRuntimeBridgeJar();
            File logFile = new File(rootDir, "logs/minecraft/" + instanceId + "-latest.log").getCanonicalFile();
            if (!isCanonicalChild(logFile, rootDir.getCanonicalFile())) throw new SecurityException("Log game keluar dari folder AXIS.");
            if (!logFile.getParentFile().isDirectory() && !logFile.getParentFile().mkdirs()) {
                throw new IOException("Folder log Minecraft tidak dapat dibuat.");
            }
            if (logFile.exists() && !logFile.delete()) throw new IOException("Log Minecraft lama tidak dapat dihapus.");

            if (!AxisGameRuntimeService.isActive(context)) {
                throw new IllegalStateException("Foreground runtime service AXIS berhenti sebelum embedded JVM dibuat.");
            }
            if (AxisGameRuntimeService.isStopRequested(context)) {
                throw new CancellationException("Launch dibatalkan sebelum embedded JVM dibuat.");
            }
            String[] javaArguments = AxisJvmHost.buildJavaArguments(bridgeJar, nativeLibraryDir,
                    spec.classpath, spec.mainClass, spec.jvmArguments, spec.gameArguments);
            String sessionToken = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
            File socketFile = new File(context.getFilesDir(), "axis-" + sessionToken + ".sock").getCanonicalFile();
            String renderer = spec.rendererPreference == null ? "auto" : spec.rendererPreference;
            if ("auto".equals(renderer)) {
                if (new File(nativeLibraryDir, "libmobileglues.so").isFile()) renderer = "mobileglues";
                else if (new File(nativeLibraryDir, "libGL.so").isFile()) renderer = "gl4es";
            }
            JSONObject request = AxisEmbeddedGameHost.arguments(javaArguments);
            request.put("runtimeRoot", runtimeRoot.getAbsolutePath());
            request.put("jvmLibrary", jvmLibrary.getAbsolutePath());
            request.put("jliPath", jliLibrary.getAbsolutePath());
            request.put("workDir", gameDir.getAbsolutePath());
            request.put("nativeLibraryDir", nativeLibraryDir.getAbsolutePath());
            request.put("logFile", logFile.getAbsolutePath());
            request.put("inputSocket", socketFile.getAbsolutePath());
            request.put("renderer", renderer);
            request.put("version", spec.versionId);
            request.put("lwjglVersion", spec.lwjglVersion);
            request.put("javaMajor", spec.requiredJavaMajor);
            gameSession = AxisEmbeddedGameHost.writeRequest(context, request);

            log("Starting embedded Minecraft JVM: version=" + spec.versionId + ", Java=" + spec.requiredJavaMajor
                    + ", LWJGL=" + spec.lwjglVersion + ", renderer=" + renderer
                    + ", arguments=" + javaArguments.length + ", mode=ANDROID_JLI_SURFACE_PROCESS");
            AxisEmbeddedGameHost.start(context, gameSession);
            JSONObject stage = AxisEmbeddedGameHost.awaitStage(gameSession.status, 45000L);
            if (!"running".equals(stage.optString("stage", "")) || !stage.optBoolean("ok", false)) {
                throw new IllegalStateException(stage.optString("message", "AXIS Game Surface gagal memulai JLI host."));
            }
            gamePid = stage.optInt("pid", -1);
            if (gamePid <= 0 || gamePid == android.os.Process.myPid()) {
                throw new IllegalStateException("PID proses Surface/JVM AXIS tidak valid.");
            }
            AxisGameRuntimeService.processStarted(context, gamePid, spec.versionId);
            if (!AxisGameRuntimeService.isActive(context)) {
                AxisGameRuntimeService.requestStop(context);
                throw new IllegalStateException("Foreground runtime service berhenti setelah game process dibuat.");
            }

            JSONObject started = new JSONObject();
            started.put("ok", true);
            started.put("stage", "started");
            started.put("processId", gamePid);
            started.put("executionMode", "ANDROID_JLI_EMBEDDED_GAME_PROCESS");
            started.put("version", spec.versionId);
            started.put("lwjglVersion", spec.lwjglVersion);
            started.put("renderer", renderer);
            started.put("serverAddress", serverAddress);
            started.put("logFile", logFile.getAbsolutePath());
            started.put("message", "AXIS JLI host, Android Surface, native GLFW/EGL dan input bridge telah diinisialisasi. Boot Minecraft tetap dipantau melalui log dan hasil JVM.");
            callback.onResult("gameLaunch", started);
            dispatchState();

            final AxisEmbeddedGameHost.SessionFiles launched = gameSession;
            final File launchedLog = logFile;
            final int launchedPid = gamePid;
            Thread monitor = new Thread(() -> {
                JSONObject result;
                try { result = AxisEmbeddedGameHost.awaitExit(launched.status, launchedPid, TimeUnit.HOURS.toMillis(8)); }
                catch (Exception waitError) {
                    result = new JSONObject();
                    try { result.put("ok", false).put("stage", "failed").put("exitCode", -92)
                            .put("message", "Game monitor gagal: " + safeMessage(waitError)); }
                    catch (JSONException ignored) { }
                }
                String tail = readLogTail(launchedLog, 16 * 1024);
                AxisGameRuntimeService.finish(context);
                synchronized (AxisBackend.this) { gameLaunchActive = false; }
                try {
                    result.put("logTail", tail);
                    result.put("logFile", launchedLog.getAbsolutePath());
                    if (result.optBoolean("ok", false)) result.put("message", "Minecraft JVM selesai tanpa error terlapor.");
                    else result.put("message", result.optString("message", "Minecraft berhenti. Periksa log native/JVM."));
                } catch (JSONException ignored) { }
                log("Embedded Minecraft JVM finished: exit=" + result.optInt("exitCode", -1));
                callback.onResult("gameLaunch", result);
                dispatchState();
                completeDeferredShutdown();
            }, "axis-embedded-game-monitor");
            monitor.setDaemon(true);
            monitor.start();
        } catch (Exception exception) {
            if (gamePid > 0) AxisGameRuntimeService.requestStop(context);
            if (gameSession != null) {
                JSONObject sessionFailure = new JSONObject();
                try { sessionFailure.put("ok", false).put("stage", "failed").put("exitCode", -93)
                        .put("message", safeMessage(exception)); }
                catch (JSONException ignored) { }
                AxisEmbeddedGameHost.writeStatus(gameSession.status, sessionFailure);
            }
            AxisGameRuntimeService.finish(context);
            synchronized (this) { gameLaunchActive = false; }
            log("Minecraft embedded launch failed: " + safeMessage(exception));
            JSONObject failed = message("Launch Minecraft gagal: " + safeMessage(exception));
            try { failed.put("ok", false).put("stage", "failed"); }
            catch (JSONException ignored) { }
            callback.onResult("gameLaunch", failed);
            dispatchState();
            completeDeferredShutdown();
        }
    }

    private File ensureRuntimeBridgeJar() throws IOException {
        File directory = new File(cacheDir, "runtime");
        if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException("Folder bridge runtime tidak dapat dibuat.");
        // Keep the extracted bridge aligned with the installed APK version.
        // Android preserves app cache across upgrades, so a fixed filename could
        // otherwise make a new launcher start with stale child-JVM bridge classes.
        String bridgeName = "axis-runtime-bridge-v" + BuildConfig.VERSION_CODE + ".jar";
        File target = new File(directory, bridgeName);
        if (target.isFile() && target.length() > 0) return target;
        File temporary = new File(directory, bridgeName + ".part");
        try (InputStream input = context.getAssets().open("runtime/axis-runtime-bridge.jar");
             FileOutputStream output = new FileOutputStream(temporary)) {
            byte[] buffer = new byte[8192];
            int count;
            long total = 0;
            while ((count = input.read(buffer)) != -1) {
                total += count;
                if (total > 8L * 1024L * 1024L) throw new IOException("AXIS runtime bridge asset melewati batas ukuran.");
                output.write(buffer, 0, count);
            }
            output.getFD().sync();
        }
        if (!temporary.isFile() || temporary.length() == 0 || !temporary.renameTo(target)) {
            temporary.delete();
            throw new IOException("AXIS runtime bridge JAR gagal disiapkan dari APK assets.");
        }
        return target;
    }

    private static String readLogTail(File file, int maxBytes) {
        if (file == null || !file.isFile() || maxBytes < 1) return "";
        try (java.io.RandomAccessFile input = new java.io.RandomAccessFile(file, "r")) {
            long start = Math.max(0L, input.length() - maxBytes);
            input.seek(start);
            byte[] bytes = new byte[(int) (input.length() - start)];
            input.readFully(bytes);
            return new String(bytes, StandardCharsets.UTF_8);
        } catch (Exception ignored) { return "Log game tidak dapat dibaca."; }
    }

    private MinecraftLaunchSpecBuilder.LaunchSpec buildMinecraftLaunchPreflight(
            JSONObject account, String serverAddress) throws Exception {
        String instanceId = prefs.getString(KEY_ACTIVE, "");
        InstanceRef active = findInstance(instanceId, getInstances());
        if (!active.isValid) throw new IllegalStateException("Pilih instance Minecraft yang valid terlebih dahulu.");
        File instanceDir = resolveInstanceDir(instanceId);
        if (instanceDir == null) throw new IOException("Folder instance tidak valid.");
        File canonicalInstance = instanceDir.getCanonicalFile();
        File gameDir = new File(canonicalInstance, ".minecraft").getCanonicalFile();
        if (!isCanonicalChild(gameDir, canonicalInstance) || !gameDir.isDirectory()) {
            throw new IOException("Folder .minecraft instance tidak ditemukan atau berada di luar direktori instance.");
        }
        linkInstanceUserData(canonicalInstance, gameDir);
        ensureModMenuBeforeLaunch(instanceId, canonicalInstance, active.item.optString("version", ""),
                active.item.optString("loader", "vanilla"));
        String versionId = active.item.optString("version", "").trim();
        if (!versionId.matches("[A-Za-z0-9._+-]{1,128}") || ".".equals(versionId) || "..".equals(versionId)) {
            throw new SecurityException("ID versi Minecraft tidak valid.");
        }
        File versionsRoot = new File(gameDir, "versions").getCanonicalFile();
        File versionRoot = new File(versionsRoot, versionId).getCanonicalFile();
        if (!isCanonicalChild(versionRoot, versionsRoot)) throw new SecurityException("Folder versi keluar dari direktori versions.");
        File metadataFile = new File(versionRoot, versionId + ".json").getCanonicalFile();
        if (!isCanonicalChild(metadataFile, versionRoot) || !metadataFile.isFile()) {
            throw new IOException("Metadata versi " + versionId + " tidak ditemukan.");
        }
        JSONObject metadata = new JSONObject(readText(metadataFile));
        if (!versionId.equals(metadata.optString("id", ""))) {
            throw new IllegalArgumentException("ID metadata tidak cocok dengan instance yang dipilih.");
        }
        File apkNativeLibraryDir = AxisNativeLibraries.directory(context);
        int lwjglMajor = MinecraftLaunchSpecBuilder.requiredLwjglMajor(versionId);
        String lwjglVersion = MinecraftLaunchSpecBuilder.requiredLwjglVersion(metadata);
        Set<String> requiredLwjglModules = MinecraftLaunchSpecBuilder.requiredLwjglModules(metadata);
        File nativeLibraryDir = lwjglNativeBundles.prepareChildNativeDirectory(
                apkNativeLibraryDir, lwjglMajor, lwjglVersion, requiredLwjglModules);
        File runtimeNativeDir = new File(new File(cacheDir, "minecraft-native"), instanceId + File.separator + versionId);
        File androidGlfwCompatibilityJar = AxisAndroidGameBridgeAssets.prepare(
                context, lwjglMajor, lwjglVersion, nativeLibraryDir, runtimeNativeDir);
        boolean autoPerformanceEnabled = active.item.optBoolean("autoPerformanceEnabled", true);
        if (autoPerformanceEnabled) {
            MinecraftPerformanceOptimizer.Profile performanceProfile = detectAutomaticPerformanceProfile();
            JSONObject appliedProfile = instanceAssets.applyAutomaticPerformanceProfile(gameDir, performanceProfile);
            active.item.put("autoPerformanceLastProfile", performanceProfile.label());
            active.item.put("autoPerformanceLastAppliedAt", System.currentTimeMillis());
            active.item.put("autoPerformanceStatus", "OPTIONS_TXT_PRELAUNCH_PROFILE_APPLIED_NOT_LIVE_FPS_CONTROL");
            writeAtomic(new File(new File(instancesDir, instanceId), "instance.json"), active.item.toString(2).getBytes(StandardCharsets.UTF_8));
            saveInstances(active.item, instanceId, false);
            log("Applied Minecraft auto performance profile: " + appliedProfile.optString("profile", performanceProfile.label())
                    + " / " + performanceProfile.fpsCap + " FPS cap / render distance " + performanceProfile.renderDistance);
        } else {
            instanceAssets.restoreAutomaticPerformanceProfile(gameDir);
        }
        int minMemory = active.item.optInt("minRamMb", 384);
        int maxMemory = active.item.optInt("maxRamMb", 1536);
        String extraJvmArgs = active.item.optString("jvmArgs", "");
        String rendererPreference = active.item.optString("rendererPreference", "auto");
        int fpsLimit = active.item.optInt("fpsLimit", 60);
        float renderScale = (float) active.item.optDouble("renderScale", 1.0d);
        boolean vsync = active.item.optBoolean("vsync", true);
        return MinecraftLaunchSpecBuilder.build(gameDir, metadata, account, nativeLibraryDir,
                runtimeNativeDir, context.getResources().getDisplayMetrics().widthPixels,
                context.getResources().getDisplayMetrics().heightPixels, minMemory, maxMemory,
                extraJvmArgs, serverAddress, rendererPreference, fpsLimit, renderScale, vsync,
                androidGlfwCompatibilityJar);
    }

    /** Folders the launcher manages in instance/ that Minecraft must see inside its game directory. */
    private static final String[] GAME_LINKED_FOLDERS = {"mods", "config", "resourcepacks", "shaderpacks", "saves", "screenshots"};

    /**
     * Minecraft runs with instance/.minecraft as its game directory, while the Mod Center, resource pack
     * import, World Atlas and instance backups all use instance/mods, instance/resourcepacks, instance/saves
     * and so on. Nothing connected the two, so installed mods and resource packs never reached the game.
     * Each folder is therefore exposed inside .minecraft as a relative symlink ("../mods") to the real
     * instance folder. Content that a previous game run created inside a real .minecraft folder is moved
     * into the instance folder first (never overwriting), so nothing is lost. Safe to call on every launch.
     */
    private void linkInstanceUserData(File instanceDir, File gameDir) throws IOException {
        java.nio.file.Path instancePath = instanceDir.getCanonicalFile().toPath();
        java.nio.file.Path gamePath = gameDir.getCanonicalFile().toPath();
        for (String name : GAME_LINKED_FOLDERS) {
            java.nio.file.Path shared = instancePath.resolve(name);
            if (java.nio.file.Files.isSymbolicLink(shared)) {
                throw new IOException("Folder instance/" + name + " tidak boleh berupa symlink.");
            }
            if (!java.nio.file.Files.isDirectory(shared)) java.nio.file.Files.createDirectories(shared);
            java.nio.file.Path link = gamePath.resolve(name);
            java.nio.file.Path target = java.nio.file.Paths.get("..", name);
            if (java.nio.file.Files.isSymbolicLink(link)) {
                if (target.equals(java.nio.file.Files.readSymbolicLink(link)) && java.nio.file.Files.isDirectory(link)) continue;
                java.nio.file.Files.delete(link);
            } else if (java.nio.file.Files.exists(link)) {
                if (!java.nio.file.Files.isDirectory(link)) {
                    throw new IOException(".minecraft/" + name + " adalah file, bukan folder.");
                }
                File[] children = link.toFile().listFiles();
                if (children != null) {
                    for (File child : children) {
                        java.nio.file.Path destination = shared.resolve(child.getName());
                        if (java.nio.file.Files.exists(destination, java.nio.file.LinkOption.NOFOLLOW_LINKS)) continue;
                        java.nio.file.Files.move(child.toPath(), destination);
                    }
                }
                try {
                    java.nio.file.Files.delete(link);
                } catch (java.nio.file.DirectoryNotEmptyException leftovers) {
                    // Same-named items already exist in the instance folder; keep them aside instead of losing them.
                    java.nio.file.Files.move(link, gamePath.resolve(name + ".axis-old-" + System.currentTimeMillis()));
                }
            }
            java.nio.file.Files.createSymbolicLink(link, target);
        }
        log("Linked instance folders into .minecraft: " + java.util.Arrays.toString(GAME_LINKED_FOLDERS));
    }

    private MinecraftPerformanceOptimizer.Profile detectAutomaticPerformanceProfile() {
        long totalRamBytes = 0L;
        try {
            ActivityManager manager = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
            if (manager != null) {
                ActivityManager.MemoryInfo memory = new ActivityManager.MemoryInfo();
                manager.getMemoryInfo(memory);
                totalRamBytes = memory.totalMem;
            }
        } catch (Exception ignored) { }
        int thermalStatus = MinecraftPerformanceOptimizer.THERMAL_NONE;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                PowerManager manager = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
                if (manager != null) thermalStatus = manager.getCurrentThermalStatus();
            } catch (Exception ignored) { }
        }
        float refreshRate = 60.0f;
        try {
            WindowManager manager = (WindowManager) context.getSystemService(Context.WINDOW_SERVICE);
            Display display = manager == null ? null : manager.getDefaultDisplay();
            if (display != null && display.getRefreshRate() >= 30.0f) refreshRate = display.getRefreshRate();
        } catch (Exception ignored) { }
        return MinecraftPerformanceOptimizer.select(totalRamBytes,
                Runtime.getRuntime().availableProcessors(), thermalStatus, refreshRate);
    }

    private static boolean isCanonicalChild(File child, File parent) {
        String parentPath = parent.getAbsolutePath();
        return child.getAbsolutePath().startsWith(parentPath + File.separator);
    }

    String copyDiagnostics() {
        JSONObject report = getInitialData();
        try {
            report.put("generatedAt", System.currentTimeMillis());
            report.put("recentLogs", recentLogs());
            report.put("note", "AXIS builds the Minecraft launch specification, validates an imported Android/Bionic ARM64 LWJGL bundle, merges its shared objects with the APK native libraries, and starts the child JVM through linker64. ELF architecture and SHA-256 are checked before import; device-side dlopen, exact JNI/GLFW ABI, Android Surface/EGL ownership, renderer compatibility and gameplay remain separate verification gates. Zink needs a compatible Mesa Gallium/Vulkan build; VirGL needs an actual QEMU/virtio guest-host path. Check the device game log and native bundle status before treating gameplay as verified.");
            return report.toString(2);
        } catch (JSONException e) {
            return "IMZYY AXIS LAUNCHER LITE diagnostics unavailable";
        }
    }

    private JSONArray recentLogs() {
        JSONArray out = new JSONArray();
        synchronized (LOGS) {
            for (String line : LOGS) out.put(line);
        }
        return out;
    }

    private static final java.util.ArrayDeque<String> LOGS = new java.util.ArrayDeque<>();
    private void log(String value) {
        String line = "[" + System.currentTimeMillis() + "] " + value;
        synchronized (LOGS) {
            LOGS.addLast(line);
            while (LOGS.size() > 100) LOGS.removeFirst();
        }
        android.util.Log.i("AxisLauncher", value);
    }

    private String httpGet(String address, int timeoutMs) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(address).openConnection();
        try {
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(timeoutMs);
            connection.setReadTimeout(timeoutMs);
            connection.setRequestProperty("User-Agent", "IMZYY-Axis-Launcher-Lite/1.0.0");
            connection.setRequestProperty("Accept", "application/json");
            int code = connection.getResponseCode();
            InputStream stream = code >= 200 && code < 300 ? connection.getInputStream() : connection.getErrorStream();
            String body = readStream(stream);
            if (code < 200 || code >= 300) throw new IllegalStateException("HTTP " + code + (body.isEmpty() ? "" : ": " + body.substring(0, Math.min(180, body.length()))));
            return body;
        } finally {
            connection.disconnect();
        }
    }

    private String readStream(InputStream stream) throws Exception {
        if (stream == null) return "";
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            StringBuilder out = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) out.append(line);
            return out.toString();
        }
    }

    private void writeAtomic(File file, byte[] data) throws Exception {
        File parent = file.getParentFile();
        if (parent != null) parent.mkdirs();
        File temp = new File(file.getParentFile(), file.getName() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(temp)) {
            out.write(data);
            out.getFD().sync();
        }
        try {
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (Exception e) {
            if (file.exists() && !file.delete()) throw e;
            if (!temp.renameTo(file)) throw e;
        }
    }

    private boolean deleteRecursively(File file) {
        if (file == null) return true;
        // Never follow instance/.minecraft/<folder> symlinks into the real instance folders.
        if (java.nio.file.Files.isSymbolicLink(file.toPath())) return file.delete();
        if (!file.exists()) return true;
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) for (File child : children) if (!deleteRecursively(child)) return false;
        }
        return file.delete() || !file.exists();
    }

    private boolean isSafeId(String id) {
        return id != null && id.matches("[A-Za-z0-9_-]{6,40}");
    }

    /**
     * Runtime folders are named "arm64-<javaVersion>-<8 hex>" (for example "arm64-21.0.1-1a2b3c4d"),
     * so the Java version legitimately contains dots. The generic instance-id validator rejects dots
     * and made Test JVM and Launch fail with "ID runtime tidak valid". Dots are accepted here, but
     * path separators, "..", and leading dots (hidden staging folders) are still rejected; callers
     * additionally verify the canonical parent directory.
     */
    private boolean isSafeRuntimeId(String id) {
        return id != null
                && id.matches("[A-Za-z0-9][A-Za-z0-9._-]{5,95}")
                && !id.contains("..");
    }

    private String sanitizeFileName(String value) {
        String safe = value == null ? "mod.jar" : value.replaceAll("[^A-Za-z0-9._-]", "_");
        if (safe.isEmpty() || safe.equals(".") || safe.equals("..")) safe = "mod.jar";
        if (safe.length() > 120) safe = safe.substring(safe.length() - 120);
        return safe;
    }

    private String normalizeLoader(String loader) {
        String value = cleanLabel(loader, 16).toLowerCase(Locale.ROOT);
        if (value.equals("neoforge")) return "neoforge";
        if (value.equals("quilt")) return "quilt";
        if (value.equals("forge")) return "forge";
        if (value.equals("fabric")) return "fabric";
        return "fabric";
    }

    private String cleanLabel(String value, int max) {
        if (value == null) return "";
        String clean = value.replaceAll("[\\p{Cntrl}]", "").trim();
        return clean.length() > max ? clean.substring(0, max) : clean;
    }

    private String safeMessage(Exception e) {
        String value = e.getMessage();
        return value == null || value.trim().isEmpty() ? e.getClass().getSimpleName() : value;
    }

    private JSONObject message(String value) {
        JSONObject o = new JSONObject();
        try { o.put("message", value); } catch (JSONException ignored) {}
        return o;
    }

    private String success(String message, JSONObject data) {
        JSONObject o = message(message);
        try {
            o.put("ok", true);
            if (data != null) o.put("data", data);
            o.put("state", getInitialData());
        } catch (JSONException ignored) {}
        return o.toString();
    }

    private String error(String message) {
        JSONObject o = message(message);
        try { o.put("ok", false); } catch (JSONException ignored) {}
        return o.toString();
    }

    void shutdown() {
        shuttingDown = true;
        Future<?> login = microsoftLoginFuture;
        if (login != null) login.cancel(true);
        inviteService.shutdown();
        if (gameLaunchActive || AxisGameRuntimeService.isActive(context)) {
            // The foreground game service owns the background lifetime. Do not
            // kill the child JVM just because Android destroys/recreates this UI Activity.
            shutdownRequested = true;
            // Gracefully reject future backend work but let any already-running
            // launch preflight finish; ExecutorService.shutdown() does not interrupt it.
            io.shutdown();
            return;
        }
        closeBackendResources();
    }

    private void completeDeferredShutdown() {
        if (shutdownRequested && !gameLaunchActive && !AxisGameRuntimeService.isActive(context)) {
            closeBackendResources();
        }
    }

    private synchronized void closeBackendResources() {
        if (resourcesClosed || gameLaunchActive || AxisGameRuntimeService.isActive(context)) return;
        resourcesClosed = true;
        AxisNativeEngine.releaseAllGameInput();
        AxisNativeEngine.detachGameHost();
        AxisNativeEngine.stopGameInputIpc();
        io.shutdown();
        try {
            if (!io.awaitTermination(250, TimeUnit.MILLISECONDS)) io.shutdownNow();
        } catch (InterruptedException e) {
            io.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }
}
