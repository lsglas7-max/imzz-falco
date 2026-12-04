package com.imzyyknox.gameturbo;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Enumeration;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * Local, user-supplied Minecraft resource-pack pixelator.
 * It transforms PNG files under a pack's textures directory and keeps the pack's
 * own metadata/structure. It does not inject a shader into arbitrary game processes.
 */
final class TexturePackProcessor {
    enum Format { JAVA, BEDROCK }

    static final class PackInfo {
        final Format format;
        final String rootPrefix;
        final String metadataPath;
        PackInfo(Format f, String p, String m) {
            format = f;
            rootPrefix = p;
            metadataPath = m;
        }
        String outputExtension() { return format == Format.BEDROCK ? ".mcpack" : ".zip"; }
        String formatLabel() { return format == Format.BEDROCK ? "MINECRAFT BEDROCK RESOURCE PACK" : "MINECRAFT JAVA RESOURCE PACK"; }
    }

    static final class Result {
        final int converted;
        final int skipped;
        final long outputBytes;
        final Format format;
        Result(int c, int s, long b, Format f) {
            converted = c; skipped = s; outputBytes = b; format = f;
        }
    }

    private static final int MAX_ARCHIVE_ENTRIES = 30000;
    private static final long MAX_ARCHIVE_BYTES = 512L * 1024L * 1024L;
    private static final int MAX_TEXTURE_BYTES = 32 * 1024 * 1024;
    private static final long MAX_TEXTURE_PIXELS = 6_000_000L;

    private TexturePackProcessor() { }

    static PackInfo inspect(File archive) throws Exception {
        if (archive == null || !archive.isFile() || archive.length() < 22 || archive.length() > MAX_ARCHIVE_BYTES) {
            throw new IllegalArgumentException("File pack tidak valid atau melebihi 512 MB");
        }
        try (ZipFile zip = new ZipFile(archive)) {
            String javaMeta = findShallowest(zip, "pack.mcmeta");
            String bedrockMeta = findShallowest(zip, "manifest.json");
            if (javaMeta == null && bedrockMeta == null) {
                throw new IllegalArgumentException("Pack tidak dikenali. Pilih Java resource pack (.zip) atau Bedrock resource pack (.mcpack)");
            }
            if (javaMeta != null && (bedrockMeta == null || depth(javaMeta) <= depth(bedrockMeta))) {
                return new PackInfo(Format.JAVA, prefixOf(javaMeta), javaMeta);
            }
            return new PackInfo(Format.BEDROCK, prefixOf(bedrockMeta), bedrockMeta);
        }
    }

    static Result convert(File source, File output, int pixelBlock) throws Exception {
        if (pixelBlock != 2 && pixelBlock != 3 && pixelBlock != 4 && pixelBlock != 6 && pixelBlock != 8) {
            throw new IllegalArgumentException("Ukuran pixel tidak valid");
        }
        PackInfo info = inspect(source);
        int converted = 0;
        int skipped = 0;
        int entries = 0;
        long expandedBytes = 0L;
        try (ZipFile zip = new ZipFile(source);
             FileOutputStream fileOut = new FileOutputStream(output);
             ZipOutputStream out = new ZipOutputStream(fileOut)) {
            Enumeration<? extends ZipEntry> enumeration = zip.entries();
            byte[] buffer = new byte[32 * 1024];
            while (enumeration.hasMoreElements()) {
                ZipEntry entry = enumeration.nextElement();
                if (++entries > MAX_ARCHIVE_ENTRIES) throw new IllegalArgumentException("Pack memiliki terlalu banyak file");
                if (entry.getSize() > 0) {
                    expandedBytes += entry.getSize();
                    if (expandedBytes > MAX_ARCHIVE_BYTES) throw new IllegalArgumentException("Total isi resource pack melebihi batas aman 512 MB");
                }
                String rawName = entry.getName().replace('\\', '/');
                if (!rawName.startsWith(info.rootPrefix)) continue;
                String name = rawName.substring(info.rootPrefix.length());
                if (name.isEmpty() || name.startsWith("../") || name.contains("/../")) continue;
                // A Java client.jar is also a ZIP. Export only resource-pack content, never class files or META-INF.
                if (info.format == Format.JAVA
                        && !("pack.mcmeta".equals(name) || "pack.png".equals(name)
                        || name.startsWith("assets/") || name.startsWith("overlays/"))) continue;
                ZipEntry next = new ZipEntry(name);
                if (entry.getTime() > 0) next.setTime(entry.getTime());
                out.putNextEntry(next);
                if (!entry.isDirectory()) {
                    try (InputStream in = zip.getInputStream(entry)) {
                        if ("manifest.json".equals(name) && info.format == Format.BEDROCK) {
                            out.write(regenerateBedrockManifest(readLimited(in, MAX_TEXTURE_BYTES)));
                        } else if (isTexturePng(name) && entry.getSize() <= MAX_TEXTURE_BYTES) {
                            byte[] original = readLimited(in, MAX_TEXTURE_BYTES);
                            byte[] transformed = pixelatePng(original, pixelBlock);
                            if (transformed != null) {
                                out.write(transformed);
                                converted++;
                            } else {
                                out.write(original);
                                skipped++;
                            }
                        } else {
                            // Stream non-PNG and oversized assets directly to avoid large temporary allocations.
                            transfer(in, out, MAX_ARCHIVE_BYTES);
                            if (isTexturePng(name)) skipped++;
                        }
                    }
                }
                out.closeEntry();
            }
            out.finish();
        }
        if (converted == 0) {
            // Do not leave a file that looks like a successful pixel pack.
            // The caller deletes the output on this exception.
            throw new IllegalArgumentException("Tidak ada tekstur PNG di folder textures/ yang bisa diproses. TGA dan format lain dipertahankan tanpa perubahan.");
        }
        return new Result(converted, skipped, output.length(), info.format);
    }

    private static String findShallowest(ZipFile zip, String suffix) {
        String best = null;
        Enumeration<? extends ZipEntry> entries = zip.entries();
        int seen = 0;
        while (entries.hasMoreElements() && seen++ < MAX_ARCHIVE_ENTRIES) {
            String name = entries.nextElement().getName().replace('\\', '/');
            if (name.equals(suffix) || name.endsWith("/" + suffix)) {
                if (best == null || depth(name) < depth(best)) best = name;
            }
        }
        return best;
    }

    private static int depth(String path) {
        int count = 0;
        for (int i = 0; i < path.length(); i++) if (path.charAt(i) == '/') count++;
        return count;
    }

    private static String prefixOf(String metadataPath) {
        int slash = metadataPath.lastIndexOf('/');
        return slash < 0 ? "" : metadataPath.substring(0, slash + 1);
    }

    private static boolean isTexturePng(String path) {
        String lower = path.toLowerCase(java.util.Locale.ROOT);
        return lower.endsWith(".png") && lower.contains("textures/");
    }

    private static void transfer(InputStream in, OutputStream out, long max) throws Exception {
        byte[] buffer = new byte[32 * 1024];
        long total = 0;
        int n;
        while ((n = in.read(buffer)) != -1) {
            total += n;
            if (total > max) throw new IllegalArgumentException("Satu file dalam pack terlalu besar");
            out.write(buffer, 0, n);
        }
    }

    private static byte[] readLimited(InputStream in, int max) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[16 * 1024];
        int n;
        while ((n = in.read(buffer)) != -1) {
            if (out.size() + n > max) throw new IllegalArgumentException("File tekstur melebihi batas aman 32 MB");
            out.write(buffer, 0, n);
        }
        return out.toByteArray();
    }

    private static byte[] pixelatePng(byte[] input, int block) throws Exception {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(input, 0, input.length, bounds);
        int width = bounds.outWidth;
        int height = bounds.outHeight;
        if (width < 8 || height < 8 || width <= 0 || height <= 0
                || (long) width * (long) height > MAX_TEXTURE_PIXELS) return null;
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inPreferredConfig = Bitmap.Config.ARGB_8888;
        Bitmap original = BitmapFactory.decodeByteArray(input, 0, input.length, options);
        if (original == null) return null;
        Bitmap small = null;
        Bitmap pixel = null;
        try {
            int lowW = Math.max(1, (width + block - 1) / block);
            int lowH = Math.max(1, (height + block - 1) / block);
            small = Bitmap.createScaledBitmap(original, lowW, lowH, false);
            pixel = Bitmap.createScaledBitmap(small, width, height, false);
            ByteArrayOutputStream result = new ByteArrayOutputStream(Math.min(input.length, 1024 * 1024));
            if (!pixel.compress(Bitmap.CompressFormat.PNG, 100, result)) return null;
            return result.toByteArray();
        } finally {
            if (pixel != null && pixel != small && pixel != original) pixel.recycle();
            if (small != null && small != original) small.recycle();
            original.recycle();
        }
    }

    private static byte[] regenerateBedrockManifest(byte[] input) {
        try {
            JSONObject root = new JSONObject(new String(input, StandardCharsets.UTF_8));
            // Keep UUIDs when dependencies exist so linked packs continue to resolve correctly.
            JSONArray dependencies = root.optJSONArray("dependencies");
            boolean hasDependencies = dependencies != null && dependencies.length() > 0;
            JSONObject header = root.optJSONObject("header");
            JSONArray modules = root.optJSONArray("modules");
            if (!hasDependencies) {
                if (header != null) header.put("uuid", UUID.randomUUID().toString());
                if (modules != null) {
                    for (int i = 0; i < modules.length(); i++) {
                        JSONObject module = modules.optJSONObject(i);
                        if (module != null) module.put("uuid", UUID.randomUUID().toString());
                    }
                }
            }
            return root.toString(2).getBytes(StandardCharsets.UTF_8);
        } catch (Throwable ignored) {
            // Keep the user pack intact rather than emitting malformed metadata.
            return input;
        }
    }

    static void copyUriToFile(android.content.ContentResolver resolver, android.net.Uri uri, File target) throws Exception {
        try (InputStream in = resolver.openInputStream(uri); FileOutputStream out = new FileOutputStream(target)) {
            if (in == null) throw new IllegalArgumentException("Tidak dapat membaca file sumber");
            byte[] buffer = new byte[32 * 1024];
            long total = 0;
            int n;
            while ((n = in.read(buffer)) != -1) {
                total += n;
                if (total > MAX_ARCHIVE_BYTES) throw new IllegalArgumentException("Pack sumber melebihi 512 MB");
                out.write(buffer, 0, n);
            }
            out.flush();
        }
    }

    static void copyFileToUri(File source, android.content.ContentResolver resolver, android.net.Uri target) throws Exception {
        try (FileInputStream in = new FileInputStream(source); OutputStream out = resolver.openOutputStream(target, "wt")) {
            if (out == null) throw new IllegalArgumentException("Tidak dapat membuat file hasil");
            byte[] buffer = new byte[32 * 1024];
            int n;
            while ((n = in.read(buffer)) != -1) out.write(buffer, 0, n);
            out.flush();
        }
    }
}
