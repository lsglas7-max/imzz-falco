package com.imzyyaxis.launcher;

import android.content.ContentResolver;
import android.content.Context;
import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** Imports Android-compatible ARM64 JRE archives without executing downloaded code. */
final class RuntimeArchiveManager {
    private static final long MAX_ARCHIVE_BYTES = 1024L * 1024L * 1024L;
    private static final long MAX_EXPANDED_BYTES = 1536L * 1024L * 1024L;
    private static final int MAX_ENTRIES = 50_000;

    private final Context context;
    private final File runtimesDir;

    RuntimeArchiveManager(Context context, File runtimesDir) {
        this.context = context.getApplicationContext();
        this.runtimesDir = runtimesDir;
        if (!runtimesDir.exists()) runtimesDir.mkdirs();
    }

    JSONObject importRuntime(Uri source) {
        File staging = new File(runtimesDir, ".import-" + UUID.randomUUID().toString().replace("-", ""));
        long total = 0;
        long compressedBytes = 0;
        int entries = 0;
        try {
            ContentResolver resolver = context.getContentResolver();
            InputStream sourceStream = resolver.openInputStream(source);
            if (sourceStream == null) throw new IllegalArgumentException("File runtime tidak dapat dibuka.");
            CountingInputStream counted = new CountingInputStream(sourceStream, MAX_ARCHIVE_BYTES);
            try (InputStream raw = counted;
                 ZipInputStream zip = new ZipInputStream(new BufferedInputStream(raw))) {
                ZipEntry entry;
                byte[] buffer = new byte[64 * 1024];
                while ((entry = zip.getNextEntry()) != null) {
                    entries++;
                    if (entries > MAX_ENTRIES) throw new IllegalArgumentException("Arsip runtime memiliki terlalu banyak file.");
                    String relative = safeZipPath(entry.getName());
                    if (relative.isEmpty()) continue;
                    File out = new File(staging, relative);
                    String base = staging.getCanonicalPath() + File.separator;
                    if (!out.getCanonicalPath().startsWith(base)) throw new SecurityException("Path di dalam ZIP tidak aman.");
                    if (entry.isDirectory()) {
                        if (!out.isDirectory() && !out.mkdirs()) throw new IllegalStateException("Folder runtime tidak dapat dibuat.");
                    } else {
                        File parent = out.getParentFile();
                        if (parent != null && !parent.exists() && !parent.mkdirs()) throw new IllegalStateException("Folder runtime tidak dapat dibuat.");
                        long fileSize = 0;
                        try (FileOutputStream file = new FileOutputStream(out)) {
                            int read;
                            while ((read = zip.read(buffer)) != -1) {
                                fileSize += read;
                                total += read;
                                if (fileSize > 256L * 1024L * 1024L || total > MAX_EXPANDED_BYTES) {
                                    throw new IllegalArgumentException("Arsip runtime melewati batas ukuran ekstraksi.");
                                }
                                file.write(buffer, 0, read);
                            }
                            file.getFD().sync();
                        }
                    }
                    zip.closeEntry();
                }
                compressedBytes = counted.getCount();
            }
            if (total <= 0 || compressedBytes <= 0 || compressedBytes > MAX_ARCHIVE_BYTES) {
                throw new IllegalArgumentException("Arsip runtime kosong atau melewati batas ukuran 1 GB.");
            }

            File javaBinary = findNamedFile(staging, "java", 6);
            File jvmLibrary = findNamedFile(staging, "libjvm.so", 8);
            if (javaBinary == null || jvmLibrary == null || javaBinary.getParentFile() == null
                    || !"bin".equalsIgnoreCase(javaBinary.getParentFile().getName())) {
                throw new IllegalArgumentException("Runtime tidak valid: bin/java dan libjvm.so tidak ditemukan.");
            }
            if (readElfMachine(javaBinary) != 183 || readElfMachine(jvmLibrary) != 183) {
                throw new IllegalArgumentException("bin/java dan libjvm.so harus berupa ELF ARM64 (AArch64).");
            }
            JSONObject javaElf = AxisNativeEngine.inspectElf(javaBinary.getAbsolutePath(), false);
            if (!javaElf.optBoolean("ok", false)) {
                throw new IllegalArgumentException("bin/java gagal melewati pemeriksaan ELF: " + javaElf.optString("error", "unknown"));
            }
            String interpreter = javaElf.optString("interpreter", "");
            if (!"/system/bin/linker64".equals(interpreter)) {
                throw new IllegalArgumentException("Runtime bukan executable Android/Bionic ARM64. PT_INTERP harus /system/bin/linker64, ditemukan: " + (interpreter.isEmpty() ? "tidak ada" : interpreter));
            }
            JSONObject jvmElf = AxisNativeEngine.inspectElf(jvmLibrary.getAbsolutePath(), true);
            if (!jvmElf.optBoolean("ok", false) || !jvmElf.optBoolean("jniCreateJavaVmExport", false)) {
                throw new IllegalArgumentException("libjvm.so tidak valid atau tidak mengekspor JNI_CreateJavaVM.");
            }
            if (!javaBinary.setExecutable(true, false)) {
                throw new IllegalArgumentException("bin/java tidak dapat diberi izin executable dalam direktori runtime.");
            }

            File runtimeRoot = javaBinary.getParentFile().getParentFile();
            String runtimeRootCanonical = runtimeRoot.getCanonicalPath();
            String jvmCanonical = jvmLibrary.getCanonicalPath();
            if (!jvmCanonical.startsWith(runtimeRootCanonical + File.separator)) {
                throw new IllegalArgumentException("bin/java dan libjvm.so berasal dari root runtime yang berbeda.");
            }
            String runtimeRootRelative = relativePath(staging, runtimeRoot);
            String javaRelative = relativePath(staging, javaBinary);
            String version = readRuntimeVersion(runtimeRoot);
            String id = "arm64-" + (version.isEmpty() ? "custom" : version.replaceAll("[^A-Za-z0-9._-]", "_"))
                    + "-" + UUID.randomUUID().toString().substring(0, 8);
            File destination = new File(runtimesDir, id);

            JSONObject info = new JSONObject();
            info.put("id", id);
            info.put("version", version.isEmpty() ? "Unknown" : version);
            info.put("architecture", "aarch64");
            info.put("root", runtimeRootRelative);
            info.put("java", javaRelative);
            info.put("jvmLibrary", relativePath(staging, jvmLibrary));
            info.put("javaInRoot", relativePath(runtimeRoot, javaBinary));
            info.put("jvmInRoot", relativePath(runtimeRoot, jvmLibrary));
            info.put("javaMajor", MinecraftRuntimeProfile.parseRuntimeMajor(version));
            info.put("size", total);
            info.put("compressedSize", compressedBytes);
            info.put("importedAt", System.currentTimeMillis());
            info.put("structureVerified", true);
            info.put("bionicCompatible", true);
            info.put("bionicInterpreter", interpreter);
            info.put("jniCreateJavaVmExport", true);
            info.put("sourceVerified", false);
            info.put("executionVerified", false);
            info.put("launchReady", false);
            info.put("executionMode", "ANDROID_LINKER64_CHILD_PROCESS");
            info.put("note", "bin/java ELF AArch64 dengan PT_INTERP Android/Bionic dan libjvm.so dengan JNI_CreateJavaVM terdeteksi. Uji java -version melalui /system/bin/linker64 masih wajib dijalankan pada perangkat.");
            writeText(new File(staging, "axis-runtime.json"), info.toString(2));
            if (!staging.renameTo(destination)) throw new IllegalStateException("Runtime lolos validasi tetapi gagal dipindahkan.");
            return new JSONObject().put("ok", true).put("message", "Runtime Android/Bionic ARM64 berhasil diimpor dan divalidasi. Jalankan Test JVM di perangkat sebelum runtime dipakai untuk game.").put("runtime", info);
        } catch (Exception e) {
            deleteRecursively(staging);
            return failure("Import runtime gagal: " + safeMessage(e));
        }
    }

    JSONArray listRuntimes() {
        JSONArray result = new JSONArray();
        File[] children = runtimesDir.listFiles();
        if (children == null) return result;
        for (File child : children) {
            if (!child.isDirectory() || child.getName().startsWith(".import-")) continue;
            File metadata = new File(child, "axis-runtime.json");
            if (!metadata.isFile()) continue;
            try (FileInputStream in = new FileInputStream(metadata)) {
                byte[] bytes = new byte[(int) Math.min(metadata.length(), 64 * 1024)];
                int count = in.read(bytes);
                if (count > 0) result.put(new JSONObject(new String(bytes, 0, count, StandardCharsets.UTF_8)));
            } catch (Exception ignored) {
            }
        }
        return result;
    }

    private static String safeZipPath(String name) {
        if (name == null || name.trim().isEmpty()) return "";
        String normalized = name.replace('\\', '/');
        if (normalized.startsWith("/") || normalized.matches("^[A-Za-z]:.*")) throw new SecurityException("Arsip ZIP berisi absolute path.");
        String[] parts = normalized.split("/");
        StringBuilder result = new StringBuilder();
        for (String part : parts) {
            if (part.isEmpty() || part.equals(".")) continue;
            if (part.equals("..") || part.indexOf('\0') >= 0) throw new SecurityException("Arsip ZIP berisi path traversal.");
            if (result.length() > 0) result.append(File.separator);
            result.append(part);
        }
        return result.toString();
    }

    private static File findNamedFile(File root, String name, int maxDepth) {
        return findNamedFile(root, name, 0, maxDepth);
    }

    private static File findNamedFile(File root, String name, int depth, int maxDepth) {
        if (root == null || depth > maxDepth) return null;
        File[] files = root.listFiles();
        if (files == null) return null;
        for (File file : files) {
            if (file.isFile() && name.equals(file.getName())
                    && ("java".equals(name) ? file.getParentFile() != null && "bin".equalsIgnoreCase(file.getParentFile().getName()) : true)) return file;
        }
        for (File file : files) {
            if (file.isDirectory()) {
                File found = findNamedFile(file, name, depth + 1, maxDepth);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static int readElfMachine(File file) throws Exception {
        try (FileInputStream in = new FileInputStream(file)) {
            byte[] header = new byte[20];
            int offset = 0;
            while (offset < header.length) {
                int count = in.read(header, offset, header.length - offset);
                if (count < 0) return -1;
                offset += count;
            }
            if (header[0] != 0x7f || header[1] != 'E' || header[2] != 'L' || header[3] != 'F') return -1;
            return (header[18] & 0xff) | ((header[19] & 0xff) << 8);
        }
    }

    private static String readRuntimeVersion(File root) {
        File release = new File(root, "release");
        if (!release.isFile()) return "";
        try (FileInputStream in = new FileInputStream(release)) {
            byte[] data = new byte[(int) Math.min(release.length(), 64 * 1024)];
            int size = in.read(data);
            String text = new String(data, 0, Math.max(0, size), StandardCharsets.UTF_8);
            for (String line : text.split("\\n")) {
                if (line.startsWith("JAVA_VERSION=")) return line.substring("JAVA_VERSION=".length()).replace("\"", "").trim();
            }
        } catch (Exception ignored) {
        }
        return "";
    }

    private static String relativePath(File base, File child) throws Exception {
        String root = base.getCanonicalPath();
        String path = child.getCanonicalPath();
        if (path.equals(root)) return "";
        if (!path.startsWith(root + File.separator)) throw new SecurityException("Runtime path keluar dari direktori.");
        return path.substring(root.length() + 1).replace(File.separatorChar, '/');
    }

    private static void writeText(File file, String value) throws Exception {
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write(value.getBytes(StandardCharsets.UTF_8));
            out.getFD().sync();
        }
    }

    private static JSONObject failure(String text) {
        try { return new JSONObject().put("ok", false).put("message", text); }
        catch (JSONException ignored) { return new JSONObject(); }
    }

    private static String safeMessage(Exception e) {
        return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
    }

    private static final class CountingInputStream extends FilterInputStream {
        private final long maximum;
        private long count;

        CountingInputStream(InputStream input, long maximum) {
            super(input);
            this.maximum = maximum;
        }

        @Override
        public int read() throws IOException {
            int value = super.read();
            if (value != -1) addCount(1);
            return value;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            int value = super.read(buffer, offset, length);
            if (value > 0) addCount(value);
            return value;
        }

        private void addCount(int amount) throws IOException {
            count += amount;
            if (count > maximum) throw new IOException("Arsip runtime melebihi batas ukuran 1 GB.");
        }

        long getCount() { return count; }
    }

    private static boolean deleteRecursively(File file) {
        if (file == null || !file.exists()) return true;
        File[] children = file.listFiles();
        if (children != null) for (File child : children) if (!deleteRecursively(child)) return false;
        return file.delete() || !file.exists();
    }
}
