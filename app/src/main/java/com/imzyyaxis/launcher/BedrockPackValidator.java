package com.imzyyaxis.launcher;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** Streaming validator for official Minecraft Bedrock import containers. */
public final class BedrockPackValidator {
    public static final int MAX_ENTRIES = 60000;
    public static final long MAX_EXPANDED_BYTES = 2L * 1024L * 1024L * 1024L;
    private static final int MAX_MANIFEST_BYTES = 1024 * 1024;
    private static final long MAX_NESTED_ARCHIVE_BYTES = 256L * 1024L * 1024L;

    private BedrockPackValidator() { }

    public static final class Result {
        public final boolean valid;
        public final String kind;
        public final String message;
        public final int entries;
        public final long expandedBytes;
        public final boolean manifestFound;
        public final int nestedPackCount;

        Result(boolean valid, String kind, String message, int entries, long expandedBytes,
               boolean manifestFound, int nestedPackCount) {
            this.valid = valid;
            this.kind = kind;
            this.message = message;
            this.entries = entries;
            this.expandedBytes = expandedBytes;
            this.manifestFound = manifestFound;
            this.nestedPackCount = nestedPackCount;
        }
    }

    public static Result validate(InputStream source, String fileName) {
        return validate(source, fileName, null);
    }

    /** Optional app-cache directory keeps nested MCADDON validation off the Java heap. */
    public static Result validate(InputStream source, String fileName, File temporaryDirectory) {
        if (source == null) return fail("unknown", "File tidak dapat dibuka.", 0, 0, false, 0);
        String lower = fileName == null ? "" : fileName.toLowerCase(Locale.ROOT);
        String kind;
        if (lower.endsWith(".mcpack")) kind = "resource-or-behavior-pack";
        else if (lower.endsWith(".mcaddon")) kind = "addon";
        else if (lower.endsWith(".mcworld")) kind = "world";
        else if (lower.endsWith(".mctemplate")) kind = "world-template";
        else if (lower.endsWith(".zip")) kind = "zip-pack-candidate";
        else return fail("unknown", "Format tidak didukung. Gunakan .mcpack, .mcaddon, .mcworld, .mctemplate, atau ZIP resource pack.", 0, 0, false, 0);

        int count = 0;
        int nestedPacks = 0;
        int nestedEntries = 0;
        long expanded = 0;
        boolean manifest = false;
        boolean levelDat = false;
        boolean worldDb = false;
        boolean zipReadable = false;
        final byte[] buffer = new byte[32 * 1024];
        try (ZipInputStream zip = new ZipInputStream(source)) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                zipReadable = true;
                if (++count + nestedEntries > MAX_ENTRIES) return fail(kind, "Arsip memiliki terlalu banyak entri gabungan.", count + nestedEntries, expanded, manifest, nestedPacks);
                String rawName = entry.getName() == null ? "" : entry.getName();
                String name = rawName.replace('\\', '/');
                if (name.startsWith("/") || name.matches("^[A-Za-z]:.*") || hasTraversal(name)) {
                    return fail(kind, "Arsip ditolak karena memiliki path yang tidak aman.", count, expanded, manifest, nestedPacks);
                }
                String normalized = stripLeadingDotSlash(name).toLowerCase(Locale.ROOT);
                if (normalized.equals("level.dat")) levelDat = true;
                if ((normalized.equals("db") || normalized.startsWith("db/")) && !entry.isDirectory()) worldDb = true;
                if (normalized.equals("manifest.json")) manifest = true;

                boolean nestedPackEntry = "addon".equals(kind)
                        && (normalized.endsWith(".mcpack") || normalized.endsWith(".mcworld"))
                        && !entry.isDirectory();
                File nestedArchive = null;
                OutputStream nestedOutput = null;
                if (nestedPackEntry) {
                    File tempDir = temporaryDirectory;
                    if (tempDir != null && !tempDir.isDirectory() && !tempDir.mkdirs()) {
                        return fail(kind, "Folder cache untuk validasi MCADDON tidak dapat dibuat.", count, expanded, manifest, nestedPacks);
                    }
                    nestedArchive = File.createTempFile("axis-bedrock-inner-", ".zip", tempDir);
                    try {
                        nestedOutput = new FileOutputStream(nestedArchive);
                    } catch (IOException exception) {
                        //noinspection ResultOfMethodCallIgnored
                        nestedArchive.delete();
                        throw exception;
                    }
                }
                ByteArrayOutputStream manifestBytes = normalized.equals("manifest.json") ? new ByteArrayOutputStream() : null;
                long nestedArchiveBytes = 0;
                try {
                    int read;
                    while ((read = zip.read(buffer)) != -1) {
                        expanded += read;
                        if (expanded > MAX_EXPANDED_BYTES) return fail(kind, "Ukuran hasil ekstraksi melebihi batas aman 2 GiB.", count, expanded, manifest, nestedPacks);
                        if (manifestBytes != null) {
                            if (manifestBytes.size() + read > MAX_MANIFEST_BYTES) return fail(kind, "manifest.json terlalu besar.", count, expanded, manifest, nestedPacks);
                            manifestBytes.write(buffer, 0, read);
                        }
                        if (nestedOutput != null) {
                            nestedArchiveBytes += read;
                            if (nestedArchiveBytes > MAX_NESTED_ARCHIVE_BYTES) {
                                return fail(kind, "Pack di dalam MCADDON melebihi batas validasi 256 MiB.", count, expanded, manifest, nestedPacks);
                            }
                            nestedOutput.write(buffer, 0, read);
                        }
                    }
                    if (nestedOutput != null) {
                        nestedOutput.close();
                        nestedOutput = null;
                    }
                    if (manifestBytes != null && !looksLikePackManifest(manifestBytes.toByteArray())) {
                        return fail(kind, "manifest.json tidak memiliki struktur pack Bedrock yang dikenali.", count, expanded, false, nestedPacks);
                    }
                    zip.closeEntry();
                    if (nestedArchive != null) {
                        try (FileInputStream nestedInput = new FileInputStream(nestedArchive)) {
                            String nestedName = normalized.substring(normalized.lastIndexOf('/') + 1);
                            Result nestedResult = validate(nestedInput, nestedName, temporaryDirectory);
                            if (!nestedResult.valid) {
                                return fail(kind, "Pack di dalam MCADDON tidak valid (" + nestedName + "): " + nestedResult.message,
                                        count + nestedEntries, expanded, manifest, nestedPacks);
                            }
                            nestedPacks++;
                            nestedEntries += nestedResult.entries;
                            expanded += nestedResult.expandedBytes;
                            if (count + nestedEntries > MAX_ENTRIES) {
                                return fail(kind, "Jumlah entri gabungan MCADDON terlalu banyak.", count + nestedEntries, expanded, manifest, nestedPacks);
                            }
                            if (expanded > MAX_EXPANDED_BYTES) {
                                return fail(kind, "Ukuran hasil gabungan MCADDON melebihi batas aman 2 GiB.", count + nestedEntries, expanded, manifest, nestedPacks);
                            }
                        }
                    }
                } finally {
                    if (nestedOutput != null) {
                        try { nestedOutput.close(); } catch (IOException ignored) { }
                    }
                    if (nestedArchive != null) {
                        //noinspection ResultOfMethodCallIgnored
                        nestedArchive.delete();
                    }
                }
            }
        } catch (IOException exception) {
            return fail(kind, "Arsip ZIP rusak atau tidak dapat dibaca: " + safeMessage(exception), count, expanded, manifest, nestedPacks);
        }
        if (!zipReadable || count == 0) return fail(kind, "Arsip kosong atau bukan ZIP yang valid.", count, expanded, manifest, nestedPacks);

        boolean valid;
        String message;
        switch (kind) {
            case "world":
                valid = levelDat && worldDb;
                message = valid ? "Struktur world Bedrock ditemukan." : "World harus memiliki level.dat dan folder db/.";
                break;
            case "world-template":
                valid = manifest && levelDat && worldDb;
                message = valid ? "World template Bedrock terdeteksi." : "Template harus memiliki manifest.json, level.dat, dan db/.";
                break;
            case "addon":
                valid = nestedPacks > 0 || manifest;
                message = valid ? "Kontainer Add-On Bedrock terdeteksi." : "MCADDON harus berisi MCpack/MCworld atau manifest pack.";
                break;
            default:
                valid = manifest;
                message = valid ? "Manifest resource/behavior pack ditemukan." : "MCpack/ZIP Bedrock harus memiliki manifest.json di root.";
                break;
        }
        return new Result(valid, kind, message, count + nestedEntries, expanded, manifest, nestedPacks);
    }

    private static boolean looksLikePackManifest(byte[] bytes) {
        String text = new String(bytes, java.nio.charset.StandardCharsets.UTF_8);
        if (!isBalancedJsonObject(text)) return false;
        String header = extractObjectForKey(text, "header");
        String modules = extractArrayForKey(text, "modules");
        if (header == null || modules == null) return false;
        if (!hasValidUuidField(header) || !hasVersionField(header)) return false;

        int validModules = 0;
        int cursor = 0;
        while (cursor < modules.length()) {
            int open = modules.indexOf('{', cursor);
            if (open < 0) break;
            int close = findMatching(modules, open, '{', '}');
            if (close < 0) return false;
            String module = modules.substring(open, close + 1);
            String type = stringField(module, "type");
            if (type == null || !isKnownModuleType(type) || !hasValidUuidField(module) || !hasVersionField(module)) return false;
            validModules++;
            cursor = close + 1;
        }
        return validModules > 0;
    }

    private static boolean isKnownModuleType(String type) {
        return "resources".equals(type) || "data".equals(type) || "script".equals(type)
                || "world_template".equals(type) || "skin_pack".equals(type);
    }

    private static boolean hasValidUuidField(String object) {
        String uuid = stringField(object, "uuid");
        return uuid != null && uuid.matches("(?i)[0-9a-f]{8}-[0-9a-f]{4}-[1-5][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}");
    }

    private static boolean hasVersionField(String object) {
        return java.util.regex.Pattern.compile("\"version\"\\s*:\\s*\\[\\s*\\d+\\s*,\\s*\\d+\\s*,\\s*\\d+\\s*\\]").matcher(object).find()
                || java.util.regex.Pattern.compile("\"version\"\\s*:\\s*\"[^\"]+\"").matcher(object).find();
    }

    private static String stringField(String object, String key) {
        java.util.regex.Matcher matcher = java.util.regex.Pattern.compile("\"" + java.util.regex.Pattern.quote(key) + "\"\\s*:\\s*\"([^\"]*)\"").matcher(object);
        return matcher.find() ? matcher.group(1) : null;
    }

    private static String extractObjectForKey(String json, String key) {
        java.util.regex.Matcher matcher = java.util.regex.Pattern.compile("\"" + java.util.regex.Pattern.quote(key) + "\"\\s*:\\s*\\{").matcher(json);
        if (!matcher.find()) return null;
        int open = matcher.end() - 1;
        int close = findMatching(json, open, '{', '}');
        return close < 0 ? null : json.substring(open, close + 1);
    }

    private static String extractArrayForKey(String json, String key) {
        java.util.regex.Matcher matcher = java.util.regex.Pattern.compile("\"" + java.util.regex.Pattern.quote(key) + "\"\\s*:\\s*\\[").matcher(json);
        if (!matcher.find()) return null;
        int open = matcher.end() - 1;
        int close = findMatching(json, open, '[', ']');
        return close < 0 ? null : json.substring(open + 1, close);
    }

    private static boolean isBalancedJsonObject(String json) {
        if (json == null) return false;
        String value = json.trim();
        if (value.length() < 2 || value.charAt(0) != '{' || value.charAt(value.length() - 1) != '}') return false;
        boolean quoted = false;
        boolean escaped = false;
        int objects = 0;
        int arrays = 0;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (quoted) {
                if (escaped) escaped = false;
                else if (c == '\\') escaped = true;
                else if (c == '\"') quoted = false;
                continue;
            }
            if (c == '\"') quoted = true;
            else if (c == '{') objects++;
            else if (c == '}') { if (--objects < 0) return false; }
            else if (c == '[') arrays++;
            else if (c == ']') { if (--arrays < 0) return false; }
        }
        return !quoted && objects == 0 && arrays == 0;
    }

    private static int findMatching(String value, int start, char open, char close) {
        boolean quoted = false;
        boolean escaped = false;
        int depth = 0;
        for (int i = start; i < value.length(); i++) {
            char c = value.charAt(i);
            if (quoted) {
                if (escaped) escaped = false;
                else if (c == '\\') escaped = true;
                else if (c == '\"') quoted = false;
                continue;
            }
            if (c == '\"') quoted = true;
            else if (c == open) depth++;
            else if (c == close && --depth == 0) return i;
        }
        return -1;
    }

    private static boolean hasTraversal(String path) {
        String[] parts = path.split("/");
        for (String part : parts) if (part.equals("..")) return true;
        return false;
    }

    private static String stripLeadingDotSlash(String value) {
        while (value.startsWith("./")) value = value.substring(2);
        return value;
    }

    private static Result fail(String kind, String message, int entries, long bytes, boolean manifest, int nested) {
        return new Result(false, kind, message, entries, bytes, manifest, nested);
    }

    private static String safeMessage(Exception exception) {
        String message = exception.getMessage();
        return message == null ? exception.getClass().getSimpleName() : message.replace('\n', ' ');
    }
}
