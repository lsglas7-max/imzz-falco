package com.imzyyaxis.launcher;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.LinkedHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Builds a Mojang metadata-based launch specification. It does not claim Android native compatibility. */
final class MinecraftLaunchSpecBuilder {
    static final class LaunchSpec {
        final String versionId;
        final String mainClass;
        final String classpath;
        final String nativeLibraryPath;
        final String[] jvmArguments;
        final String[] gameArguments;
        final String username;
        final String uuid;
        final String userType;
        final int requiredJavaMajor;
        final int lwjglMajor;
        final String lwjglVersion;
        final int ignoredDesktopNativeCount;
        final String rendererPreference;
        final int fpsLimit;
        final float renderScale;
        final boolean vsync;

        LaunchSpec(String versionId, String mainClass, String classpath, String nativeLibraryPath, List<String> jvmArguments,
                List<String> gameArguments, String username, String uuid, String userType,
                int requiredJavaMajor, int lwjglMajor, String lwjglVersion, int ignoredDesktopNativeCount, String rendererPreference,
                int fpsLimit, float renderScale, boolean vsync) {
            this.versionId = versionId;
            this.mainClass = mainClass;
            this.classpath = classpath;
            this.nativeLibraryPath = nativeLibraryPath;
            this.jvmArguments = jvmArguments.toArray(new String[0]);
            this.gameArguments = gameArguments.toArray(new String[0]);
            this.username = username;
            this.uuid = uuid;
            this.userType = userType;
            this.requiredJavaMajor = requiredJavaMajor;
            this.lwjglMajor = lwjglMajor;
            this.lwjglVersion = lwjglVersion;
            this.ignoredDesktopNativeCount = ignoredDesktopNativeCount;
            this.rendererPreference = rendererPreference;
            this.fpsLimit = fpsLimit;
            this.renderScale = renderScale;
            this.vsync = vsync;
        }
    }

    private MinecraftLaunchSpecBuilder() { }

    static LaunchSpec build(File gameDir, JSONObject metadata, JSONObject account,
            File nativeLibraryDir, File runtimeNativeDir, int width, int height,
            int minMemoryMb, int maxMemoryMb, String additionalJvmArgs) throws IOException {
        return build(gameDir, metadata, account, nativeLibraryDir, runtimeNativeDir, width, height,
                minMemoryMb, maxMemoryMb, additionalJvmArgs, "");
    }

    static LaunchSpec build(File gameDir, JSONObject metadata, JSONObject account,
            File nativeLibraryDir, File runtimeNativeDir, int width, int height,
            int minMemoryMb, int maxMemoryMb, String additionalJvmArgs,
            String multiplayerServerAddress) throws IOException {
        return build(gameDir, metadata, account, nativeLibraryDir, runtimeNativeDir, width, height,
                minMemoryMb, maxMemoryMb, additionalJvmArgs, multiplayerServerAddress, "auto", 60, 1.0f, true);
    }

    static LaunchSpec build(File gameDir, JSONObject metadata, JSONObject account,
            File nativeLibraryDir, File runtimeNativeDir, int width, int height,
            int minMemoryMb, int maxMemoryMb, String additionalJvmArgs,
            String multiplayerServerAddress, String rendererPreference,
            int fpsLimit, float renderScale, boolean vsync) throws IOException {
        return build(gameDir, metadata, account, nativeLibraryDir, runtimeNativeDir, width, height,
                minMemoryMb, maxMemoryMb, additionalJvmArgs, multiplayerServerAddress,
                rendererPreference, fpsLimit, renderScale, vsync, null);
    }

    static LaunchSpec build(File gameDir, JSONObject metadata, JSONObject account,
            File nativeLibraryDir, File runtimeNativeDir, int width, int height,
            int minMemoryMb, int maxMemoryMb, String additionalJvmArgs,
            String multiplayerServerAddress, String rendererPreference,
            int fpsLimit, float renderScale, boolean vsync, File androidGlfwStubJar) throws IOException {
        if (gameDir == null || metadata == null || nativeLibraryDir == null || runtimeNativeDir == null) {
            throw new IllegalArgumentException("Game metadata and all runtime folders are required.");
        }
        String cleanRenderer = rendererPreference == null ? "auto" : rendererPreference.trim().toLowerCase(Locale.ROOT);
        if (!cleanRenderer.matches("auto|mobileglues|gl4es")) {
            throw new IllegalArgumentException("Renderer preference is not supported by the AXIS profile.");
        }
        if (!(fpsLimit == 30 || fpsLimit == 45 || fpsLimit == 60 || fpsLimit == 90
                || fpsLimit == 120 || fpsLimit == 144 || fpsLimit == 165 || fpsLimit == 240)) {
            throw new IllegalArgumentException("FPS cap is outside the supported AXIS profile values.");
        }
        if (!(renderScale >= 0.50f && renderScale <= 1.00f)
                || Math.abs(renderScale * 100.0f - Math.round(renderScale * 100.0f)) > 0.001f
                || Math.round(renderScale * 100.0f) % 5 != 0) {
            throw new IllegalArgumentException("Render scale must be 50–100 percent in 5 percent steps.");
        }
        if (!gameDir.isDirectory()) throw new IOException("Minecraft game directory is missing.");
        if (!nativeLibraryDir.isDirectory()) throw new IOException("Android native library directory is missing.");
        ResolvedMetadata resolvedMetadata = resolveInheritedMetadata(gameDir, metadata);
        metadata = resolvedMetadata.metadata;
        String versionId = requiredText(metadata, "id");
        String clientVersionId = resolvedMetadata.clientVersionId;
        validateVersionId(versionId);
        validateVersionId(clientVersionId);
        File versionsRoot = new File(gameDir, "versions").getCanonicalFile();
        File versionDir = new File(versionsRoot, versionId).getCanonicalFile();
        if (!isDescendant(versionDir, versionsRoot)) {
            throw new SecurityException("Version directory escaped the versions directory.");
        }
        File clientVersionDir = new File(versionsRoot, clientVersionId).getCanonicalFile();
        if (!isDescendant(clientVersionDir, versionsRoot)) {
            throw new SecurityException("Inherited client directory escaped the versions directory.");
        }
        File clientJar = new File(clientVersionDir, clientVersionId + ".jar");
        if (!isValidJarArchive(clientJar)) throw new IOException("Minecraft base client JAR is missing, empty or corrupt: " + clientJar.getName());
        if (!runtimeNativeDir.isDirectory() && !runtimeNativeDir.mkdirs()) throw new IOException("Android game native directory cannot be created.");

        String username = account == null ? "AxisGuest" : account.optString("name", "").trim();
        if (username.isEmpty()) username = "AxisGuest";
        if (!username.matches("[A-Za-z0-9_]{1,16}")) throw new IllegalArgumentException("Minecraft username is invalid.");
        String uuid = account == null ? "" : account.optString("id", "").replace("-", "");
        if (!uuid.matches("(?i)[0-9a-f]{32}")) uuid = offlineUuid(username);
        String accessToken = account == null ? "0" : account.optString("accessToken", "").trim();
        if (accessToken.isEmpty()) accessToken = "0";
        String userType = account == null ? "legacy" : account.optString("userType", "").trim();
        if (userType.isEmpty()) userType = "legacy";
        String xuid = account == null ? "" : account.optString("xuid", "");
        String clientId = account == null ? "" : account.optString("clientId", "");

        JSONObject assets = metadata.optJSONObject("assetIndex");
        String assetIndex = assets == null ? metadata.optString("assets", "legacy") : assets.optString("id", "legacy");
        if (!assetIndex.matches("[A-Za-z0-9._+-]{1,128}") || ".".equals(assetIndex) || "..".equals(assetIndex)) {
            throw new SecurityException("Minecraft asset index ID contains an unsafe path component.");
        }
        File assetsDir = new File(gameDir, "assets").getCanonicalFile();
        File assetIndexesDir = new File(assetsDir, "indexes").getCanonicalFile();
        File assetIndexFile = new File(assetIndexesDir, assetIndex + ".json").getCanonicalFile();
        if (!isDescendant(assetIndexFile, assetIndexesDir)) {
            throw new SecurityException("Asset index escaped the indexes directory.");
        }
        if (!assetIndexFile.isFile()) throw new IOException("Minecraft asset index is missing: " + assetIndex);

        String resolvedLwjglVersion = requiredLwjglVersion(metadata);
        int resolvedLwjglMajor = requiredLwjglMajor(clientVersionId);
        if (androidGlfwStubJar != null) {
            if (resolvedLwjglMajor != 3 || !"3.3.3".equals(resolvedLwjglVersion)) {
                throw new IllegalArgumentException("Android GLFW backend AXIS hanya dibangun untuk LWJGL 3.3.3.");
            }
            if (!androidGlfwStubJar.isFile()) throw new IOException("Amethyst Android GLFW stub JAR belum dipasang.");
            try (java.util.zip.ZipFile stub = new java.util.zip.ZipFile(androidGlfwStubJar)) {
                if (stub.getEntry("org/lwjgl/glfw/GLFW.class") == null
                        || stub.getEntry("org/lwjgl/glfw/CallbackBridge.class") == null) {
                    throw new IOException("Amethyst GLFW stub JAR tidak memiliki kelas GLFW/CallbackBridge.");
                }
            }
        }
        LinkedHashSet<String> classpathEntries = new LinkedHashSet<>();
        classpathEntries.add(clientJar.getCanonicalPath());
        if (androidGlfwStubJar != null) classpathEntries.add(androidGlfwStubJar.getCanonicalPath());
        JSONArray libraries = metadata.optJSONArray("libraries");
        int ignoredNatives = 0;
        if (libraries != null) {
            File librariesRoot = new File(gameDir, "libraries").getCanonicalFile();
            for (int i = 0; i < libraries.length(); i++) {
                JSONObject library = libraries.optJSONObject(i);
                if (library == null || !rulesAllow(library.optJSONArray("rules"), false)) continue;
                String libraryCoordinate = library.optString("name", "");
                if (androidGlfwStubJar != null && libraryCoordinate.startsWith("org.lwjgl:lwjgl-glfw:")) {
                    // Replace the desktop GLFW Java module with the Android-compatible upstream stub.
                    continue;
                }
                if (library.has("natives") || (library.optJSONObject("downloads") != null
                        && library.optJSONObject("downloads").optJSONObject("classifiers") != null)) ignoredNatives++;
                JSONObject downloads = library.optJSONObject("downloads");
                JSONObject artifact = downloads == null ? null : downloads.optJSONObject("artifact");
                String relative = artifact == null
                        ? mavenArtifactPath(libraryCoordinate)
                        : safeRelative(artifact.optString("path", ""));
                if (relative.isEmpty() || !relative.endsWith(".jar")) continue;
                File jar = new File(librariesRoot, relative).getCanonicalFile();
                if (!jar.getPath().startsWith(librariesRoot.getPath() + File.separator)) throw new SecurityException("Library path escaped the libraries directory.");
                if (!isValidJarArchive(jar)) throw new IOException("Required Minecraft library is missing, empty or corrupt: " + relative);
                classpathEntries.add(jar.getCanonicalPath());
            }
        }

        StringBuilder classpath = new StringBuilder();
        for (String entry : classpathEntries) {
            if (classpath.length() > 0) classpath.append(File.pathSeparatorChar);
            classpath.append(entry);
        }

        Map<String, String> placeholders = new java.util.HashMap<>();
        placeholders.put("auth_player_name", username);
        placeholders.put("version_name", versionId);
        placeholders.put("game_directory", gameDir.getCanonicalPath());
        placeholders.put("assets_root", assetsDir.getCanonicalPath());
        placeholders.put("assets_index_name", assetIndex);
        placeholders.put("auth_uuid", uuid);
        placeholders.put("auth_access_token", accessToken);
        placeholders.put("user_type", userType);
        placeholders.put("version_type", metadata.optString("type", "release"));
        placeholders.put("launcher_name", "IMZYY AXIS");
        placeholders.put("launcher_version", BuildConfig.VERSION_NAME);
        placeholders.put("natives_directory", runtimeNativeDir.getCanonicalPath());
        placeholders.put("library_directory", new File(gameDir, "libraries").getCanonicalPath());
        placeholders.put("classpath", classpath.toString());
        placeholders.put("classpath_separator", String.valueOf(File.pathSeparatorChar));
        placeholders.put("resolution_width", String.valueOf(Math.max(320, width)));
        placeholders.put("resolution_height", String.valueOf(Math.max(240, height)));
        placeholders.put("clientid", clientId);
        placeholders.put("auth_xuid", xuid);
        placeholders.put("user_properties", "{}");
        placeholders.put("profile_properties", "{}");
        placeholders.put("auth_session", accessToken);
        placeholders.put("quickPlayPath", "");
        placeholders.put("quickPlaySingleplayer", "");
        String cleanMultiplayerAddress = validateServerAddress(multiplayerServerAddress);
        placeholders.put("quickPlayMultiplayer", cleanMultiplayerAddress);
        placeholders.put("quickPlayRealms", "");

        List<String> gameArguments = new ArrayList<>();
        JSONObject arguments = metadata.optJSONObject("arguments");
        if (arguments != null && arguments.optJSONArray("game") != null) {
            appendArgumentNodes(gameArguments, arguments.optJSONArray("game"), placeholders, true);
        } else {
            String legacy = metadata.optString("minecraftArguments", "");
            for (String token : shellSplit(legacy)) gameArguments.add(expand(token, placeholders));
        }
        if (!cleanMultiplayerAddress.isEmpty()
                && !gameArguments.contains("--quickPlayMultiplayer")) {
            String[] hostPort = splitServerAddress(cleanMultiplayerAddress);
            gameArguments.add("--server");
            gameArguments.add(hostPort[0]);
            gameArguments.add("--port");
            gameArguments.add(hostPort[1]);
        }
        JSONObject logging = metadata.optJSONObject("logging");
        JSONObject clientLogging = logging == null ? null : logging.optJSONObject("client");
        JSONObject loggingFile = clientLogging == null ? null : clientLogging.optJSONObject("file");
        if (clientLogging != null) {
            String argument = clientLogging.optString("argument", "");
            String fileId = loggingFile == null ? "client" : loggingFile.optString("id", "client");
            if (!fileId.matches("[A-Za-z0-9._+-]{1,128}") || fileId.contains("..")) {
                throw new SecurityException("Minecraft logging configuration ID is invalid.");
            }
            File loggingDir = new File(gameDir, "assets/log_configs").getCanonicalFile();
            File loggingConfig = new File(loggingDir, fileId).getCanonicalFile();
            if (!isDescendant(loggingConfig, loggingDir)) {
                throw new SecurityException("Logging configuration escaped the log_configs directory.");
            }
            placeholders.put("path", loggingConfig.getAbsolutePath());
            if (!argument.isEmpty() && loggingConfig.isFile()) gameArguments.add(expand(argument, placeholders));
        }

        List<String> jvmArguments = new ArrayList<>();
        jvmArguments.add("-Xms" + Math.max(256, minMemoryMb) + "M");
        jvmArguments.add("-Xmx" + Math.max(Math.max(512, minMemoryMb), maxMemoryMb) + "M");
        JSONArray jvmNodes = arguments == null ? null : arguments.optJSONArray("jvm");
        List<String> metadataJvmArguments = new ArrayList<>();
        appendArgumentNodes(metadataJvmArguments, jvmNodes, placeholders, false);
        appendManagedSafeJvmArguments(jvmArguments, metadataJvmArguments);
        for (String token : shellSplit(additionalJvmArgs == null ? "" : additionalJvmArgs)) {
            if (isManagedJvmOption(token)) throw new IllegalArgumentException("Classpath, launcher agent, and native-library JVM options are managed by AXIS: " + token);
            jvmArguments.add(token);
        }
        // AxisJvmHost owns both java.library.path and org.lwjgl.librarypath when
        // it assembles the embedded child-JVM command. Do not duplicate a path
        // derived from untrusted version metadata here.
        jvmArguments.add("-Dorg.lwjgl.system.SharedLibraryExtractPath=" + runtimeNativeDir.getCanonicalPath());
        int lwjglMajor = resolvedLwjglMajor;
        String lwjglVersion = resolvedLwjglVersion;
        if ((lwjglMajor == 2) != lwjglVersion.startsWith("2.")) {
            throw new IllegalArgumentException("Minecraft metadata LWJGL version does not match the supported major-version matrix.");
        }
        jvmArguments.add("-Daxis.launch.lwjglMajor=" + lwjglMajor);
        jvmArguments.add("-Daxis.launch.lwjglVersion=" + lwjglVersion);
        if (lwjglMajor == 3) {
            // The pinned Android/Bionic LWJGL build does not ship jemalloc.
            // Match Amethyst's Android runtime policy and use the system allocator.
            jvmArguments.add("-Dorg.lwjgl.system.allocator=system");
        }
        if (androidGlfwStubJar != null) {
            jvmArguments.add("-Dglfwstub.windowWidth=" + Math.max(1, width));
            jvmArguments.add("-Dglfwstub.windowHeight=" + Math.max(1, height));
            jvmArguments.add("-Dglfwstub.initEgl=false");
            jvmArguments.add("-Daxis.launch.androidBackend=amethyst-pojavexec");
        }
        jvmArguments.add("-Daxis.launch.rendererPreference=" + cleanRenderer);
        jvmArguments.add("-Daxis.launch.gl4esLibrary=" + new File(nativeLibraryDir, "libng_gl4es.so").getCanonicalPath());
        jvmArguments.add("-Daxis.launch.fpsLimit=" + fpsLimit);
        jvmArguments.add("-Daxis.launch.renderScale=" + String.format(Locale.ROOT, "%.2f", renderScale));
        jvmArguments.add("-Daxis.launch.vsync=" + (vsync ? "true" : "false"));
        jvmArguments.add("-Dfile.encoding=UTF-8");

        String mainClass = requiredText(metadata, "mainClass");
        if (!mainClass.matches("[A-Za-z_$][A-Za-z0-9_$]*(\\.[A-Za-z_$][A-Za-z0-9_$]*)*")) {
            throw new IllegalArgumentException("Minecraft main class name is invalid.");
        }
        int javaMajor = MinecraftRuntimeProfile.requiredJavaMajor(clientVersionId, metadata);
        return new LaunchSpec(versionId, mainClass, classpath.toString(), nativeLibraryDir.getCanonicalPath(), jvmArguments,
                gameArguments, username, uuid, userType, javaMajor, lwjglMajor, lwjglVersion, ignoredNatives,
                cleanRenderer, fpsLimit, renderScale, vsync);
    }

    private static final int MAX_INHERITANCE_DEPTH = 12;

    static final class ResolvedMetadata {
        final JSONObject metadata;
        final String clientVersionId;

        ResolvedMetadata(JSONObject metadata, String clientVersionId) {
            this.metadata = metadata;
            this.clientVersionId = clientVersionId;
        }
    }

    /**
     * Resolves the version inheritance chain used by Fabric/Quilt and installer-generated
     * Forge/NeoForge profiles. The leaf keeps its id/mainClass while inheriting the base
     * client JAR, assets, Java requirement, logging and Mojang libraries.
     */
    static ResolvedMetadata resolveInheritedMetadata(File gameDir, JSONObject leaf) throws IOException {
        if (gameDir == null || leaf == null) throw new IllegalArgumentException("Game directory and version metadata are required.");
        File versionsRoot = new File(gameDir, "versions").getCanonicalFile();
        Set<String> visited = new LinkedHashSet<>();
        JSONObject merged = resolveMetadataNode(versionsRoot, leaf, visited, 0);
        String clientVersionId = leaf.optString("id", "").trim();
        JSONObject cursor = leaf;
        int depth = 0;
        while (cursor.has("inheritsFrom")) {
            if (++depth > MAX_INHERITANCE_DEPTH) throw new IOException("Minecraft version inheritance exceeds the safe depth limit.");
            clientVersionId = cursor.optString("inheritsFrom", "").trim();
            validateVersionId(clientVersionId);
            File parentFile = versionMetadataFile(versionsRoot, clientVersionId);
            if (!parentFile.isFile()) throw new IOException("Inherited Minecraft metadata is missing: " + clientVersionId + ".json");
            cursor = readMetadata(parentFile);
        }
        return new ResolvedMetadata(merged, clientVersionId);
    }

    private static JSONObject resolveMetadataNode(File versionsRoot, JSONObject node,
            Set<String> visited, int depth) throws IOException {
        if (depth > MAX_INHERITANCE_DEPTH) throw new IOException("Minecraft version inheritance exceeds the safe depth limit.");
        String id = requiredText(node, "id");
        validateVersionId(id);
        if (!visited.add(id)) throw new IOException("Minecraft version inheritance cycle detected at " + id + ".");
        JSONObject merged;
        String parentId = node.optString("inheritsFrom", "").trim();
        if (parentId.isEmpty()) {
            merged = cloneJson(node);
        } else {
            validateVersionId(parentId);
            File parentFile = versionMetadataFile(versionsRoot, parentId);
            if (!parentFile.isFile()) throw new IOException("Inherited Minecraft metadata is missing: " + parentId + ".json");
            JSONObject parent = readMetadata(parentFile);
            String actualParentId = requiredText(parent, "id");
            if (!parentId.equals(actualParentId)) throw new IOException("Inherited metadata ID does not match its directory: " + parentId + ".");
            JSONObject resolvedParent = resolveMetadataNode(versionsRoot, parent, visited, depth + 1);
            merged = mergeMetadata(resolvedParent, node);
        }
        visited.remove(id);
        return merged;
    }

    private static File versionMetadataFile(File versionsRoot, String versionId) throws IOException {
        File directory = new File(versionsRoot, versionId).getCanonicalFile();
        if (!isDescendant(directory, versionsRoot)) throw new SecurityException("Inherited version directory escaped versions root.");
        File metadata = new File(directory, versionId + ".json").getCanonicalFile();
        if (!isDescendant(metadata, versionsRoot)) throw new SecurityException("Inherited version metadata escaped versions root.");
        return metadata;
    }

    private static JSONObject readMetadata(File file) throws IOException {
        if (file.length() <= 0 || file.length() > 8L * 1024L * 1024L) throw new IOException("Inherited metadata size is invalid: " + file.getName());
        try (java.io.FileInputStream input = new java.io.FileInputStream(file);
             java.io.ByteArrayOutputStream output = new java.io.ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int count;
            while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
            return new JSONObject(new String(output.toByteArray(), StandardCharsets.UTF_8));
        } catch (org.json.JSONException error) {
            throw new IOException("Inherited metadata JSON is invalid: " + file.getName(), error);
        }
    }

    private static JSONObject mergeMetadata(JSONObject parent, JSONObject child) throws IOException {
        JSONObject merged = cloneJson(parent);
        Iterator<String> keys = child.keys();
        while (keys.hasNext()) {
            String key = keys.next();
            Object childValue = child.opt(key);
            if ("libraries".equals(key) && childValue instanceof JSONArray) {
                safePut(merged, key, mergeLibraries(parent.optJSONArray(key), (JSONArray) childValue));
            } else if ("arguments".equals(key) && childValue instanceof JSONObject) {
                safePut(merged, key, mergeArguments(parent.optJSONObject(key), (JSONObject) childValue));
            } else if ("minecraftArguments".equals(key) && childValue instanceof String) {
                String parentArgs = parent.optString(key, "").trim();
                String childArgs = ((String) childValue).trim();
                safePut(merged, key, parentArgs.isEmpty() ? childArgs : childArgs.isEmpty() ? parentArgs : parentArgs + " " + childArgs);
            } else {
                safePut(merged, key, childValue);
            }
        }
        merged.remove("inheritsFrom");
        return merged;
    }

    private static JSONArray mergeLibraries(JSONArray parent, JSONArray child) {
        LinkedHashMap<String, Object> byCoordinate = new LinkedHashMap<>();
        appendLibraries(byCoordinate, parent);
        appendLibraries(byCoordinate, child);
        JSONArray result = new JSONArray();
        for (Object value : byCoordinate.values()) safePut(result, value);
        return result;
    }

    private static void appendLibraries(LinkedHashMap<String, Object> output, JSONArray libraries) {
        if (libraries == null) return;
        for (int i = 0; i < libraries.length(); i++) {
            Object value = libraries.opt(i);
            if (!(value instanceof JSONObject)) continue;
            JSONObject library = (JSONObject) value;
            String coordinate = library.optString("name", "").trim();
            String key = coordinate.isEmpty() ? library.toString() : coordinate;
            output.put(key, value); // child entry replaces the parent entry at the same coordinate
        }
    }

    private static JSONObject mergeArguments(JSONObject parent, JSONObject child) {
        JSONObject result = parent == null ? new JSONObject() : cloneJson(parent);
        Iterator<String> keys = child.keys();
        while (keys.hasNext()) {
            String key = keys.next();
            Object value = child.opt(key);
            if (("game".equals(key) || "jvm".equals(key)) && value instanceof JSONArray) {
                JSONArray combined = new JSONArray();
                JSONArray inherited = result.optJSONArray(key);
                if (inherited != null) for (int i = 0; i < inherited.length(); i++) safePut(combined, inherited.opt(i));
                JSONArray additions = (JSONArray) value;
                for (int i = 0; i < additions.length(); i++) safePut(combined, additions.opt(i));
                safePut(result, key, combined);
            } else {
                safePut(result, key, value);
            }
        }
        return result;
    }

    private static void safePut(JSONObject target, String key, Object value) {
        try { target.put(key, value); }
        catch (org.json.JSONException error) { throw new IllegalArgumentException("Unable to merge Minecraft metadata field " + key + ".", error); }
    }

    private static void safePut(JSONArray target, Object value) {
        try { target.put(value); }
        catch (org.json.JSONException error) { throw new IllegalArgumentException("Unable to merge Minecraft metadata arguments.", error); }
    }

    private static JSONObject cloneJson(JSONObject source) {
        if (source == null) return new JSONObject();
        try {
            return new JSONObject(source.toString());
        } catch (org.json.JSONException error) {
            throw new IllegalArgumentException("Minecraft version metadata cannot be copied safely.", error);
        }
    }

    private static void validateVersionId(String versionId) {
        if (versionId == null || !versionId.matches("[A-Za-z0-9._+-]{1,128}")
                || ".".equals(versionId) || "..".equals(versionId)) {
            throw new SecurityException("Minecraft version ID contains an unsafe path component.");
        }
    }

    static Set<String> requiredLwjglModules(JSONObject metadata) {
        if (metadata == null) throw new IllegalArgumentException("Minecraft metadata is required to resolve LWJGL modules.");
        return requiredLwjglModules(metadata, requiredText(metadata, "id"));
    }

    static Set<String> requiredLwjglModules(JSONObject metadata, String baseVersionId) {
        if (metadata == null) throw new IllegalArgumentException("Minecraft metadata is required to resolve LWJGL modules.");
        int major = requiredLwjglMajor(baseVersionId);
        LinkedHashSet<String> modules = new LinkedHashSet<>();
        if (major == 3) {
            modules.add("core");
            // The app's Android libglfw.so is built separately from the LWJGL
            // native bundle. The Mojang org.lwjgl.glfw Java/JNI replacement
            // is a separate runtime gate and must be verified before Play is ready.
            modules.add("opengl");
            modules.add("openal");
        } else {
            modules.add("core");
            modules.add("lwjgl2-gl");
            modules.add("lwjgl2-input");
        }
        JSONArray libraries = metadata.optJSONArray("libraries");
        if (libraries != null) {
            for (int i = 0; i < libraries.length(); i++) {
                JSONObject library = libraries.optJSONObject(i);
                if (library == null) continue;
                String[] coordinate = library.optString("name", "").trim().split(":");
                if (coordinate.length < 3 || !coordinate[0].startsWith("org.lwjgl")) continue;
                String artifact = coordinate[1];
                String role = null;
                if ("lwjgl".equals(artifact)) role = "core";
                else if (major == 3 && artifact.startsWith("lwjgl-")) role = artifact.substring("lwjgl-".length());
                // Keep every Mojang-declared LWJGL artifact as a logical module.
                // AndroidLwjglNativeBundleManager separately filters GLFW/OpenAL
                // from the JNI bundle requirements because AXIS supplies Android
                // libglfw.so and libopenal.so as platform libraries.
                if (role != null && role.matches("[a-z0-9_-]{1,32}")) modules.add(role);
            }
        }
        return modules;
    }

    static String requiredLwjglVersion(JSONObject metadata) {
        if (metadata == null) throw new IllegalArgumentException("Minecraft metadata is required to resolve the exact LWJGL version.");
        JSONArray libraries = metadata.optJSONArray("libraries");
        if (libraries == null) throw new IllegalArgumentException("Minecraft metadata does not declare LWJGL libraries.");
        String resolved = null;
        for (int i = 0; i < libraries.length(); i++) {
            JSONObject library = libraries.optJSONObject(i);
            if (library == null) continue;
            String coordinate = library.optString("name", "").trim();
            String[] parts = coordinate.split(":");
            if (parts.length < 3 || !parts[0].startsWith("org.lwjgl") || !parts[1].startsWith("lwjgl")) continue;
            String candidate = parts[2];
            if (!candidate.matches("[0-9]+\\.[0-9]+(?:\\.[0-9]+)?(?:[-+][A-Za-z0-9.-]+)?")) continue;
            if (resolved != null && !resolved.equals(candidate)) {
                throw new IllegalArgumentException("Minecraft metadata declares conflicting LWJGL versions: " + resolved + " and " + candidate);
            }
            resolved = candidate;
        }
        if (resolved == null) throw new IllegalArgumentException("Exact LWJGL version is missing from Minecraft metadata; AXIS will not choose an unverified native bundle.");
        return resolved;
    }

    static int requiredLwjglMajor(String versionId) {
        if (versionId == null) throw new IllegalArgumentException("Minecraft version ID is required for LWJGL selection.");
        java.util.regex.Matcher release = java.util.regex.Pattern
                .compile("^1\\.(\\d+)(?:\\.|[-+]|$)").matcher(versionId);
        if (release.find()) {
            int minor;
            try { minor = Integer.parseInt(release.group(1)); }
            catch (NumberFormatException error) { throw new IllegalArgumentException("Minecraft minor version is invalid."); }
            return minor <= 12 ? 2 : 3;
        }
        java.util.regex.Matcher snapshot = java.util.regex.Pattern
                .compile("^(\\d{2})w(\\d{2})[a-z]?$", java.util.regex.Pattern.CASE_INSENSITIVE).matcher(versionId);
        if (snapshot.matches()) {
            int year = Integer.parseInt(snapshot.group(1));
            int week = Integer.parseInt(snapshot.group(2));
            return year > 18 || (year == 18 && week >= 43) ? 3 : 2;
        }
        throw new IllegalArgumentException("Minecraft version format is not recognized for the LWJGL 2/3 runtime matrix: " + versionId);
    }

    static String validateServerAddressForLauncher(String value) {
        return validateServerAddress(value);
    }

    private static String validateServerAddress(String value) {
        if (value == null || value.trim().isEmpty()) return "";
        String clean = value.trim();
        String[] hostPort = splitServerAddress(clean);
        int port;
        try { port = Integer.parseInt(hostPort[1]); }
        catch (NumberFormatException error) { throw new IllegalArgumentException("Port server tujuan tidak valid."); }
        if (port < 1 || port > 65535) throw new IllegalArgumentException("Port server tujuan harus 1–65535.");
        return hostPort[0] + ":" + port;
    }

    private static String[] splitServerAddress(String value) {
        if (value == null) throw new IllegalArgumentException("Alamat server kosong.");
        String clean = value.trim();
        int colon = clean.lastIndexOf(':');
        if (colon <= 0 || colon == clean.length() - 1) {
            throw new IllegalArgumentException("Alamat server harus berbentuk host:port.");
        }
        String host = clean.substring(0, colon).trim();
        String port = clean.substring(colon + 1).trim();
        boolean validHost = host.matches("[A-Za-z0-9.-]{1,253}")
                || host.matches("\\[[0-9A-Fa-f:]{2,45}\\]");
        if (!validHost || host.startsWith(".") || host.endsWith(".") || host.contains("..")) {
            throw new IllegalArgumentException("Host server tujuan tidak valid.");
        }
        if (!port.matches("[0-9]{1,5}")) throw new IllegalArgumentException("Port server tujuan tidak valid.");
        return new String[]{host, port};
    }

    private static void appendArgumentNodes(List<String> out, JSONArray nodes,
            Map<String, String> placeholders, boolean includeFeatures) {
        if (nodes == null) return;
        for (int i = 0; i < nodes.length(); i++) {
            Object node = nodes.opt(i);
            if (node instanceof String) {
                out.add(expand((String) node, placeholders));
            } else if (node instanceof JSONObject) {
                JSONObject item = (JSONObject) node;
                if (!rulesAllow(item.optJSONArray("rules"), includeFeatures)) continue;
                Object value = item.opt("value");
                if (value instanceof String) out.add(expand((String) value, placeholders));
                else if (value instanceof JSONArray) {
                    JSONArray values = (JSONArray) value;
                    for (int j = 0; j < values.length(); j++) {
                        String token = values.optString(j, "");
                        if (!token.isEmpty()) out.add(expand(token, placeholders));
                    }
                }
            }
        }
    }

    private static void appendManagedSafeJvmArguments(List<String> output, List<String> metadataArguments) {
        boolean skipNext = false;
        for (String token : metadataArguments) {
            if (skipNext) { skipNext = false; continue; }
            if ("-cp".equals(token) || "-classpath".equals(token) || "--class-path".equals(token)) {
                skipNext = true;
                continue;
            }
            if (isManagedJvmOption(token)) continue;
            output.add(token);
        }
        if (skipNext) throw new IllegalArgumentException("Minecraft metadata has a classpath option without a value.");
    }

    private static boolean rulesAllow(JSONArray rules, boolean featuresEnabled) {
        if (rules == null || rules.length() == 0) return true;
        boolean allowed = false;
        for (int i = 0; i < rules.length(); i++) {
            JSONObject rule = rules.optJSONObject(i);
            if (rule == null) continue;
            JSONObject os = rule.optJSONObject("os");
            if (os != null) {
                String name = os.optString("name", "");
                String arch = os.optString("arch", "");
                if (!name.isEmpty() && !"linux".equalsIgnoreCase(name)) continue;
                if (!arch.isEmpty() && !"aarch64".equalsIgnoreCase(arch) && !"arm64".equalsIgnoreCase(arch)) continue;
            }
            JSONObject featureSet = rule.optJSONObject("features");
            if (featureSet != null && featureSet.length() > 0) {
                boolean match = true;
                java.util.Iterator<String> keys = featureSet.keys();
                while (keys.hasNext()) {
                    String key = keys.next();
                    boolean actual = featuresEnabled && ("has_custom_resolution".equals(key) || "is_demo_user".equals(key) && false);
                    if (featureSet.optBoolean(key) != actual) { match = false; break; }
                }
                if (!match) continue;
            }
            allowed = "allow".equalsIgnoreCase(rule.optString("action", "disallow"));
        }
        return allowed;
    }

    private static String expand(String value, Map<String, String> replacements) {
        String result = value;
        for (Map.Entry<String, String> entry : replacements.entrySet()) {
            result = result.replace("${" + entry.getKey() + "}", entry.getValue());
        }
        if (result.contains("${")) throw new IllegalArgumentException("Metadata contains an unsupported launch placeholder: " + result);
        return result;
    }

    private static String requiredText(JSONObject object, String key) {
        String value = object.optString(key, "").trim();
        if (value.isEmpty()) throw new IllegalArgumentException("Minecraft metadata is missing " + key + ".");
        return value;
    }

    private static String mavenArtifactPath(String coordinate) {
        if (coordinate == null || coordinate.trim().isEmpty()) return "";
        String clean = coordinate.trim();
        String extension = "jar";
        int at = clean.lastIndexOf('@');
        if (at >= 0) { extension = clean.substring(at + 1); clean = clean.substring(0, at); }
        String[] parts = clean.split(":", -1);
        if (parts.length < 3 || parts.length > 4) return "";
        String group = parts[0], artifact = parts[1], version = parts[2];
        String classifier = parts.length == 4 ? parts[3] : "";
        if (classifier.toLowerCase(Locale.ROOT).startsWith("natives-")) return "";
        if (!group.matches("[A-Za-z0-9_.-]{1,200}") || !artifact.matches("[A-Za-z0-9_.+-]{1,120}")
                || !version.matches("[A-Za-z0-9_.+-]{1,120}")
                || (!classifier.isEmpty() && !classifier.matches("[A-Za-z0-9_.+-]{1,120}"))
                || !extension.matches("[A-Za-z0-9]{1,8}")) return "";
        String file = artifact + "-" + version + (classifier.isEmpty() ? "" : "-" + classifier) + "." + extension;
        return group.replace('.', '/') + "/" + artifact + "/" + version + "/" + file;
    }

    private static String safeRelative(String value) {
        if (value == null || value.isEmpty() || value.startsWith("/") || value.indexOf('\\') >= 0) return "";
        String normalized = value.replace('\\', '/');
        for (String part : normalized.split("/")) if (part.equals("..") || part.equals(".")) return "";
        return normalized;
    }

    private static boolean isManagedJvmOption(String token) {
        String value = token.toLowerCase(Locale.ROOT);
        return value.equals("-cp") || value.equals("-classpath") || value.equals("--class-path")
                || value.equals("-jar") || value.equals("-m") || value.equals("--module")
                || value.startsWith("-javaagent:") || value.startsWith("-agentlib:")
                || value.startsWith("-djava.library.path=") || value.startsWith("-djava.class.path=")
                || value.startsWith("-dorg.lwjgl.librarypath=")
                || value.startsWith("-dorg.lwjgl.opengl.libname=")
                || value.startsWith("-dorg.lwjgl.openal.libname=")
                || value.startsWith("-dorg.lwjgl.system.sharedlibraryextractpath=");
    }

    private static boolean isValidJarArchive(File file) {
        if (file == null || !file.isFile() || file.length() < 22L) return false;
        try (java.util.zip.ZipFile archive = new java.util.zip.ZipFile(file)) {
            return archive.size() > 0;
        } catch (IOException ignored) {
            return false;
        }
    }

    private static boolean isDescendant(File child, File parent) {
        String parentPath = parent.getAbsolutePath();
        String childPath = child.getAbsolutePath();
        return childPath.startsWith(parentPath + File.separator);
    }

    private static String offlineUuid(String username) {
        return UUID.nameUUIDFromBytes(("OfflinePlayer:" + username).getBytes(StandardCharsets.UTF_8))
                .toString().replace("-", "");
    }

    static List<String> shellSplit(String commandLine) {
        List<String> tokens = new ArrayList<>();
        if (commandLine == null || commandLine.trim().isEmpty()) return tokens;
        StringBuilder current = new StringBuilder();
        char quote = 0;
        boolean escaping = false;
        for (int i = 0; i < commandLine.length(); i++) {
            char c = commandLine.charAt(i);
            if (escaping) { current.append(c); escaping = false; continue; }
            if (c == '\\') { escaping = true; continue; }
            if (quote != 0) {
                if (c == quote) quote = 0;
                else current.append(c);
            } else if (c == '\'' || c == '"') quote = c;
            else if (Character.isWhitespace(c)) {
                if (current.length() > 0) { tokens.add(current.toString()); current.setLength(0); }
            } else current.append(c);
        }
        if (escaping) current.append('\\');
        if (quote != 0) throw new IllegalArgumentException("Minecraft launch metadata contains an unclosed quote.");
        if (current.length() > 0) tokens.add(current.toString());
        return tokens;
    }
}
