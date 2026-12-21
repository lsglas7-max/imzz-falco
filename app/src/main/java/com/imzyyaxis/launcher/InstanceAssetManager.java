package com.imzyyaxis.launcher;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;

/** Secure per-instance imports and assets. Does not execute mod or shader code. */
final class InstanceAssetManager {
    private static final long MAX_SOURCE_BYTES = 500L * 1024L * 1024L;
    private static final long MAX_EXTRACTED_BYTES = 700L * 1024L * 1024L;
    private static final long MAX_SINGLE_FILE_BYTES = 250L * 1024L * 1024L;
    private static final int MAX_ARCHIVE_ENTRIES = 6000;
    private static final String USER_AGENT = "IMZYY-AXIS-LAUNCHER/1.5.0";

    private final Context context;

    InstanceAssetManager(Context context) {
        this.context = context.getApplicationContext();
    }

    JSONObject importModPackage(Uri uri, File instanceDir) throws Exception {
        ensureInstance(instanceDir);
        File staging = new File(instanceDir, ".axis-mod-import-" + UUID.randomUUID());
        if (!staging.mkdirs()) throw new IllegalStateException("Folder staging mod tidak dapat dibuat.");
        File source = new File(staging, "source.bin");
        try {
            copyUri(uri, source, MAX_SOURCE_BYTES);
            int imported = 0;
            long bytes = 0;
            ArrayList<File> stagedJars = new ArrayList<>();
            ArrayList<String> stagedNames = new ArrayList<>();
            ArrayList<File> committedFiles = new ArrayList<>();
            File modsDir = new File(instanceDir, "mods");
            ensureDirectory(modsDir);
            try (ZipFile zip = new ZipFile(source)) {
                if (zip.getEntry("modrinth.index.json") != null) {
                    throw new IllegalArgumentException("File ini adalah .mrpack. Gunakan tombol Import .mrpack agar manifest, hash, dan overrides diproses.");
                }
                if (looksLikeModJar(zip) || displayName(uri, "").toLowerCase(Locale.ROOT).endsWith(".jar")) {
                    if (source.length() > MAX_SINGLE_FILE_BYTES) throw new IllegalStateException("File JAR tunggal melewati batas 250 MB.");
                    validateModJar(source);
                    File out = new File(staging, "single.jar");
                    Files.copy(source.toPath(), out.toPath(), StandardCopyOption.REPLACE_EXISTING);
                    bytes += out.length();
                    String jarName = safeName(displayName(uri, "imported-mod.jar"));
                    if (!jarName.toLowerCase(Locale.ROOT).endsWith(".jar")) jarName += ".jar";
                    stagedJars.add(out);
                    stagedNames.add(jarName);
                    imported = 1;
                } else {
                    int entries = 0;
                    byte[] buffer = new byte[32768];
                    for (ZipEntry entry : java.util.Collections.list(zip.entries())) {
                        if (++entries > MAX_ARCHIVE_ENTRIES) throw new IllegalStateException("ZIP memiliki terlalu banyak entry.");
                        String path = safeArchivePath(entry.getName());
                        if (entry.isDirectory() || !path.toLowerCase(Locale.ROOT).endsWith(".jar")) continue;
                        if (entry.getSize() > MAX_SINGLE_FILE_BYTES) throw new IllegalStateException("Salah satu JAR melewati batas 250 MB.");
                        File candidate = new File(staging, "jar-" + imported + ".part");
                        long copied = 0;
                        try (InputStream in = new BufferedInputStream(zip.getInputStream(entry)); FileOutputStream out = new FileOutputStream(candidate)) {
                            int read;
                            while ((read = in.read(buffer)) != -1) {
                                copied += read;
                                bytes += read;
                                if (copied > MAX_SINGLE_FILE_BYTES || bytes > MAX_EXTRACTED_BYTES) throw new IllegalStateException("Isi ZIP melewati batas ekstraksi aman.");
                                out.write(buffer, 0, read);
                            }
                            out.getFD().sync();
                        }
                        try {
                            validateModJar(candidate);
                            String name = safeName(new File(path).getName());
                            stagedJars.add(candidate);
                            stagedNames.add(name);
                            imported++;
                        } catch (Exception invalidJar) {
                            candidate.delete();
                            throw new IllegalArgumentException("JAR tidak valid di dalam ZIP: " + new File(path).getName() + " (" + invalidJar.getMessage() + ")");
                        }
                    }
                }
            }
            if (imported == 0) throw new IllegalArgumentException("Tidak ditemukan file mod .jar yang valid di dalam ZIP.");
            try {
                for (int i = 0; i < stagedJars.size(); i++) {
                    File destination = uniqueFile(modsDir, stagedNames.get(i));
                    moveReplace(stagedJars.get(i), destination);
                    committedFiles.add(destination);
                }
            } catch (Exception commitError) {
                for (File committed : committedFiles) committed.delete();
                throw new IllegalStateException("Import dibatalkan; file yang sempat dipindahkan sudah dibersihkan. " + commitError.getMessage(), commitError);
            }
            JSONObject result = new JSONObject();
            result.put("ok", true);
            result.put("kind", "mods");
            result.put("count", imported);
            result.put("bytes", bytes);
            result.put("runtimeStatus", "MOD_JARS_VALIDATED_NOT_LOADER_EXECUTED");
            result.put("message", imported + " file JAR bermetadata mod berhasil diperiksa dan dimasukkan ke folder mods/. Loader yang sesuai (Fabric/Forge/NeoForge/Quilt) tetap harus terpasang dan kompatibel sebelum game dapat memuatnya.");
            return result;
        } finally {
            deleteTree(staging);
        }
    }

    JSONObject importResourcePack(Uri uri, File instanceDir) throws Exception {
        ensureInstance(instanceDir);
        File staging = new File(instanceDir, ".axis-resourcepack-" + UUID.randomUUID());
        ensureDirectory(staging);
        File source = new File(staging, "resource-pack.zip");
        try {
            copyUri(uri, source, MAX_SOURCE_BYTES);
            JSONObject metadata = MinecraftAssetArchiveValidator.validateResourcePack(source);
            File resourcePacksDir = new File(instanceDir, "resourcepacks");
            ensureDirectory(resourcePacksDir);
            String name = safeName(displayName(uri, "resource-pack.zip"));
            if (!name.toLowerCase(Locale.ROOT).endsWith(".zip")) name += ".zip";
            File destination = uniqueFile(resourcePacksDir, name);
            File pending = new File(resourcePacksDir, "." + destination.getName() + ".axis-part");
            try {
                Files.copy(source.toPath(), pending.toPath(), StandardCopyOption.REPLACE_EXISTING);
                moveReplace(pending, destination);
            } finally { if (pending.exists()) pending.delete(); }
            JSONObject result = new JSONObject();
            result.put("ok", true);
            result.put("kind", "resourcepack");
            result.put("file", destination.getName());
            result.put("size", destination.length());
            result.put("packFormat", metadata.optInt("packFormat", -1));
            result.put("runtimeStatus", "ZIP_VALIDATED_NOT_GAME_SELECTED");
            result.put("message", "Resource pack lolos pemeriksaan pack.mcmeta dan assets/, lalu disimpan di resourcepacks/. Pilih di Minecraft melalui Options > Resource Packs; launcher belum mengaktifkannya otomatis.");
            return result;
        } finally { deleteTree(staging); }
    }

    JSONObject importShaderPack(Uri uri, File instanceDir) throws Exception {
        ensureInstance(instanceDir);
        File staging = new File(instanceDir, ".axis-shaderpack-" + UUID.randomUUID());
        ensureDirectory(staging);
        File source = new File(staging, "shader-pack.zip");
        try {
            copyUri(uri, source, MAX_SOURCE_BYTES);
            MinecraftAssetArchiveValidator.validateShaderPack(source);
            File shaderPacksDir = new File(instanceDir, "shaderpacks");
            ensureDirectory(shaderPacksDir);
            String name = safeName(displayName(uri, "shader-pack.zip"));
            if (!name.toLowerCase(Locale.ROOT).endsWith(".zip")) name += ".zip";
            File destination = uniqueFile(shaderPacksDir, name);
            File pending = new File(shaderPacksDir, "." + destination.getName() + ".axis-part");
            try {
                Files.copy(source.toPath(), pending.toPath(), StandardCopyOption.REPLACE_EXISTING);
                moveReplace(pending, destination);
            } finally { if (pending.exists()) pending.delete(); }
            JSONObject result = new JSONObject();
            result.put("ok", true);
            result.put("kind", "shader");
            result.put("file", destination.getName());
            result.put("size", destination.length());
            result.put("runtimeStatus", "ZIP_VALIDATED_REQUIRES_IRIS_OR_OPTIFINE");
            result.put("message", "Shader ZIP memiliki struktur shaders/ dan file program yang valid, lalu disimpan di shaderpacks/. Aktivasi in-game memerlukan Iris atau OptiFine yang kompatibel dan renderer yang mendukungnya.");
            return result;
        } finally { deleteTree(staging); }
    }

    JSONObject importMrpack(Uri uri, File instanceDir, String minecraftVersion, String loader) throws Exception {
        ensureInstance(instanceDir);
        File staging = new File(instanceDir, ".axis-mrpack-" + UUID.randomUUID());
        ensureDirectory(staging);
        File source = new File(staging, "pack.mrpack");
        try {
            copyUri(uri, source, MAX_SOURCE_BYTES);
            try (ZipFile zip = new ZipFile(source)) {
                ZipEntry indexEntry = zip.getEntry("modrinth.index.json");
                if (indexEntry == null || indexEntry.getSize() > 4L * 1024L * 1024L) {
                    throw new IllegalArgumentException("modrinth.index.json tidak ditemukan atau ukurannya tidak valid.");
                }
                JSONObject index;
                try (InputStream in = zip.getInputStream(indexEntry)) {
                    index = new JSONObject(new String(readLimited(in, 4L * 1024L * 1024L), StandardCharsets.UTF_8));
                }
                if (index.optInt("formatVersion", -1) != 1 || !"minecraft".equalsIgnoreCase(index.optString("game"))) {
                    throw new IllegalArgumentException("Versi format .mrpack atau jenis game tidak didukung.");
                }
                JSONObject deps = index.optJSONObject("dependencies");
                if (deps == null) throw new IllegalArgumentException("Metadata dependencies .mrpack tidak tersedia.");
                String packMc = deps.optString("minecraft", "");
                if (packMc.isEmpty()) throw new IllegalArgumentException("Modpack tidak menyebut versi Minecraft pada dependencies.minecraft.");
                if (!packMc.equals(minecraftVersion)) {
                    throw new IllegalArgumentException("Modpack membutuhkan Minecraft " + packMc + ", sedangkan instance memakai " + minecraftVersion + ". Buat/pilih instance dengan versi yang sama.");
                }
                String requiredLoader = "";
                for (String key : new String[]{"fabric-loader", "forge", "neoforge", "quilt-loader"}) {
                    if (deps.has(key)) { requiredLoader = key.replace("-loader", ""); break; }
                }
                if (!requiredLoader.isEmpty() && !requiredLoader.equalsIgnoreCase(loader)) {
                    throw new IllegalArgumentException("Modpack membutuhkan loader " + requiredLoader + ", tetapi instance memakai " + loader + ". Siapkan instance dengan loader yang cocok dahulu.");
                }

                File payload = new File(staging, "payload");
                ensureDirectory(payload);
                JSONArray files = index.optJSONArray("files");
                if (files == null || files.length() > MAX_ARCHIVE_ENTRIES) throw new IllegalArgumentException("Daftar file modpack tidak valid atau terlalu besar.");
                int downloaded = 0;
                long totalBytes = 0;
                java.util.HashSet<String> packPaths = new java.util.HashSet<>();
                for (int i = 0; i < files.length(); i++) {
                    JSONObject file = files.optJSONObject(i);
                    if (file == null) continue;
                    JSONObject env = file.optJSONObject("env");
                    if (env != null && "unsupported".equalsIgnoreCase(env.optString("client", "required"))) continue;
                    String relative = safeRelativePath(file.optString("path", ""));
                    if (!packPaths.add(relative.toLowerCase(Locale.ROOT))) throw new IllegalArgumentException("Modpack memiliki path file duplikat: " + relative);
                    JSONArray urls = file.optJSONArray("downloads");
                    JSONObject hashes = file.optJSONObject("hashes");
                    String sha1 = hashes == null ? "" : hashes.optString("sha1", "");
                    String sha512 = hashes == null ? "" : hashes.optString("sha512", "");
                    if (!sha1.matches("(?i)[0-9a-f]{40}") || !sha512.matches("(?i)[0-9a-f]{128}")) {
                        throw new SecurityException("Hash SHA-1/SHA-512 wajib tidak lengkap untuk " + relative);
                    }
                    String address = chooseAllowedUrl(urls);
                    long expected = file.optLong("fileSize", -1L);
                    if (expected < 0 || expected > MAX_SINGLE_FILE_BYTES) throw new IllegalArgumentException("Ukuran file modpack tidak valid: " + relative);
                    File target = new File(payload, relative);
                    ensureContained(payload, target);
                    ensureDirectory(target.getParentFile());
                    downloadVerified(address, target, expected, sha1, sha512);
                    totalBytes += target.length();
                    if (totalBytes > MAX_EXTRACTED_BYTES) throw new IllegalStateException("Total unduhan modpack melewati 700 MB.");
                    downloaded++;
                }

                File overrideRoot = new File(staging, "overrides");
                ensureDirectory(overrideRoot);
                int entries = 0;
                long expanded = totalBytes;
                byte[] buffer = new byte[32768];
                java.util.HashSet<String> overridePaths = new java.util.HashSet<>();
                for (ZipEntry entry : java.util.Collections.list(zip.entries())) {
                    if (++entries > MAX_ARCHIVE_ENTRIES) throw new IllegalStateException("Arsip .mrpack memiliki terlalu banyak entry.");
                    String name = entry.getName().replace('\\', '/');
                    String prefix;
                    if (name.startsWith("overrides/")) prefix = "overrides/";
                    else if (name.startsWith("client-overrides/")) prefix = "client-overrides/";
                    else continue;
                    if (entry.isDirectory()) continue;
                    String relative = safeRelativePath(name.substring(prefix.length()));
                    if (!overridePaths.add(relative.toLowerCase(Locale.ROOT))) throw new IllegalArgumentException("Modpack memiliki file override duplikat: " + relative);
                    File target = new File(overrideRoot, relative);
                    ensureContained(overrideRoot, target);
                    ensureDirectory(target.getParentFile());
                    try (InputStream in = new BufferedInputStream(zip.getInputStream(entry)); FileOutputStream out = new FileOutputStream(target)) {
                        int read;
                        while ((read = in.read(buffer)) != -1) {
                            expanded += read;
                            if (expanded > MAX_EXTRACTED_BYTES) throw new IllegalStateException("Ukuran hasil ekstraksi .mrpack melewati 700 MB.");
                            out.write(buffer, 0, read);
                        }
                        out.getFD().sync();
                    }
                }
                if (downloaded == 0 && (index.optJSONArray("files") != null && index.optJSONArray("files").length() > 0)) {
                    throw new IllegalStateException("Tidak ada file client yang bisa dipasang dari modpack ini.");
                }

                File instanceBackup = new File(instanceDir, ".axis-import-backup-" + System.currentTimeMillis());
                ArrayList<String> touchedPaths = new ArrayList<>();
                int installedFiles;
                try {
                    installedFiles = mergeTree(payload, instanceDir, instanceBackup, instanceDir, touchedPaths);
                    installedFiles += mergeTree(overrideRoot, instanceDir, instanceBackup, instanceDir, touchedPaths);
                } catch (Exception installError) {
                    boolean restored = rollbackMergedFiles(instanceDir, instanceBackup, touchedPaths);
                    if (restored) deleteTree(instanceBackup);
                    String recovery = restored ? "File yang disentuh sudah dipulihkan." : "Sebagian pemulihan otomatis gagal; backup asli dipertahankan di " + instanceBackup.getName() + ".";
                    throw new IllegalStateException("Pemasangan .mrpack dibatalkan. " + recovery + " " + installError.getMessage(), installError);
                }
                JSONObject result = new JSONObject();
                result.put("ok", true);
                result.put("kind", "mrpack");
                result.put("name", index.optString("name", "Imported Modpack"));
                result.put("minecraft", packMc);
                result.put("loader", requiredLoader.isEmpty() ? loader : requiredLoader);
                result.put("downloaded", downloaded);
                result.put("installed", installedFiles);
                result.put("runtimeStatus", "MRPACK_FILES_IMPORTED_LOADER_NOT_LAUNCH_INTEGRATED");
                result.put("message", "File modpack " + index.optString("name", "(unnamed)") + " berhasil diverifikasi dan disalin (" + downloaded + " unduhan, " + installedFiles + " file). Namun loader belum terintegrasi ke jalur launch AXIS, jadi mod belum dapat dianggap termuat dalam game. File lama yang tertimpa disimpan di " + instanceBackup.getName() + ".");
                return result;
            }
        } finally {
            deleteTree(staging);
        }
    }

    JSONObject importControlLayout(Uri uri, File instanceDir) throws Exception {
        ensureInstance(instanceDir);
        File staging = new File(instanceDir, ".axis-control-import-" + UUID.randomUUID());
        ensureDirectory(staging);
        File source = new File(staging, "layout.json");
        try {
            copyUri(uri, source, 8L * 1024L * 1024L);
            String json = new String(readLimited(new FileInputStream(source), 8L * 1024L * 1024L), StandardCharsets.UTF_8);
            Object root;
            try {
                String trimmed = json.trim();
                if (trimmed.startsWith("[")) root = new JSONArray(trimmed);
                else root = new JSONObject(trimmed);
            } catch (JSONException invalid) {
                throw new IllegalArgumentException("File kontrol bukan JSON yang valid.");
            }
            String sourceType = detectControlType(root);
            String originalName = displayName(uri, "control-layout.json");
            String safe = safeName(originalName);
            if (!safe.toLowerCase(Locale.ROOT).endsWith(".json")) safe += ".json";
            File controlDir = new File(instanceDir, "controls/imported");
            ensureDirectory(controlDir);
            File destination = uniqueFile(controlDir, safe);
            File temp = new File(controlDir, destination.getName() + ".part");
            Files.copy(source.toPath(), temp.toPath(), StandardCopyOption.REPLACE_EXISTING);
            moveReplace(temp, destination);
            JSONObject descriptor = new JSONObject();
            descriptor.put("name", originalName);
            descriptor.put("file", destination.getName());
            descriptor.put("source", sourceType);
            descriptor.put("importedAt", System.currentTimeMillis());
            descriptor.put("size", destination.length());
            descriptor.put("runtimeStatus", "IMPORTED_SOURCE_NOT_APPLIED");
            File metadata = new File(controlDir, destination.getName() + ".axis.json");
            writeAtomic(metadata, descriptor.toString(2).getBytes(StandardCharsets.UTF_8));
            JSONObject result = new JSONObject();
            result.put("ok", true);
            result.put("kind", "control");
            result.put("source", sourceType);
            result.put("file", destination.getName());
            result.put("message", "Layout kontrol disimpan dari format " + sourceType + ". File sumber dipertahankan; penerapan langsung ke game menunggu runtime/input overlay AXIS.");
            return result;
        } finally {
            deleteTree(staging);
        }
    }

    JSONObject applyAutomaticPerformanceProfile(File gameDir, MinecraftPerformanceOptimizer.Profile profile) throws Exception {
        if (gameDir == null || profile == null || !gameDir.isDirectory()) {
            throw new IllegalArgumentException("Folder Minecraft atau profil optimasi tidak valid.");
        }
        File canonicalGameDir = gameDir.getCanonicalFile();
        File options = new File(canonicalGameDir, "options.txt");
        File stateDir = new File(canonicalGameDir, ".axis-auto-performance");
        File backup = new File(stateDir, "original-managed-options.json");
        File legacyBackup = new File(stateDir, "original-options.txt");
        File createdMarker = new File(stateDir, "created-options.flag");
        ensureDirectory(stateDir);

        Map<String, String> current = readMinecraftOptions(options);
        if (!backup.isFile()) {
            // Migrate a v1.32 whole-file backup into a key-only backup. This lets
            // restore keep every unrelated option the player changed in-game.
            Map<String, String> original = legacyBackup.isFile()
                    ? readMinecraftOptions(legacyBackup)
                    : createdMarker.isFile() ? new LinkedHashMap<String, String>() : current;
            JSONObject baseline = new JSONObject();
            for (String key : profile.options().keySet()) {
                baseline.put(key, original.containsKey(key) ? original.get(key) : JSONObject.NULL);
            }
            writeAtomic(backup, baseline.toString(2).getBytes(StandardCharsets.UTF_8));
        }

        current.putAll(profile.options());
        writeMinecraftOptions(options, current);

        JSONObject result = new JSONObject();
        result.put("ok", true);
        result.put("profile", profile.label());
        result.put("fpsCap", profile.fpsCap);
        result.put("renderDistance", profile.renderDistance);
        result.put("simulationDistance", profile.simulationDistance);
        result.put("managedOptionCount", profile.options().size());
        result.put("message", "Profil " + profile.label() + " diterapkan ke opsi grafis Minecraft sebelum client dan world dimuat.");
        return result;
    }

    JSONObject applyManualFramePacingOptions(File gameDir, int fpsCap, boolean vsyncEnabled) throws Exception {
        if (gameDir == null || !gameDir.isDirectory()) {
            throw new IllegalArgumentException("Folder Minecraft tidak valid untuk pengaturan FPS/VSync.");
        }
        MinecraftPerformanceOptimizer.validateFpsCap(fpsCap);
        File options = new File(gameDir.getCanonicalFile(), "options.txt");
        Map<String, String> current = readMinecraftOptions(options);
        Map<String, String> updated = MinecraftPerformanceOptimizer.withFramePacing(
                current, fpsCap, vsyncEnabled);
        writeMinecraftOptions(options, updated);

        JSONObject result = new JSONObject();
        result.put("ok", true);
        result.put("fpsCap", fpsCap);
        result.put("vsync", vsyncEnabled);
        result.put("message", "FPS cap dan VSync ditulis ke options.txt sebelum Minecraft dimulai.");
        return result;
    }

    JSONObject restoreAutomaticPerformanceProfile(File gameDir) throws Exception {
        if (gameDir == null) throw new IllegalArgumentException("Folder Minecraft tidak valid.");
        File canonicalGameDir = gameDir.getCanonicalFile();
        File options = new File(canonicalGameDir, "options.txt");
        File stateDir = new File(canonicalGameDir, ".axis-auto-performance");
        File backup = new File(stateDir, "original-managed-options.json");
        File legacyBackup = new File(stateDir, "original-options.txt");
        File createdMarker = new File(stateDir, "created-options.flag");
        if (!backup.isFile() && !legacyBackup.isFile() && !createdMarker.isFile()) {
            return new JSONObject().put("ok", true).put("restored", false)
                    .put("message", "Tidak ada profil otomatis yang perlu dipulihkan.");
        }

        JSONObject original = backup.isFile()
                ? new JSONObject(new String(Files.readAllBytes(backup.toPath()), StandardCharsets.UTF_8))
                : new JSONObject();
        if (!backup.isFile() && legacyBackup.isFile()) {
            Map<String, String> legacy = readMinecraftOptions(legacyBackup);
            for (String key : MinecraftPerformanceOptimizer.managedOptionKeys()) {
                original.put(key, legacy.containsKey(key) ? legacy.get(key) : JSONObject.NULL);
            }
        }
        if (!backup.isFile() && !legacyBackup.isFile() && createdMarker.isFile()) {
            for (String key : MinecraftPerformanceOptimizer.managedOptionKeys()) original.put(key, JSONObject.NULL);
        }

        Map<String, String> current = readMinecraftOptions(options);
        for (String key : MinecraftPerformanceOptimizer.managedOptionKeys()) {
            Object value = original.opt(key);
            if (value == null || value == JSONObject.NULL) current.remove(key);
            else current.put(key, value.toString());
        }
        if (current.isEmpty()) {
            if (options.exists() && !options.delete()) throw new IllegalStateException("options.txt tidak dapat dibersihkan saat pemulihan.");
        } else {
            writeMinecraftOptions(options, current);
        }
        deleteTree(stateDir);
        return new JSONObject().put("ok", true).put("restored", true)
                .put("restoredOptionCount", original.length())
                .put("message", "Opsi grafis asli dipulihkan tanpa menghapus pengaturan Minecraft lain yang berubah saat bermain.");
    }

    private Map<String, String> readMinecraftOptions(File file) throws Exception {
        Map<String, String> values = new LinkedHashMap<>();
        if (file == null || !file.isFile()) return values;
        if (file.length() > 2L * 1024L * 1024L) throw new IllegalArgumentException("options.txt melewati batas 2 MB.");
        String content = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
        for (String line : content.split("\\r?\\n")) {
            int split = line.indexOf(':');
            if (split > 0) values.put(line.substring(0, split), line.substring(split + 1));
        }
        return values;
    }

    private void writeMinecraftOptions(File file, Map<String, String> values) throws Exception {
        StringBuilder out = new StringBuilder();
        for (Map.Entry<String, String> entry : values.entrySet()) {
            out.append(entry.getKey()).append(':').append(entry.getValue()).append('\n');
        }
        writeAtomic(file, out.toString().getBytes(StandardCharsets.UTF_8));
    }

    JSONObject setShaderOptimization(File instanceDir, boolean enabled) throws Exception {
        ensureInstance(instanceDir);
        File options = new File(instanceDir, "options.txt");
        File backupDir = new File(instanceDir, ".axis-shader-optimization");
        File backup = new File(backupDir, "original-options.txt");
        File marker = new File(backupDir, "created-options.flag");
        if (enabled) {
            ensureDirectory(backupDir);
            if (!backup.exists() && !marker.exists()) {
                if (options.isFile()) Files.copy(options.toPath(), backup.toPath());
                else writeAtomic(marker, new byte[]{1});
            }
            Map<String, String> values = new HashMap<>();
            if (options.isFile()) {
                String content = new String(Files.readAllBytes(options.toPath()), StandardCharsets.UTF_8);
                for (String line : content.split("\\r?\\n")) {
                    int split = line.indexOf(':');
                    if (split > 0) values.put(line.substring(0, split), line.substring(split + 1));
                }
            }
            values.put("renderDistance", "8");
            values.put("simulationDistance", "5");
            values.put("graphics", "fast");
            values.put("particles", "1");
            values.put("maxFps", "60");
            values.put("entityDistanceScaling", "0.75");
            values.put("enableVsync", "true");
            values.put("ao", "false");
            StringBuilder out = new StringBuilder();
            for (Map.Entry<String, String> entry : values.entrySet()) out.append(entry.getKey()).append(':').append(entry.getValue()).append('\n');
            writeAtomic(options, out.toString().getBytes(StandardCharsets.UTF_8));
        } else {
            if (backup.isFile()) {
                Files.copy(backup.toPath(), options.toPath(), StandardCopyOption.REPLACE_EXISTING);
                backup.delete();
            } else if (marker.exists()) {
                options.delete();
                marker.delete();
            }
            deleteTree(backupDir);
        }
        JSONObject result = new JSONObject();
        result.put("ok", true);
        result.put("enabled", enabled);
        result.put("message", enabled
                ? "Profil shader ringan diterapkan ke options.txt: render distance 8, simulation 5, grafik Fast, particle rendah, FPS cap 60. Pengaturan internal shaderpack tidak diubah."
                : "Profil optimasi dinonaktifkan dan options.txt asli dipulihkan jika tersedia.");
        return result;
    }

    JSONObject searchShaders(String query, String gameVersion) throws Exception {
        String q = query == null ? "" : query.trim();
        String facets = "[[\"project_type:shader\"]]";
        String address = "https://api.modrinth.com/v2/search?query=" + URLEncoder.encode(q, "UTF-8")
                + "&limit=16&index=relevance&facets=" + URLEncoder.encode(facets, "UTF-8");
        JSONObject response = new JSONObject(httpGet(address));
        JSONArray hits = response.optJSONArray("hits");
        JSONArray results = new JSONArray();
        if (hits != null) {
            for (int i = 0; i < Math.min(16, hits.length()); i++) {
                JSONObject hit = hits.optJSONObject(i);
                if (hit == null) continue;
                String projectId = hit.optString("project_id", "");
                if (projectId.isEmpty()) continue;
                String versionsUrl = "https://api.modrinth.com/v2/project/" + URLEncoder.encode(projectId, "UTF-8") + "/version";
                if (gameVersion != null && !gameVersion.trim().isEmpty()) versionsUrl += "?game_versions=" + URLEncoder.encode("[\"" + gameVersion.trim() + "\"]", "UTF-8");
                String versionId = "";
                String versionNumber = "";
                try {
                    JSONArray versions = new JSONArray(httpGet(versionsUrl));
                    for (int j = 0; j < versions.length(); j++) {
                        JSONObject version = versions.optJSONObject(j);
                        if (version != null && "release".equalsIgnoreCase(version.optString("version_type"))) {
                            versionId = version.optString("id", "");
                            versionNumber = version.optString("version_number", "");
                            break;
                        }
                    }
                } catch (Exception ignored) { }
                JSONObject item = new JSONObject();
                item.put("projectId", projectId);
                item.put("title", hit.optString("title", "Shaderpack"));
                item.put("description", hit.optString("description", ""));
                item.put("iconUrl", hit.optString("icon_url", ""));
                item.put("downloads", hit.optLong("downloads", 0));
                item.put("latestVersionId", versionId);
                item.put("latestVersion", versionNumber);
                item.put("gameVersions", hit.optJSONArray("versions") == null ? new JSONArray() : hit.optJSONArray("versions"));
                results.put(item);
            }
        }
        JSONObject out = new JSONObject();
        out.put("query", q);
        out.put("results", results);
        return out;
    }

    JSONObject installShader(String versionId, File instanceDir, String gameVersion) throws Exception {
        ensureInstance(instanceDir);
        JSONObject version = new JSONObject(httpGet("https://api.modrinth.com/v2/version/" + URLEncoder.encode(versionId, "UTF-8")));
        if (!"release".equalsIgnoreCase(version.optString("version_type"))) throw new IllegalArgumentException("Hanya rilis shader bertipe Release yang ditampilkan sebagai stabil.");
        JSONArray gameVersions = version.optJSONArray("game_versions");
        boolean compatible = false;
        if (gameVersions != null) for (int i = 0; i < gameVersions.length(); i++) if (gameVersion.equals(gameVersions.optString(i))) compatible = true;
        if (!compatible) throw new IllegalArgumentException("Shaderpack tidak mencantumkan dukungan untuk Minecraft " + gameVersion + ".");
        JSONArray files = version.optJSONArray("files");
        JSONObject primary = null;
        if (files != null) for (int i = 0; i < files.length(); i++) {
            JSONObject candidate = files.optJSONObject(i);
            if (candidate == null) continue;
            if (primary == null) primary = candidate;
            if (candidate.optBoolean("primary", false)) { primary = candidate; break; }
        }
        if (primary == null) throw new IllegalStateException("File shader tidak tersedia.");
        String address = primary.optString("url", "");
        String hash1 = primary.optJSONObject("hashes") == null ? "" : primary.optJSONObject("hashes").optString("sha1", "");
        String hash512 = primary.optJSONObject("hashes") == null ? "" : primary.optJSONObject("hashes").optString("sha512", "");
        if (hash1.isEmpty() && hash512.isEmpty()) throw new SecurityException("Metadata shader tidak menyediakan checksum.");
        File dir = new File(instanceDir, "shaderpacks");
        ensureDirectory(dir);
        String filename = safeName(primary.optString("filename", "shaderpack.zip"));
        if (!filename.toLowerCase(Locale.ROOT).endsWith(".zip")) throw new IllegalArgumentException("File rilis shader bukan arsip .zip yang didukung.");
        File destination = uniqueFile(dir, filename);
        try {
            downloadVerified(address, destination, primary.optLong("size", -1), hash1, hash512);
            MinecraftAssetArchiveValidator.validateShaderPack(destination);
        } catch (Exception invalid) {
            if (destination.exists()) destination.delete();
            throw new IllegalArgumentException("File shader gagal validasi struktur setelah checksum: " + invalid.getMessage(), invalid);
        }
        JSONObject out = new JSONObject();
        out.put("ok", true);
        out.put("kind", "shader");
        out.put("file", destination.getName());
        out.put("runtimeStatus", "ZIP_VALIDATED_REQUIRES_IRIS_OR_OPTIFINE");
        out.put("message", "Shaderpack lolos checksum dan validasi struktur ZIP, lalu disimpan di shaderpacks/. Aktivasi in-game tetap membutuhkan Iris atau OptiFine yang kompatibel dan renderer yang mendukungnya.");
        return out;
    }

    JSONObject listAssets(File instanceDir) throws Exception {
        ensureInstance(instanceDir);
        JSONObject out = new JSONObject();
        out.put("mods", listFiles(new File(instanceDir, "mods"), ".jar"));
        out.put("resourcePacks", listFiles(new File(instanceDir, "resourcepacks"), ".zip"));
        out.put("shaders", listFiles(new File(instanceDir, "shaderpacks"), ".zip"));
        out.put("controls", listFiles(new File(instanceDir, "controls/imported"), ".json"));
        File stateFile = new File(instanceDir, ".axis-shader-optimization/state.json");
        boolean optimizationEnabled = false;
        if (stateFile.isFile()) {
            try { optimizationEnabled = new JSONObject(new String(Files.readAllBytes(stateFile.toPath()), StandardCharsets.UTF_8)).optBoolean("enabled", false); }
            catch (JSONException ignored) { optimizationEnabled = false; }
        }
        out.put("shaderOptimizationEnabled", optimizationEnabled);
        return out;
    }

    JSONObject setShaderOptimizationState(File instanceDir, boolean enabled) throws Exception {
        JSONObject result = setShaderOptimization(instanceDir, enabled);
        File stateDir = new File(instanceDir, ".axis-shader-optimization");
        ensureDirectory(stateDir);
        JSONObject state = new JSONObject();
        state.put("enabled", enabled);
        state.put("updatedAt", System.currentTimeMillis());
        writeAtomic(new File(stateDir, "state.json"), state.toString(2).getBytes(StandardCharsets.UTF_8));
        return result;
    }

    JSONObject removeAsset(File instanceDir, String type, String name) throws Exception {
        ensureInstance(instanceDir);
        String folder;
        String extension;
        if ("mod".equals(type)) { folder = "mods"; extension = ".jar"; }
        else if ("shader".equals(type)) { folder = "shaderpacks"; extension = ".zip"; }
        else if ("resourcepack".equals(type)) { folder = "resourcepacks"; extension = ".zip"; }
        else if ("control".equals(type)) { folder = "controls/imported"; extension = ".json"; }
        else throw new IllegalArgumentException("Jenis aset tidak dikenal.");
        String safe = safeName(name);
        if (!safe.equals(name) || (extension != null && !safe.toLowerCase(Locale.ROOT).endsWith(extension))) throw new SecurityException("Nama file tidak valid.");
        File target = new File(new File(instanceDir, folder), safe);
        ensureContained(new File(instanceDir, folder), target);
        if (!target.isFile()) throw new IllegalArgumentException("File tidak ditemukan.");
        if (!target.delete()) throw new IllegalStateException("File tidak bisa dihapus.");
        if ("control".equals(type)) new File(target.getParentFile(), target.getName() + ".axis.json").delete();
        JSONObject result = new JSONObject();
        result.put("ok", true);
        result.put("message", "File dihapus: " + safe);
        return result;
    }

    private JSONArray listFiles(File folder, String extension) throws Exception {
        JSONArray out = new JSONArray();
        File[] files = folder.listFiles();
        if (files == null) return out;
        java.util.Arrays.sort(files, (a, b) -> a.getName().compareToIgnoreCase(b.getName()));
        for (File file : files) {
            if (!file.isFile() || file.getName().endsWith(".part") || file.getName().endsWith(".axis.json")) continue;
            if (extension != null && !file.getName().toLowerCase(Locale.ROOT).endsWith(extension)) continue;
            JSONObject item = new JSONObject();
            item.put("name", file.getName());
            item.put("size", file.length());
            item.put("updated", file.lastModified());
            out.put(item);
        }
        return out;
    }

    private String detectControlType(Object root) {
        String compact = String.valueOf(root).toLowerCase(Locale.ROOT);
        if (compact.contains("controllayout") || compact.contains("layers") || compact.contains("controlstyle")) return "Zalith-compatible JSON (source preserved)";
        if (compact.contains("controlmap") || compact.contains("mcontrol") || compact.contains("buttondrawer") || compact.contains("joystick")) return "Pojav/FoldCraft-like JSON (source preserved)";
        return "Generic JSON (source preserved)";
    }

    private boolean looksLikeModJar(ZipFile zip) throws Exception {
        return MinecraftAssetArchiveValidator.isRecognizedModJar(zip);
    }

    private void validateModJar(File file) throws Exception {
        MinecraftAssetArchiveValidator.validateModJar(file);
    }

    private void downloadVerified(String address, File destination, long expectedSize, String sha1, String sha512) throws Exception {
        URL initial = new URL(address);
        if (!isAllowedDownloadHost(initial)) throw new SecurityException("Domain unduhan tidak diizinkan: " + initial.getHost());
        if (expectedSize < 0 || expectedSize > MAX_SINGLE_FILE_BYTES) throw new IllegalArgumentException("Ukuran file unduhan tidak valid.");
        File partial = new File(destination.getParentFile(), destination.getName() + ".part");
        Exception last = null;
        for (int attempt = 1; attempt <= 3; attempt++) {
            HttpURLConnection connection = null;
            try {
                URL current = initial;
                boolean complete = false;
                for (int redirects = 0; redirects <= 5; redirects++) {
                    if (!isAllowedDownloadHost(current)) throw new SecurityException("Redirect keluar dari domain unduhan yang diizinkan.");
                    connection = (HttpURLConnection) current.openConnection();
                    connection.setConnectTimeout(20000);
                    connection.setReadTimeout(45000);
                    connection.setInstanceFollowRedirects(false);
                    connection.setRequestProperty("User-Agent", USER_AGENT);
                    int code = connection.getResponseCode();
                    if (code >= 300 && code < 400) {
                        String location = connection.getHeaderField("Location");
                        connection.disconnect(); connection = null;
                        if (location == null) throw new IllegalStateException("Redirect tanpa Location.");
                        current = new URL(current, location);
                        continue;
                    }
                    if (code != HttpURLConnection.HTTP_OK) throw new IllegalStateException("HTTP " + code + " saat mengunduh modpack/shader.");
                    if (connection.getContentLengthLong() >= 0 && connection.getContentLengthLong() != expectedSize) throw new IllegalStateException("Ukuran file tidak sesuai metadata.");
                    partial.delete();
                    try (InputStream in = new BufferedInputStream(connection.getInputStream()); FileOutputStream out = new FileOutputStream(partial)) {
                        byte[] buffer = new byte[65536];
                        long count = 0;
                        int read;
                        while ((read = in.read(buffer)) != -1) {
                            count += read;
                            if (count > expectedSize || count > MAX_SINGLE_FILE_BYTES) throw new IllegalStateException("Download melebihi ukuran yang diharapkan.");
                            out.write(buffer, 0, read);
                        }
                        out.getFD().sync();
                        if (count != expectedSize) throw new IllegalStateException("Download terpotong: " + count + "/" + expectedSize + " byte.");
                    }
                    if (!sha1.isEmpty() && !sha1.equalsIgnoreCase(digest(partial, "SHA-1"))) throw new SecurityException("Checksum SHA-1 tidak cocok.");
                    if (!sha512.isEmpty() && !sha512.equalsIgnoreCase(digest(partial, "SHA-512"))) throw new SecurityException("Checksum SHA-512 tidak cocok.");
                    moveReplace(partial, destination);
                    complete = true;
                    break;
                }
                if (complete) return;
                throw new IllegalStateException("Terlalu banyak redirect unduhan.");
            } catch (Exception e) {
                last = e;
                partial.delete();
                if (attempt < 3) {
                    try { Thread.sleep(500L * attempt); }
                    catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); throw interrupted; }
                }
            } finally {
                if (connection != null) connection.disconnect();
            }
        }
        throw last == null ? new IllegalStateException("Unduhan file gagal.") : last;
    }

    private boolean isAllowedDownloadHost(URL url) {
        if (!"https".equalsIgnoreCase(url.getProtocol())) return false;
        String host = url.getHost().toLowerCase(Locale.ROOT);
        return host.equals("cdn.modrinth.com") || host.equals("github.com") || host.equals("raw.githubusercontent.com") || host.equals("gitlab.com") || host.endsWith(".gitlab.com");
    }

    private String chooseAllowedUrl(JSONArray urls) throws Exception {
        if (urls == null || urls.length() == 0) throw new IllegalArgumentException("URL download modpack tidak tersedia.");
        for (int i = 0; i < urls.length(); i++) {
            String candidate = urls.optString(i, "");
            try { if (isAllowedDownloadHost(new URL(candidate))) return candidate; } catch (Exception ignored) { }
        }
        throw new SecurityException("Tidak ada URL HTTPS yang berada di domain unduhan yang diizinkan.");
    }

    private String httpGet(String address) throws Exception {
        URL url = new URL(address);
        if (!"https".equalsIgnoreCase(url.getProtocol())) throw new SecurityException("API harus menggunakan HTTPS.");
        HttpURLConnection connection = (HttpURLConnection) url.openConnection();
        try {
            connection.setConnectTimeout(20000); connection.setReadTimeout(30000);
            connection.setRequestProperty("User-Agent", USER_AGENT);
            int code = connection.getResponseCode();
            InputStream stream = code >= 200 && code < 300 ? connection.getInputStream() : connection.getErrorStream();
            byte[] bytes = readLimited(stream, 8L * 1024L * 1024L);
            if (code < 200 || code >= 300) throw new IllegalStateException("Modrinth API HTTP " + code);
            return new String(bytes, StandardCharsets.UTF_8);
        } finally { connection.disconnect(); }
    }

    private byte[] readLimited(InputStream in, long limit) throws Exception {
        if (in == null) throw new IllegalArgumentException("Stream file kosong.");
        try (InputStream input = in; java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream()) {
            byte[] buffer = new byte[32768]; long total = 0; int read;
            while ((read = input.read(buffer)) != -1) { total += read; if (total > limit) throw new IllegalStateException("File metadata melewati batas ukuran."); out.write(buffer, 0, read); }
            return out.toByteArray();
        }
    }

    private void copyUri(Uri uri, File out, long limit) throws Exception {
        try (InputStream in = context.getContentResolver().openInputStream(uri); FileOutputStream file = new FileOutputStream(out)) {
            if (in == null) throw new IllegalArgumentException("File tidak dapat dibaca melalui Android Storage Access Framework.");
            byte[] buffer = new byte[65536]; long total = 0; int read;
            while ((read = in.read(buffer)) != -1) { total += read; if (total > limit) throw new IllegalStateException("File melebihi batas " + (limit / (1024 * 1024)) + " MB."); file.write(buffer, 0, read); }
            file.getFD().sync();
        }
    }

    private String displayName(Uri uri, String fallback) {
        try (Cursor cursor = context.getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) { int index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME); if (index >= 0) return cursor.getString(index); }
        } catch (Exception ignored) { }
        String path = uri == null ? null : uri.getLastPathSegment();
        return path == null || path.trim().isEmpty() ? fallback : path;
    }

    private String safeArchivePath(String value) {
        if (value == null) throw new SecurityException("Entry ZIP tanpa nama.");
        String path = value.replace('\\', '/');
        if (path.startsWith("/") || path.startsWith("../") || path.contains("/../") || path.endsWith("/..") || path.equals("..") || path.contains(":") || path.indexOf('\0') >= 0) throw new SecurityException("ZIP mengandung path tidak aman.");
        for (String segment : path.split("/")) {
            if (segment.equals(".") || segment.equals("..") || segment.startsWith(".axis-")) throw new SecurityException("ZIP mencoba memakai path khusus atau direktori internal launcher.");
        }
        return path;
    }

    private String safeRelativePath(String value) {
        String path = safeArchivePath(value);
        if (path.isEmpty() || path.endsWith("/") || path.matches("^[A-Za-z]:.*")) throw new SecurityException("Path file modpack tidak valid.");
        return path;
    }

    private String safeName(String value) {
        String name = value == null ? "asset" : new File(value).getName().replaceAll("[^A-Za-z0-9._+() -]", "_").trim();
        if (name.isEmpty() || name.equals(".") || name.equals("..")) name = "asset";
        return name.length() > 120 ? name.substring(name.length() - 120) : name;
    }

    private void ensureInstance(File dir) throws Exception {
        if (dir == null || !dir.isDirectory()) throw new IllegalArgumentException("Instance tujuan tidak ditemukan.");
        File parent = dir.getCanonicalFile().getParentFile();
        if (parent == null || !"instances".equals(parent.getName())) throw new SecurityException("Folder instance berada di luar root launcher.");
    }

    private void ensureDirectory(File dir) throws Exception {
        if (dir == null) throw new IllegalArgumentException("Folder tujuan tidak valid.");
        if (!dir.exists() && !dir.mkdirs() && !dir.isDirectory()) throw new IllegalStateException("Tidak dapat membuat folder " + dir.getName());
    }

    private void ensureContained(File root, File child) throws Exception {
        String base = root.getCanonicalPath() + File.separator;
        String target = child.getCanonicalPath();
        if (!target.startsWith(base)) throw new SecurityException("Path keluar dari direktori tujuan.");
    }

    private void moveUnique(File source, File desired) throws Exception {
        File destination = uniqueFile(desired.getParentFile(), desired.getName());
        moveReplace(source, destination);
    }

    private File uniqueFile(File folder, String name) {
        File candidate = new File(folder, name);
        if (!candidate.exists()) return candidate;
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name;
        String ext = dot > 0 ? name.substring(dot) : "";
        for (int i = 2; i < 10000; i++) { candidate = new File(folder, base + "-" + i + ext); if (!candidate.exists()) return candidate; }
        throw new IllegalStateException("Terlalu banyak file dengan nama sama.");
    }

    private void moveReplace(File source, File destination) throws Exception {
        ensureDirectory(destination.getParentFile());
        try { Files.move(source.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE); }
        catch (Exception ignored) { Files.move(source.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING); }
    }

    private int mergeTree(File sourceRoot, File destinationRoot, File backupRoot, File instanceRoot, ArrayList<String> touchedPaths) throws Exception {
        int count = 0;
        File[] children = sourceRoot.listFiles();
        if (children == null) return 0;
        for (File child : children) {
            File destination = new File(destinationRoot, child.getName());
            ensureContained(sourceRoot, child);
            ensureContained(destinationRoot, destination);
            if (child.isDirectory()) {
                ensureDirectory(destination);
                count += mergeTree(child, destination, backupRoot, instanceRoot, touchedPaths);
            } else {
                String relative = instanceRoot.toPath().relativize(destination.toPath()).toString();
                File backup = new File(backupRoot, relative);
                if (destination.exists() && !backup.exists()) {
                    ensureDirectory(backup.getParentFile());
                    Files.copy(destination.toPath(), backup.toPath(), StandardCopyOption.REPLACE_EXISTING);
                }
                touchedPaths.add(relative);
                ensureDirectory(destination.getParentFile());
                File temp = new File(destination.getParentFile(), destination.getName() + ".axis-part");
                try {
                    Files.copy(child.toPath(), temp.toPath(), StandardCopyOption.REPLACE_EXISTING);
                    moveReplace(temp, destination);
                } finally {
                    temp.delete();
                }
                count++;
            }
        }
        return count;
    }

    private boolean rollbackMergedFiles(File instanceRoot, File backupRoot, ArrayList<String> touchedPaths) {
        java.util.HashSet<String> restored = new java.util.HashSet<>();
        boolean success = true;
        for (int i = touchedPaths.size() - 1; i >= 0; i--) {
            String relative = touchedPaths.get(i);
            if (!restored.add(relative)) continue;
            try {
                File destination = new File(instanceRoot, relative);
                ensureContained(instanceRoot, destination);
                File backup = new File(backupRoot, relative);
                if (backup.isFile()) {
                    ensureDirectory(destination.getParentFile());
                    Files.copy(backup.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING);
                } else {
                    destination.delete();
                }
            } catch (Exception ignored) {
                success = false;
            }
        }
        return success;
    }

    private String digest(File file, String algorithm) throws Exception {
        MessageDigest digest = MessageDigest.getInstance(algorithm);
        try (InputStream in = new BufferedInputStream(new FileInputStream(file))) {
            byte[] buffer = new byte[65536]; int read;
            while ((read = in.read(buffer)) != -1) digest.update(buffer, 0, read);
        }
        StringBuilder value = new StringBuilder();
        for (byte b : digest.digest()) value.append(String.format(Locale.ROOT, "%02x", b & 0xff));
        return value.toString();
    }

    private void writeAtomic(File file, byte[] value) throws Exception {
        ensureDirectory(file.getParentFile());
        File temp = new File(file.getParentFile(), file.getName() + ".part");
        try (FileOutputStream out = new FileOutputStream(temp)) { out.write(value); out.getFD().sync(); }
        moveReplace(temp, file);
    }

    private void deleteTree(File file) {
        if (file == null || !file.exists()) return;
        if (file.isDirectory()) { File[] children = file.listFiles(); if (children != null) for (File child : children) deleteTree(child); }
        file.delete();
    }
}
