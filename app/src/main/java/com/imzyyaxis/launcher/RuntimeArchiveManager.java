package com.imzyyaxis.launcher;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;

import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream;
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
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** Imports Android/Bionic ARM64 runtimes and bootstraps the pinned Java 21 distribution. */
final class RuntimeArchiveManager {
    private static final long MAX_ARCHIVE_BYTES = 1024L * 1024L * 1024L;
    private static final long MAX_DOWNLOAD_BYTES = 128L * 1024L * 1024L;
    private static final long MAX_EXPANDED_BYTES = 1536L * 1024L * 1024L;
    private static final long MAX_SINGLE_FILE_BYTES = 256L * 1024L * 1024L;
    private static final int MAX_ENTRIES = 50_000;

    // Pinned to the ARM64 Android/Bionic Java 21 build used by Amethyst's JRE manager.
    private static final String JAVA21_URL = "https://github.com/AngelAuraMC/angelauramc-openjdk-build/releases/download/download_jre21/jre21-android-arm64.tar.xz";
    private static final String JAVA21_SHA256 = "8d41ec401ee59f7722df60ed991f81ad146e130452804bfdd8a05d3436f7bbfe";
    private static final String JAVA21_SOURCE = "AngelAuraMC Android OpenJDK 21 ARM64 (Amethyst JRE distribution)";

    interface ProgressListener {
        void onProgress(long downloadedBytes, long totalBytes);
    }

    private final Context context;
    private final File runtimesDir;

    RuntimeArchiveManager(Context context, File runtimesDir) {
        this.context = context.getApplicationContext();
        this.runtimesDir = runtimesDir;
        if (!runtimesDir.exists()) runtimesDir.mkdirs();
    }

    JSONObject importRuntime(Uri source) {
        if (source == null) return failure("File runtime tidak dipilih.");
        try {
            ContentResolver resolver = context.getContentResolver();
            InputStream sourceStream = resolver.openInputStream(source);
            if (sourceStream == null) throw new IOException("File runtime tidak dapat dibuka.");
            try (InputStream ownedStream = sourceStream) {
                return importRuntimeStream(ownedStream, displayName(resolver, source), false,
                        "", "", 0);
            }
        } catch (Exception exception) {
            return failure("Import runtime gagal: " + safeMessage(exception));
        }
    }

    /** Downloads, hash-verifies and imports the recommended Android/Bionic Java 21 ARM64 JRE. */
    JSONObject downloadRecommendedJava21(ProgressListener listener) {
        File archive = new File(runtimesDir, ".download-jre21-arm64-" + UUID.randomUUID() + ".tar.xz");
        try {
            DownloadResult downloaded = downloadPinnedArchive(archive, listener);
            JSONObject result;
            try (InputStream input = new FileInputStream(archive)) {
                result = importRuntimeStream(input, JAVA21_SOURCE, true,
                        JAVA21_SHA256, JAVA21_URL, 21);
            }
            if (result.optBoolean("ok", false)) {
                JSONObject runtime = result.optJSONObject("runtime");
                if (runtime != null) {
                    runtime.put("downloadedFrom", JAVA21_URL);
                    runtime.put("sourceSha256", downloaded.sha256);
                    runtime.put("recommendedRuntime", true);
                }
                result.put("message", "Java 21 Android/Bionic ARM64 berhasil diunduh, checksum SHA-256 cocok, dan struktur runtime lolos validasi. Jalankan Test JVM di perangkat sebelum dipakai.");
            }
            return result;
        } catch (Exception exception) {
            return failure("Download Java 21 gagal: " + safeMessage(exception));
        } finally {
            if (archive.exists()) archive.delete();
        }
    }

    private JSONObject importRuntimeStream(InputStream source, String sourceName,
            boolean sourceVerified, String sourceSha256, String sourceUrl,
            int requiredMajor) {
        File staging = new File(runtimesDir, ".import-" + UUID.randomUUID().toString().replace("-", ""));
        long expandedBytes;
        long compressedBytes;
        String format;
        try {
            if (!staging.mkdirs() && !staging.isDirectory()) {
                throw new IOException("Folder sementara runtime tidak dapat dibuat.");
            }
            try (CountingInputStream counted = new CountingInputStream(source, MAX_ARCHIVE_BYTES);
                 BufferedInputStream buffered = new BufferedInputStream(counted)) {
                format = detectArchiveFormat(buffered);
                if ("tar.xz".equals(format)) {
                    try (XZCompressorInputStream xz = new XZCompressorInputStream(buffered);
                         CountingInputStream expandedTar = new CountingInputStream(xz, MAX_EXPANDED_BYTES + 64L * 1024L * 1024L);
                         TarArchiveInputStream tar = new TarArchiveInputStream(expandedTar)) {
                        expandedBytes = extractTarXz(tar, staging);
                    }
                } else if ("zip".equals(format)) {
                    try (ZipInputStream zip = new ZipInputStream(buffered)) {
                        expandedBytes = extractZip(zip, staging);
                    }
                } else {
                    throw new IllegalArgumentException("Format runtime tidak didukung. Gunakan ZIP atau TAR.XZ Android/Bionic ARM64.");
                }
                compressedBytes = counted.getCount();
            }
            if (expandedBytes <= 0 || compressedBytes <= 0 || compressedBytes > MAX_ARCHIVE_BYTES) {
                throw new IllegalArgumentException("Arsip runtime kosong atau melewati batas ukuran 1 GB.");
            }
            return validateAndInstall(staging, expandedBytes, compressedBytes, format,
                    sourceName, sourceVerified, sourceSha256, sourceUrl, requiredMajor);
        } catch (Exception exception) {
            deleteRecursively(staging);
            return failure("Import runtime gagal: " + safeMessage(exception));
        }
    }

    private JSONObject validateAndInstall(File staging, long expandedBytes, long compressedBytes,
            String format, String sourceName, boolean sourceVerified, String sourceSha256,
            String sourceUrl, int requiredMajor) throws Exception {
        File javaBinary = findNamedFile(staging, "java", 8);
        File jvmLibrary = findNamedFile(staging, "libjvm.so", 10);
        File jliLibrary = findNamedFile(staging, "libjli.so", 10);
        if (javaBinary == null || jvmLibrary == null || jliLibrary == null || javaBinary.getParentFile() == null
                || !"bin".equalsIgnoreCase(javaBinary.getParentFile().getName())) {
            throw new IllegalArgumentException("Runtime tidak valid: bin/java, libjvm.so dan libjli.so wajib tersedia untuk embedded JVM AXIS.");
        }
        if (readElfMachine(javaBinary) != 183 || readElfMachine(jvmLibrary) != 183 || readElfMachine(jliLibrary) != 183) {
            throw new IllegalArgumentException("bin/java, libjvm.so dan libjli.so harus berupa ELF ARM64 (AArch64).");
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
        JSONObject jliElf = AxisNativeEngine.inspectElf(jliLibrary.getAbsolutePath(), false);
        if (!jliElf.optBoolean("ok", false) || !jliElf.optBoolean("jliLaunchExport", false)) {
            throw new IllegalArgumentException("libjli.so tidak valid atau tidak mengekspor JLI_Launch untuk embedded JVM.");
        }
        // AXIS does not exec bin/java. The Android/Bionic runtime is loaded through
        // libjli.so -> JLI_Launch inside the isolated :axis_jvm_probe / :axis_game
        // process, so Android app-data no-exec policy must not reject this archive.

        File runtimeRoot = javaBinary.getParentFile().getParentFile();
        String runtimeRootCanonical = runtimeRoot.getCanonicalPath();
        String jvmCanonical = jvmLibrary.getCanonicalPath();
        String jliCanonical = jliLibrary.getCanonicalPath();
        if (!jvmCanonical.startsWith(runtimeRootCanonical + File.separator)
                || !jliCanonical.startsWith(runtimeRootCanonical + File.separator)) {
            throw new IllegalArgumentException("bin/java, libjvm.so dan libjli.so berasal dari root runtime yang berbeda.");
        }
        String version = readRuntimeVersion(runtimeRoot);
        int javaMajor = MinecraftRuntimeProfile.parseRuntimeMajor(version);
        if (requiredMajor > 0 && javaMajor != requiredMajor) {
            throw new IllegalArgumentException("Paket runtime seharusnya Java " + requiredMajor + ", tetapi release file melaporkan Java " + (javaMajor == 0 ? "tidak diketahui" : javaMajor) + ".");
        }
        // Folder id must stay accepted by AxisBackend.isSafeRuntimeId: [A-Za-z0-9][A-Za-z0-9._-]{5,95}, no "..".
        String idVersion = version.isEmpty() ? "custom" : version.replaceAll("[^A-Za-z0-9._-]", "_").replaceAll("\\.{2,}", "_");
        if (idVersion.length() > 40) idVersion = idVersion.substring(0, 40);
        String id = "arm64-" + idVersion + "-" + UUID.randomUUID().toString().substring(0, 8);
        File destination = new File(runtimesDir, id);

        JSONObject info = new JSONObject();
        info.put("id", id);
        info.put("version", version.isEmpty() ? "Unknown" : version);
        info.put("architecture", "aarch64");
        info.put("root", relativePath(staging, runtimeRoot));
        info.put("java", relativePath(staging, javaBinary));
        info.put("jvmLibrary", relativePath(staging, jvmLibrary));
        info.put("javaInRoot", relativePath(runtimeRoot, javaBinary));
        info.put("jvmInRoot", relativePath(runtimeRoot, jvmLibrary));
        info.put("jliLibrary", relativePath(staging, jliLibrary));
        info.put("jliInRoot", relativePath(runtimeRoot, jliLibrary));
        info.put("jliLaunchExportVerified", true);
        info.put("javaMajor", javaMajor);
        info.put("size", expandedBytes);
        info.put("compressedSize", compressedBytes);
        info.put("archiveFormat", format);
        info.put("sourceName", sourceName == null ? "unknown" : sourceName);
        info.put("importedAt", System.currentTimeMillis());
        info.put("structureVerified", true);
        info.put("bionicCompatible", true);
        info.put("bionicInterpreter", interpreter);
        info.put("jniCreateJavaVmExport", true);
        info.put("sourceVerified", sourceVerified);
        if (sourceSha256 != null && !sourceSha256.isEmpty()) info.put("sourceSha256", sourceSha256);
        if (sourceUrl != null && !sourceUrl.isEmpty()) info.put("downloadedFrom", sourceUrl);
        info.put("recommendedRuntime", JAVA21_URL.equals(sourceUrl));
        info.put("executionVerified", false);
        info.put("launchReady", false);
        info.put("embeddedJliAvailable", true);
        info.put("executionMode", "ANDROID_BIONIC_EMBEDDED_JLI");
        info.put("binJavaExecutableRequired", false);
        info.put("note", "Struktur ELF AArch64, PT_INTERP Android/Bionic, JNI_CreateJavaVM dan JLI_Launch tervalidasi. AXIS memanggil libjli.so secara embedded di proses Android terisolasi; bin/java tidak dieksekusi langsung.");
        writeText(new File(staging, "axis-runtime.json"), info.toString(2));
        if (!staging.renameTo(destination)) throw new IllegalStateException("Runtime lolos validasi tetapi gagal dipindahkan.");
        return new JSONObject().put("ok", true)
                .put("message", "Runtime Android/Bionic ARM64 berhasil diimpor dan divalidasi. Jalankan Test JVM di perangkat sebelum runtime dipakai untuk game.")
                .put("runtime", info);
    }

    private long extractZip(ZipInputStream zip, File staging) throws Exception {
        long expanded = 0L;
        int entries = 0;
        Set<String> seen = new HashSet<>();
        byte[] buffer = new byte[64 * 1024];
        ZipEntry entry;
        while ((entry = zip.getNextEntry()) != null) {
            if (++entries > MAX_ENTRIES) throw new IllegalArgumentException("Arsip runtime memiliki terlalu banyak file.");
            String relative = safeArchivePath(entry.getName());
            if (relative.isEmpty()) continue;
            if (!seen.add(relative)) throw new IllegalArgumentException("Arsip runtime memiliki path duplikat: " + relative);
            File out = safeOutput(staging, relative);
            if (entry.isDirectory()) {
                ensureDirectory(out);
            } else {
                ensureDirectory(out.getParentFile());
                long fileSize = 0L;
                try (FileOutputStream file = new FileOutputStream(out)) {
                    int read;
                    while ((read = zip.read(buffer)) != -1) {
                        fileSize += read;
                        expanded += read;
                        enforceExpandedLimits(fileSize, expanded);
                        file.write(buffer, 0, read);
                    }
                    file.getFD().sync();
                }
            }
            zip.closeEntry();
        }
        return expanded;
    }

    private long extractTarXz(TarArchiveInputStream tar, File staging) throws Exception {
        long expanded = 0L;
        int entries = 0;
        Set<String> seenFiles = new HashSet<>();
        byte[] buffer = new byte[64 * 1024];
        TarArchiveEntry entry;
        while ((entry = tar.getNextEntry()) != null) {
            if (++entries > MAX_ENTRIES) throw new IllegalArgumentException("Arsip TAR.XZ memiliki terlalu banyak file.");
            if (!tar.canReadEntryData(entry)) throw new IllegalArgumentException("Tipe data TAR tidak dapat dibaca: " + entry.getName());
            String relative = safeArchivePath(entry.getName());
            if (relative.isEmpty()) continue;
            File out = safeOutput(staging, relative);

            if (entry.isDirectory()) {
                ensureDirectory(out);
                continue;
            }
            if (!seenFiles.add(relative)) throw new IllegalArgumentException("Arsip TAR.XZ memiliki path file duplikat: " + relative);
            ensureDirectory(out.getParentFile());

            if (entry.isSymbolicLink()) {
                createSafeSymlink(staging, out, entry.getLinkName());
                continue;
            }
            if (entry.isLink()) {
                createSafeHardlink(staging, out, entry.getLinkName());
                continue;
            }
            if (!entry.isFile()) {
                throw new IllegalArgumentException("Arsip TAR.XZ berisi tipe file khusus yang tidak diizinkan: " + relative);
            }
            long declaredSize = entry.getSize();
            if (declaredSize < 0 || declaredSize > MAX_SINGLE_FILE_BYTES
                    || expanded + declaredSize > MAX_EXPANDED_BYTES) {
                throw new IllegalArgumentException("Arsip runtime melewati batas ukuran ekstraksi.");
            }
            long fileSize = 0L;
            try (FileOutputStream file = new FileOutputStream(out)) {
                while (fileSize < declaredSize) {
                    int request = (int) Math.min(buffer.length, declaredSize - fileSize);
                    int read = tar.read(buffer, 0, request);
                    if (read < 0) throw new IOException("File TAR terpotong: " + relative);
                    if (read == 0) continue;
                    file.write(buffer, 0, read);
                    fileSize += read;
                    expanded += read;
                }
                file.getFD().sync();
            }
            // Preserve the archive's executable hint when possible, but do not fail
            // installation: the Bionic JRE is launched through embedded JLI, not execve.
            if ((entry.getMode() & 0111) != 0) out.setExecutable(true, false);
        }
        return expanded;
    }

    private static void createSafeSymlink(File staging, File link, String linkName) throws Exception {
        if (linkName == null || linkName.isEmpty() || linkName.startsWith("/")
                || linkName.indexOf('\\') >= 0 || linkName.matches("^[A-Za-z]:.*")) {
            throw new SecurityException("Arsip TAR berisi symbolic link tidak aman: " + linkName);
        }
        File target = new File(link.getParentFile(), linkName).getCanonicalFile();
        requireInside(staging, target);
        Files.createSymbolicLink(link.toPath(), Paths.get(linkName));
    }

    private static void createSafeHardlink(File staging, File link, String linkName) throws Exception {
        String relativeTarget = safeArchivePath(linkName);
        if (relativeTarget.isEmpty()) throw new SecurityException("Arsip TAR berisi hard link tanpa target.");
        File target = safeOutput(staging, relativeTarget);
        if (Files.isSymbolicLink(target.toPath()) || !target.isFile()) {
            throw new IOException("Target hard link belum ada, bukan file biasa, atau berupa symbolic link: " + relativeTarget);
        }
        Files.createLink(link.toPath(), target.toPath());
    }

    private DownloadResult downloadPinnedArchive(File destination, ProgressListener listener) throws Exception {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(JAVA21_URL).openConnection();
            connection.setConnectTimeout(20_000);
            connection.setReadTimeout(45_000);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty("Accept", "application/octet-stream");
            connection.setRequestProperty("User-Agent", "IMZYY-AXIS-LAUNCHER/1.36.4");
            int status = connection.getResponseCode();
            if (status != HttpURLConnection.HTTP_OK) throw new IOException("Server runtime mengembalikan HTTP " + status + ".");
            URL finalUrl = connection.getURL();
            if (!"https".equalsIgnoreCase(finalUrl.getProtocol()) || !isAllowedReleaseHost(finalUrl.getHost())) {
                throw new SecurityException("Redirect download runtime menuju host HTTPS yang tidak diizinkan.");
            }
            long expectedLength = connection.getContentLengthLong();
            if (expectedLength > MAX_DOWNLOAD_BYTES) throw new IOException("Ukuran paket runtime melewati batas 128 MB.");

            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            long downloaded = 0L;
            byte[] buffer = new byte[64 * 1024];
            try (InputStream input = new BufferedInputStream(connection.getInputStream());
                 FileOutputStream output = new FileOutputStream(destination)) {
                notifyProgress(listener, 0L, expectedLength);
                int read;
                while ((read = input.read(buffer)) != -1) {
                    downloaded += read;
                    if (downloaded > MAX_DOWNLOAD_BYTES) throw new IOException("Download runtime melewati batas 128 MB.");
                    digest.update(buffer, 0, read);
                    output.write(buffer, 0, read);
                    notifyProgress(listener, downloaded, expectedLength);
                }
                output.getFD().sync();
            }
            if (expectedLength >= 0 && downloaded != expectedLength) {
                throw new IOException("Download runtime terpotong: ukuran aktual tidak cocok dengan Content-Length.");
            }
            String actualSha256 = toHex(digest.digest());
            if (!JAVA21_SHA256.equals(actualSha256)) {
                throw new SecurityException("SHA-256 paket Java 21 tidak cocok. Arsip ditolak.");
            }
            return new DownloadResult(actualSha256);
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private static boolean isAllowedReleaseHost(String host) {
        if (host == null) return false;
        String normalized = host.toLowerCase(Locale.ROOT);
        return normalized.equals("github.com") || normalized.equals("release-assets.githubusercontent.com")
                || normalized.equals("objects.githubusercontent.com");
    }

    private static void notifyProgress(ProgressListener listener, long downloaded, long total) {
        if (listener == null) return;
        try { listener.onProgress(downloaded, total); }
        catch (RuntimeException ignored) { }
    }

    private static String detectArchiveFormat(BufferedInputStream input) throws IOException {
        input.mark(8);
        byte[] header = new byte[6];
        int count = 0;
        while (count < header.length) {
            int read = input.read(header, count, header.length - count);
            if (read < 0) break;
            count += read;
        }
        input.reset();
        if (count >= 6 && (header[0] & 0xff) == 0xfd && header[1] == '7'
                && header[2] == 'z' && header[3] == 'X' && header[4] == 'Z' && header[5] == 0) return "tar.xz";
        if (count >= 4 && header[0] == 'P' && header[1] == 'K'
                && ((header[2] == 3 && header[3] == 4) || (header[2] == 5 && header[3] == 6)
                || (header[2] == 7 && header[3] == 8))) return "zip";
        return "unknown";
    }

    private static String safeArchivePath(String name) {
        if (name == null || name.trim().isEmpty()) return "";
        if (name.length() > 4096) throw new SecurityException("Path arsip runtime terlalu panjang.");
        String normalized = name.replace('\\', '/');
        if (normalized.startsWith("/") || normalized.matches("^[A-Za-z]:.*")) {
            throw new SecurityException("Arsip runtime berisi absolute path.");
        }
        String[] parts = normalized.split("/");
        StringBuilder result = new StringBuilder();
        for (String part : parts) {
            if (part.isEmpty() || part.equals(".")) continue;
            if (part.equals("..") || part.indexOf('\0') >= 0) {
                throw new SecurityException("Arsip runtime berisi path traversal.");
            }
            if (result.length() > 0) result.append(File.separator);
            result.append(part);
        }
        return result.toString();
    }

    private static File safeOutput(File staging, String relative) throws Exception {
        File out = new File(staging, relative);
        requireInside(staging, out.getCanonicalFile());
        return out;
    }

    private static void requireInside(File root, File child) throws Exception {
        String rootPath = root.getCanonicalPath();
        String childPath = child.getCanonicalPath();
        if (!childPath.startsWith(rootPath + File.separator)) {
            throw new SecurityException("Path arsip keluar dari direktori runtime.");
        }
    }

    private static void ensureDirectory(File directory) throws IOException {
        if (directory == null) throw new IOException("Folder tujuan runtime tidak valid.");
        if (!directory.isDirectory() && !directory.mkdirs()) {
            throw new IOException("Folder runtime tidak dapat dibuat: " + directory.getName());
        }
    }

    private static void enforceExpandedLimits(long fileSize, long total) {
        if (fileSize > MAX_SINGLE_FILE_BYTES || total > MAX_EXPANDED_BYTES) {
            throw new IllegalArgumentException("Arsip runtime melewati batas ukuran ekstraksi.");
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
            if (file.isDirectory() && !Files.isSymbolicLink(file.toPath())) {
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
            if (header[4] != 2 || header[5] != 1) return -1; // ELF64, little-endian.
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

    private static String displayName(ContentResolver resolver, Uri uri) {
        try (Cursor cursor = resolver.query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (index >= 0) return cursor.getString(index);
            }
        } catch (Exception ignored) {
        }
        String path = uri == null ? "" : uri.getLastPathSegment();
        return path == null || path.isEmpty() ? "user-runtime-archive" : path;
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

    private static String toHex(byte[] bytes) {
        StringBuilder result = new StringBuilder(bytes.length * 2);
        for (byte value : bytes) result.append(String.format(Locale.ROOT, "%02x", value & 0xff));
        return result.toString();
    }

    private static JSONObject failure(String text) {
        try { return new JSONObject().put("ok", false).put("message", text); }
        catch (JSONException ignored) { return new JSONObject(); }
    }

    private static String safeMessage(Exception exception) {
        return exception.getMessage() == null ? exception.getClass().getSimpleName() : exception.getMessage();
    }

    private static boolean deleteRecursively(File file) {
        if (file == null) return true;
        try {
            if (Files.isSymbolicLink(file.toPath())) return Files.deleteIfExists(file.toPath());
        } catch (IOException ignored) {
        }
        if (!file.exists()) return true;
        File[] children = file.listFiles();
        if (children != null) for (File child : children) if (!deleteRecursively(child)) return false;
        return file.delete() || !file.exists();
    }

    private static final class DownloadResult {
        final String sha256;
        DownloadResult(String sha256) { this.sha256 = sha256; }
    }

    private static final class CountingInputStream extends FilterInputStream {
        private final long maximum;
        private long count;

        CountingInputStream(InputStream input, long maximum) {
            super(input);
            this.maximum = maximum;
        }

        @Override public int read() throws IOException {
            int value = super.read();
            if (value != -1) addCount(1);
            return value;
        }

        @Override public int read(byte[] buffer, int offset, int length) throws IOException {
            int value = super.read(buffer, offset, length);
            if (value > 0) addCount(value);
            return value;
        }

        @Override public long skip(long amount) throws IOException {
            if (amount <= 0) return 0;
            byte[] buffer = new byte[(int) Math.min(8192L, amount)];
            long skipped = 0;
            while (skipped < amount) {
                int read = read(buffer, 0, (int) Math.min(buffer.length, amount - skipped));
                if (read < 0) break;
                if (read == 0) continue;
                skipped += read;
            }
            return skipped;
        }

        private void addCount(int amount) throws IOException {
            count += amount;
            if (count > maximum) throw new IOException("Arsip runtime melewati batas byte yang diizinkan.");
        }

        long getCount() { return count; }
    }
}
