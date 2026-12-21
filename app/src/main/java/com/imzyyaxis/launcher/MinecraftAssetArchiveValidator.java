package com.imzyyaxis.launcher;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Locale;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Strict, bounded archive checks for files copied into Minecraft instance asset folders. */
final class MinecraftAssetArchiveValidator {
    private static final int MAX_ENTRIES = 50_000;
    private static final int MAX_METADATA_BYTES = 1 * 1024 * 1024;
    private static final Set<String> SHADER_EXTENSIONS = Collections.unmodifiableSet(new java.util.HashSet<>(java.util.Arrays.asList(
            ".vsh", ".fsh", ".glsl", ".csh", ".gsh", ".tes", ".tcs", ".geom", ".frag", ".vert", ".comp"
    )));
    private static final Set<String> MOD_METADATA = Collections.unmodifiableSet(new java.util.HashSet<>(java.util.Arrays.asList(
            "fabric.mod.json", "quilt.mod.json", "meta-inf/mods.toml", "meta-inf/neoforge.mods.toml", "mcmod.info"
    )));

    private MinecraftAssetArchiveValidator() { }

    static boolean isRecognizedModJar(ZipFile zip) throws IOException {
        if (zip == null || zip.size() == 0 || zip.size() > 6000) return false;
        for (ZipEntry entry : Collections.list(zip.entries())) {
            if (entry.isDirectory()) continue;
            String path = safeEntryName(entry.getName()).toLowerCase(Locale.ROOT);
            if (MOD_METADATA.contains(path)) return true;
            if ("meta-inf/manifest.mf".equals(path)) {
                String manifest = readText(zip, entry, 256 * 1024).toLowerCase(Locale.ROOT);
                if (manifest.contains("fmlcoreplugin:") || manifest.contains("tweakclass:")
                        || manifest.contains("mixinconfigs:") || manifest.contains("fmlat:")) return true;
            }
        }
        return false;
    }

    static void validateModJar(File file) throws IOException {
        if (file == null || !file.isFile() || file.length() < 4) throw new IllegalArgumentException("File JAR tidak ditemukan atau kosong.");
        try (ZipFile zip = new ZipFile(file)) {
            if (zip.size() == 0) throw new IllegalArgumentException("JAR kosong.");
            if (zip.size() > 6000) throw new IllegalArgumentException("JAR memiliki terlalu banyak entry untuk diperiksa dengan aman.");
            if (!isRecognizedModJar(zip)) {
                throw new IllegalArgumentException("JAR tidak memiliki metadata mod Fabric/Quilt/Forge/NeoForge/legacy yang dikenali. JAR library Java biasa tidak dapat dipasang sebagai mod.");
            }
        }
    }

    static JSONObject validateResourcePack(File file) throws IOException {
        if (file == null || !file.isFile() || file.length() < 4) throw new IllegalArgumentException("File resource pack tidak ditemukan atau kosong.");
        try (ZipFile zip = new ZipFile(file)) {
            if (zip.size() == 0 || zip.size() > MAX_ENTRIES) throw new IllegalArgumentException("Jumlah entry resource pack tidak valid.");
            ZipEntry metadata = null;
            boolean hasAssets = false;
            int seen = 0;
            for (ZipEntry entry : Collections.list(zip.entries())) {
                if (++seen > MAX_ENTRIES) throw new IllegalArgumentException("Resource pack memiliki terlalu banyak entry.");
                String path = safeEntryName(entry.getName());
                if ("pack.mcmeta".equals(path) && !entry.isDirectory()) metadata = entry;
                if (!entry.isDirectory() && path.startsWith("assets/") && path.length() > "assets/".length()) hasAssets = true;
            }
            if (metadata == null) throw new IllegalArgumentException("pack.mcmeta tidak ditemukan di root ZIP. Pilih ZIP resource pack Java Edition, bukan folder pembungkus.");
            if (!hasAssets) throw new IllegalArgumentException("Folder assets/ tidak ditemukan. ZIP ini bukan resource pack Java Edition yang lengkap.");
            String text = readText(zip, metadata, MAX_METADATA_BYTES);
            final JSONObject root;
            try { root = new JSONObject(text); }
            catch (JSONException invalid) { throw new IllegalArgumentException("pack.mcmeta bukan JSON yang valid.", invalid); }
            JSONObject pack = root.optJSONObject("pack");
            if (pack == null) throw new IllegalArgumentException("pack.mcmeta tidak memiliki objek 'pack'.");
            int format = pack.optInt("pack_format", -1);
            if (format <= 0 && !pack.has("supported_formats")) throw new IllegalArgumentException("Metadata pack_format/supported_formats tidak valid.");
            JSONObject result = new JSONObject();
            try {
                result.put("packFormat", format);
                result.put("description", pack.opt("description"));
            } catch (JSONException impossible) { throw new IllegalStateException(impossible); }
            return result;
        }
    }

    static void validateShaderPack(File file) throws IOException {
        if (file == null || !file.isFile() || file.length() < 4) throw new IllegalArgumentException("File shaderpack tidak ditemukan atau kosong.");
        try (ZipFile zip = new ZipFile(file)) {
            if (zip.size() == 0 || zip.size() > MAX_ENTRIES) throw new IllegalArgumentException("Jumlah entry shaderpack tidak valid.");
            boolean hasShaderDirectory = false;
            boolean hasShaderProgram = false;
            int seen = 0;
            for (ZipEntry entry : Collections.list(zip.entries())) {
                if (++seen > MAX_ENTRIES) throw new IllegalArgumentException("Shaderpack memiliki terlalu banyak entry.");
                String path = safeEntryName(entry.getName());
                if (entry.isDirectory()) {
                    if ("shaders/".equals(path)) hasShaderDirectory = true;
                    continue;
                }
                if (path.startsWith("shaders/")) {
                    hasShaderDirectory = true;
                    String lower = path.toLowerCase(Locale.ROOT);
                    for (String extension : SHADER_EXTENSIONS) {
                        if (lower.endsWith(extension)) { hasShaderProgram = true; break; }
                    }
                }
            }
            if (!hasShaderDirectory || !hasShaderProgram) {
                throw new IllegalArgumentException("Struktur shaderpack tidak dikenali. ZIP harus memiliki folder root shaders/ dengan file shader (.vsh/.fsh/.glsl dan sejenisnya).");
            }
        }
    }

    private static String safeEntryName(String name) {
        if (name == null || name.isEmpty()) throw new IllegalArgumentException("Nama entry ZIP kosong.");
        String normalized = name.replace('\\', '/');
        if (normalized.startsWith("/") || normalized.matches("^[A-Za-z]:.*") || normalized.indexOf('\0') >= 0) {
            throw new IllegalArgumentException("ZIP berisi path absolut yang tidak aman.");
        }
        for (String segment : normalized.split("/")) {
            if ("..".equals(segment) || ".".equals(segment)) throw new IllegalArgumentException("ZIP berisi path traversal.");
        }
        return normalized;
    }

    private static String readText(ZipFile zip, ZipEntry entry, int limit) throws IOException {
        if (entry.getSize() > limit) throw new IllegalArgumentException("Metadata ZIP melebihi batas ukuran.");
        try (InputStream in = zip.getInputStream(entry); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int count;
            while ((count = in.read(buffer)) != -1) {
                if (out.size() + count > limit) throw new IllegalArgumentException("Metadata ZIP melebihi batas ukuran.");
                out.write(buffer, 0, count);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }
}
