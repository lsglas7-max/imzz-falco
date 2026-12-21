package com.imzyyaxis.launcher;

import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * Creates a valid Bedrock resource-pack starter from reusable image assets in a Java shader ZIP.
 * It deliberately does not pretend to transpile Java GLSL into Bedrock RenderDragon programs.
 */
public final class BedrockShaderTemplateConverter {
    private static final long MAX_SOURCE_EXPANDED = 1024L * 1024L * 1024L;
    private static final long MAX_TEXTURE_BYTES = 128L * 1024L * 1024L;
    private static final int MAX_TEXTURES = 1500;
    private static final int MAX_SOURCE_ENTRIES = 60000;
    // Tiny deterministic PNG samples: neutral color and a non-metal/high-roughness MER map.
    private static final String SAMPLE_COLOR_PNG = "iVBORw0KGgoAAAANSUhEUgAAAAQAAAAECAYAAACp8Z5+AAAAG0lEQVR4nGPo6+v7v2DBgv8wmgGZA6IZCKoAANdPLEFp393iAAAAAElFTkSuQmCC";
    private static final String SAMPLE_MER_PNG = "iVBORw0KGgoAAAANSUhEUgAAAAQAAAAECAYAAACp8Z5+AAAAEUlEQVR4nGNgYHj2HxWTLAAA5/keUdzFLZYAAAAASUVORK5CYII=";

    public static final class Result {
        public final File mcpack;
        public final int shaderProgramsFound;
        public final int texturesCopied;
        public final long textureBytes;
        public final String message;
        Result(File file, int programs, int textures, long bytes, String message) {
            this.mcpack = file;
            this.shaderProgramsFound = programs;
            this.texturesCopied = textures;
            this.textureBytes = bytes;
            this.message = message;
        }
    }

    private BedrockShaderTemplateConverter() { }

    public static Result convert(InputStream source, File outputDirectory, String sourceName) throws IOException {
        if (source == null) throw new IOException("Shader ZIP tidak dapat dibuka.");
        if (!outputDirectory.exists() && !outputDirectory.mkdirs()) throw new IOException("Folder output tidak dapat dibuat.");
        String safeBase = sanitizeBase(sourceName == null ? "java-shader" : sourceName);
        File output = new File(outputDirectory, safeBase + "-bedrock-port-template.mcpack");
        int shaderPrograms = 0;
        int textures = 0;
        long expanded = 0;
        long textureBytes = 0;
        int sourceEntries = 0;
        final byte[] buffer = new byte[32 * 1024];
        UUID headerId = UUID.randomUUID();
        UUID moduleId = UUID.randomUUID();
        try (ZipInputStream input = new ZipInputStream(source);
             ZipOutputStream zip = new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(output)))) {
            ZipEntry entry;
            while ((entry = input.getNextEntry()) != null) {
                if (++sourceEntries > MAX_SOURCE_ENTRIES) throw new IOException("Shader ZIP memiliki terlalu banyak entri.");
                String name = entry.getName() == null ? "" : entry.getName().replace('\\', '/');
                if (name.startsWith("/") || name.matches("^[A-Za-z]:.*") || hasTraversal(name)) {
                    throw new IOException("Shader ZIP memiliki path traversal: " + name);
                }
                String lower = name.toLowerCase(Locale.ROOT);
                if (isShaderProgram(lower)) shaderPrograms++;
                boolean image = isImage(lower) && isReusableTexturePath(lower);
                ByteArrayOutputStream imageData = image ? new ByteArrayOutputStream() : null;
                int read;
                long entrySize = 0;
                while ((read = input.read(buffer)) != -1) {
                    entrySize += read;
                    expanded += read;
                    if (expanded > MAX_SOURCE_EXPANDED) throw new IOException("Shader ZIP melebihi batas pemeriksaan 1 GiB.");
                    if (imageData != null) {
                        if (entrySize > 24L * 1024L * 1024L || textureBytes + entrySize > MAX_TEXTURE_BYTES) {
                            imageData = null;
                            continue;
                        }
                        imageData.write(buffer, 0, read);
                    }
                }
                if (imageData != null && imageData.size() > 0 && textures < MAX_TEXTURES) {
                    byte[] imageBytes = imageData.toByteArray();
                    if (isValidImage(lower, imageBytes)) {
                        String targetName = "textures/axis_java_shader_import/" + String.format(Locale.ROOT, "%04d", textures) + "/" + sanitizeRelativeTexturePath(name);
                        putBytes(zip, targetName, imageBytes);
                        textureBytes += imageBytes.length;
                        textures++;
                    }
                }
                input.closeEntry();
            }
            if (expanded == 0) throw new IOException("Arsip shader kosong.");

            String manifest = "{\n" +
                    "  \"format_version\": 2,\n" +
                    "  \"header\": {\n" +
                    "    \"name\": \"AXIS Java Shader Port Template\",\n" +
                    "    \"description\": \"Reusable textures extracted from a Java shader ZIP. GLSL effects require a manual RenderDragon/Vibrant Visuals port.\",\n" +
                    "    \"uuid\": \"" + headerId + "\",\n" +
                    "    \"version\": [1, 0, 0],\n" +
                    "    \"min_engine_version\": [1, 21, 120]\n" +
                    "  },\n" +
                    "  \"modules\": [{\n" +
                    "    \"type\": \"resources\",\n" +
                    "    \"uuid\": \"" + moduleId + "\",\n" +
                    "    \"version\": [1, 0, 0]\n" +
                    "  }],\n" +
                    "  \"capabilities\": [\"pbr\"]\n" +
                    "}\n";
            putText(zip, "manifest.json", manifest);
            addPbrScaffold(zip);
            String report = "AXIS BEDROCK SHADER PORT REPORT\n\n" +
                    "Source: " + (sourceName == null ? "Java shader ZIP" : sourceName) + "\n" +
                    "GLSL shader programs detected: " + shaderPrograms + "\n" +
                    "Reusable image assets copied: " + textures + "\n" +
                    "Image asset bytes copied: " + textureBytes + "\n\n" +
                    "IMPORTANT: This pack is a Bedrock resource-pack starter. Java GLSL vertex/fragment/compute programs are NOT converted. Bedrock RenderDragon/Vibrant Visuals uses a different rendering/material pipeline. Reimplement lighting, shadow, fog and post-processing effects with Bedrock-supported resource-pack materials and deferred-rendering definitions.\n";
            putText(zip, "AXIS_SHADER_PORT_REPORT.txt", report);
            putText(zip, "README.txt", "AXIS BEDROCK SHADER PORT TEMPLATE\n\n" +
                    "1. Import this .mcpack into Minecraft Bedrock.\n" +
                    "2. Activate it in Global Resources or a world Resource Packs list.\n" +
                    "3. Use the textures in textures/axis_java_shader_import/ as source material for a manual Bedrock port.\n" +
                    "4. Java GLSL programs are not executable in Bedrock. This template does not claim that the original shader effects were converted.\n");
        } catch (IOException exception) {
            // Never leave a partial file that looks like a usable import.
            //noinspection ResultOfMethodCallIgnored
            output.delete();
            throw exception;
        }
        String message = textures > 0
                ? "Template PBR Bedrock dibuat. " + textures + " tekstur reusable disalin; " + shaderPrograms + " program GLSL tidak diterjemahkan dan perlu port manual. Memerlukan Bedrock 1.21.120+ serta dukungan Vibrant Visuals perangkat."
                : "Template PBR Bedrock dibuat, tetapi tidak ada tekstur reusable yang ditemukan. Efek GLSL tidak dikonversi; template tetap berisi contoh PBR kecil.";
        return new Result(output, shaderPrograms, textures, textureBytes, message);
    }

    public static File createStarterTemplate(File outputDirectory) throws IOException {
        if (!outputDirectory.exists() && !outputDirectory.mkdirs()) throw new IOException("Folder output tidak dapat dibuat.");
        File output = new File(outputDirectory, "AXIS-Bedrock-Shader-Port-Starter.mcpack");
        try (ZipOutputStream zip = new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(output)))) {
            UUID headerId = UUID.randomUUID();
            UUID moduleId = UUID.randomUUID();
            putText(zip, "manifest.json", "{\"format_version\":2,\"header\":{\"name\":\"AXIS Bedrock Vibrant Visuals PBR Starter\",\"description\":\"PBR starter resource pack. Requires a compatible Bedrock version/device.\",\"uuid\":\"" + headerId + "\",\"version\":[1,0,0],\"min_engine_version\":[1,21,120]},\"modules\":[{\"type\":\"resources\",\"uuid\":\"" + moduleId + "\",\"version\":[1,0,0]}],\"capabilities\":[\"pbr\"]}");
            addPbrScaffold(zip);
            putText(zip, "README.txt", "AXIS Bedrock PBR/Vibrant Visuals starter. Requires Minecraft Bedrock 1.21.120+ and a device/platform that supports Vibrant Visuals. This pack contains a small neutral sample texture set; Java GLSL shader programs cannot be loaded by Bedrock and must be reimplemented for RenderDragon/Vibrant Visuals. The included sample is a PBR scaffold, not a converted Java shader.");
            putText(zip, "AXIS_SHADER_PORT_REPORT.txt", "No Java shader was supplied. This is a valid PBR-capable starter template with a sample color + MER texture set, not a converted shader.");
        }
        return output;
    }

    private static boolean isShaderProgram(String name) {
        return name.endsWith(".vsh") || name.endsWith(".fsh") || name.endsWith(".glsl") || name.endsWith(".csh") || name.endsWith(".geom") || name.endsWith(".tesc") || name.endsWith(".tese");
    }

    private static boolean isImage(String name) {
        return name.endsWith(".png") || name.endsWith(".jpg") || name.endsWith(".jpeg") || name.endsWith(".tga");
    }

    /** Reject files that only have an image extension but are not recognizable image data. */
    private static boolean isValidImage(String name, byte[] data) {
        if (data == null) return false;
        if (name.endsWith(".png")) {
            if (data.length < 45) return false;
            byte[] signature = {(byte) 0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a};
            for (int i = 0; i < signature.length; i++) if (data[i] != signature[i]) return false;
            if (data[12] != 0x49 || data[13] != 0x48 || data[14] != 0x44 || data[15] != 0x52) return false;
            long width = readUnsignedInt(data, 16);
            long height = readUnsignedInt(data, 20);
            if (width == 0 || height == 0 || width > 16384 || height > 16384) return false;
            int end = data.length - 12;
            return data[end + 4] == 0x49 && data[end + 5] == 0x45 && data[end + 6] == 0x4e && data[end + 7] == 0x44;
        }
        if (name.endsWith(".jpg") || name.endsWith(".jpeg")) {
            return data.length >= 4 && (data[0] & 0xff) == 0xff && (data[1] & 0xff) == 0xd8
                    && (data[data.length - 2] & 0xff) == 0xff && (data[data.length - 1] & 0xff) == 0xd9;
        }
        if (name.endsWith(".tga")) {
            if (data.length < 18) return false;
            int imageType = data[2] & 0xff;
            int width = (data[12] & 0xff) | ((data[13] & 0xff) << 8);
            int height = (data[14] & 0xff) | ((data[15] & 0xff) << 8);
            int depth = data[16] & 0xff;
            boolean supportedType = imageType == 2 || imageType == 3 || imageType == 10 || imageType == 11;
            boolean supportedDepth = depth == 8 || depth == 16 || depth == 24 || depth == 32;
            return supportedType && supportedDepth && width > 0 && height > 0 && width <= 16384 && height <= 16384;
        }
        return false;
    }

    private static long readUnsignedInt(byte[] data, int offset) {
        return ((long) (data[offset] & 0xff) << 24)
                | ((long) (data[offset + 1] & 0xff) << 16)
                | ((long) (data[offset + 2] & 0xff) << 8)
                | (long) (data[offset + 3] & 0xff);
    }

    private static boolean isReusableTexturePath(String name) {
        return name.contains("/textures/") || name.startsWith("textures/") || name.startsWith("shaders/") || name.contains("/sky/") || name.startsWith("sky/");
    }

    private static String sanitizeRelativeTexturePath(String name) {
        StringBuilder safe = new StringBuilder();
        for (String part : name.split("/")) {
            if (part.isEmpty() || ".".equals(part)) continue;
            if ("..".equals(part)) throw new IllegalArgumentException("Path texture tidak aman.");
            String segment = part.replaceAll("[^A-Za-z0-9._-]", "_");
            if (segment.isEmpty()) segment = "asset";
            if (safe.length() > 0) safe.append('/');
            safe.append(segment);
        }
        return safe.length() == 0 ? "texture.png" : safe.toString();
    }

    private static void addPbrScaffold(ZipOutputStream zip) throws IOException {
        byte[] color = java.util.Base64.getDecoder().decode(SAMPLE_COLOR_PNG);
        byte[] mer = java.util.Base64.getDecoder().decode(SAMPLE_MER_PNG);
        putBytes(zip, "textures/blocks/axis_pbr_sample.png", color);
        putBytes(zip, "textures/blocks/axis_pbr_sample_mer.png", mer);
        putText(zip, "textures/blocks/axis_pbr_sample.texture_set.json",
                "{\"format_version\":\"1.21.30\",\"minecraft:texture_set\":{\"color\":\"axis_pbr_sample\",\"metalness_emissive_roughness\":\"axis_pbr_sample_mer\"}}\n");
    }

    private static String sanitizeBase(String value) {
        String base = value.replaceAll("(?i)\\.zip$", "").replaceAll("[^A-Za-z0-9_-]", "-");
        if (base.isEmpty()) base = "java-shader";
        return base.length() > 48 ? base.substring(0, 48) : base;
    }

    private static boolean hasTraversal(String path) {
        for (String part : path.split("/")) if (part.equals("..")) return true;
        return false;
    }

    private static void putText(ZipOutputStream zip, String name, String value) throws IOException {
        putBytes(zip, name, value.getBytes(StandardCharsets.UTF_8));
    }

    private static void putBytes(ZipOutputStream zip, String name, byte[] bytes) throws IOException {
        ZipEntry target = new ZipEntry(name);
        zip.putNextEntry(target);
        zip.write(bytes);
        zip.closeEntry();
    }
}
