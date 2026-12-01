package com.imzyyaxis.launcher;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

/** Installs official Mojang release or snapshot client JAR, Maven artifacts, and assets. */
final class MojangGameInstaller {
    interface Listener {
        void onProgress(JSONObject progress);
    }

    private static final String MANIFEST_URL = "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json";
    private static final long MAX_FILE_BYTES = 512L * 1024L * 1024L;
    private static final long MAX_TOTAL_BYTES = 3L * 1024L * 1024L * 1024L;
    private static final int MAX_ASSET_OBJECTS = 150_000;
    private static final Set<String> ALLOWED_HOSTS = new HashSet<>();

    static {
        ALLOWED_HOSTS.add("piston-meta.mojang.com");
        ALLOWED_HOSTS.add("piston-data.mojang.com");
        ALLOWED_HOSTS.add("launchermeta.mojang.com");
        ALLOWED_HOSTS.add("launcher.mojang.com");
        ALLOWED_HOSTS.add("libraries.minecraft.net");
        ALLOWED_HOSTS.add("resources.download.minecraft.net");
    }

    private final Listener listener;

    MojangGameInstaller(Listener listener) {
        this.listener = listener;
    }

    JSONObject install(File instanceDir, String versionId) {
        try {
            String cleanVersion = cleanVersionId(versionId);
            if (cleanVersion.isEmpty()) throw new IllegalArgumentException("ID versi Minecraft tidak valid.");
            File gameDir = new File(instanceDir, ".minecraft");
            File versionsDir = new File(gameDir, "versions");
            File librariesDir = new File(gameDir, "libraries");
            File assetsDir = new File(gameDir, "assets");
            ensureDir(versionsDir);
            ensureDir(librariesDir);
            ensureDir(new File(assetsDir, "indexes"));
            ensureDir(new File(assetsDir, "objects"));

            emit("metadata", 0, 4, "Mengambil metadata resmi " + cleanVersion);
            JSONObject manifest = new JSONObject(httpGet(MANIFEST_URL));
            JSONArray versions = manifest.optJSONArray("versions");
            String metadataUrl = null;
            if (versions != null) {
                for (int i = 0; i < versions.length(); i++) {
                    JSONObject item = versions.optJSONObject(i);
                    if (item != null && cleanVersion.equals(item.optString("id"))) {
                        metadataUrl = item.optString("url", "");
                        break;
                    }
                }
            }
            if (metadataUrl == null || metadataUrl.isEmpty()) {
                throw new IllegalArgumentException("ID versi tidak ditemukan pada manifest resmi Mojang.");
            }
            requireAllowedUrl(metadataUrl);
            JSONObject versionJson = new JSONObject(httpGet(metadataUrl));
            JSONObject client = versionJson.optJSONObject("downloads") == null
                    ? null : versionJson.optJSONObject("downloads").optJSONObject("client");
            if (client == null) throw new IllegalStateException("Metadata tidak menyediakan client JAR.");

            File versionDir = new File(versionsDir, cleanVersion);
            ensureDir(versionDir);
            File clientJar = new File(versionDir, cleanVersion + ".jar");
            String clientUrl = client.optString("url", "");
            String clientSha1 = client.optString("sha1", "");
            long clientSize = client.optLong("size", -1);
            downloadVerified(clientUrl, clientJar, clientSha1, clientSize);
            writeAtomic(new File(versionDir, cleanVersion + ".json"), versionJson.toString(2).getBytes(StandardCharsets.UTF_8));
            emit("client", 1, 4, "Client JAR terverifikasi: " + clientJar.getName());

            List<DownloadItem> libraries = collectLibraries(versionJson, librariesDir);
            long libraryBytes = totalBytes(libraries);
            checkStorage(instanceDir, libraryBytes);
            downloadBatch(libraries, "libraries");
            emit("libraries", 2, 4, "Library JAR vanilla selesai dipasang");

            JSONObject assetIndex = versionJson.optJSONObject("assetIndex");
            if (assetIndex == null) throw new IllegalStateException("Metadata tidak memiliki assetIndex.");
            String assetId = cleanVersionId(assetIndex.optString("id", cleanVersion));
            String indexUrl = assetIndex.optString("url", "");
            File indexFile = new File(new File(assetsDir, "indexes"), assetId + ".json");
            downloadVerified(indexUrl, indexFile, assetIndex.optString("sha1", ""), assetIndex.optLong("size", -1));

            JSONObject indexJson = new JSONObject(readText(indexFile));
            JSONObject objects = indexJson.optJSONObject("objects");
            if (objects == null) throw new IllegalStateException("Asset index tidak valid.");
            if (objects.length() > MAX_ASSET_OBJECTS) throw new IllegalStateException("Asset index melewati batas jumlah objek aman.");
            List<DownloadItem> assets = collectAssets(objects, assetsDir);
            long assetBytes = totalBytes(assets);
            if (libraryBytes + assetBytes > MAX_TOTAL_BYTES) throw new IllegalStateException("Ukuran total libraries dan assets melewati batas 3 GB.");
            checkStorage(instanceDir, libraryBytes + assetBytes);
            downloadBatch(assets, "assets");
            emit("complete", 4, 4, "JAR, libraries, dan assets resmi sudah terverifikasi");

            JSONObject result = new JSONObject();
            result.put("ok", true);
            result.put("version", cleanVersion);
            result.put("clientJar", clientJar.getAbsolutePath());
            result.put("libraryCount", libraries.size());
            result.put("assetCount", assets.size());
            result.put("clientBytes", clientSize);
            result.put("totalLibraryBytes", libraryBytes);
            result.put("totalAssetBytes", assetBytes);
            result.put("gameFilesInstalled", true);
            result.put("launchReady", false);
            result.put("message", "File game vanilla resmi, libraries, dan assets telah diunduh serta diverifikasi. Runtime Android yang bisa dieksekusi dan adapter renderer/LWJGL masih diperlukan sebelum game dapat dijalankan.");
            return result;
        } catch (Exception e) {
            emit("failed", 0, 0, safeMessage(e));
            return failure("Instalasi file Minecraft gagal: " + safeMessage(e));
        }
    }

    private List<DownloadItem> collectLibraries(JSONObject versionJson, File librariesDir) throws Exception {
        List<DownloadItem> result = new ArrayList<>();
        JSONArray libraries = versionJson.optJSONArray("libraries");
        if (libraries == null) return result;
        for (int i = 0; i < libraries.length(); i++) {
            JSONObject library = libraries.optJSONObject(i);
            if (library == null || !rulesAllowArm64Linux(library.optJSONArray("rules"))) continue;
            JSONObject downloads = library.optJSONObject("downloads");
            JSONObject artifact = downloads == null ? null : downloads.optJSONObject("artifact");
            if (artifact == null) continue;
            String path = safeRelative(artifact.optString("path", ""));
            if (path.isEmpty()) continue;
            String url = artifact.optString("url", "");
            String sha1 = artifact.optString("sha1", "");
            long size = artifact.optLong("size", -1);
            requireAllowedUrl(url);
            result.add(new DownloadItem(url, new File(librariesDir, path), sha1, size));
        }
        return dedupe(result);
    }

    private List<DownloadItem> collectAssets(JSONObject objects, File assetsDir) throws Exception {
        List<DownloadItem> result = new ArrayList<>();
        java.util.Iterator<String> keys = objects.keys();
        while (keys.hasNext()) {
            String logicalName = keys.next();
            JSONObject item = objects.optJSONObject(logicalName);
            if (item == null) continue;
            String hash = item.optString("hash", "").toLowerCase(Locale.ROOT);
            if (!hash.matches("[0-9a-f]{40}")) throw new IllegalStateException("Hash asset tidak valid: " + logicalName);
            String prefix = hash.substring(0, 2);
            String url = "https://resources.download.minecraft.net/" + prefix + "/" + hash;
            File destination = new File(new File(new File(assetsDir, "objects"), prefix), hash);
            result.add(new DownloadItem(url, destination, hash, item.optLong("size", -1)));
        }
        return dedupe(result);
    }

    private List<DownloadItem> dedupe(List<DownloadItem> values) {
        List<DownloadItem> result = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (DownloadItem item : values) {
            if (seen.add(item.destination.getAbsolutePath())) result.add(item);
        }
        return result;
    }

    private boolean rulesAllowArm64Linux(JSONArray rules) {
        if (rules == null || rules.length() == 0) return true;
        boolean allowed = false;
        for (int i = 0; i < rules.length(); i++) {
            JSONObject rule = rules.optJSONObject(i);
            if (rule == null) continue;
            JSONObject os = rule.optJSONObject("os");
            boolean matches = true;
            if (os != null) {
                String name = os.optString("name", "");
                String arch = os.optString("arch", "");
                if (!name.isEmpty() && !"linux".equalsIgnoreCase(name)) matches = false;
                if (!arch.isEmpty() && !("aarch64".equalsIgnoreCase(arch) || "arm64".equalsIgnoreCase(arch))) matches = false;
            }
            JSONObject features = rule.optJSONObject("features");
            if (features != null && features.length() > 0) matches = false;
            if (matches) allowed = "allow".equalsIgnoreCase(rule.optString("action", "disallow"));
        }
        return allowed;
    }

    private void downloadBatch(List<DownloadItem> items, String stage) throws Exception {
        if (items.isEmpty()) return;
        long bytes = totalBytes(items);
        if (bytes > MAX_TOTAL_BYTES) throw new IllegalStateException("Ukuran tahap " + stage + " melewati batas 3 GB.");
        ExecutorService workers = Executors.newFixedThreadPool(4);
        AtomicInteger completed = new AtomicInteger(0);
        try {
            final int batchSize = 64;
            for (int offset = 0; offset < items.size(); offset += batchSize) {
                int end = Math.min(items.size(), offset + batchSize);
                List<Future<?>> futures = new ArrayList<>();
                for (int index = offset; index < end; index++) {
                    DownloadItem item = items.get(index);
                    futures.add(workers.submit(() -> {
                        downloadVerified(item.url, item.destination, item.sha1, item.size);
                        int value = completed.incrementAndGet();
                        if (value == items.size() || value % 8 == 0) {
                            emit(stage, value, items.size(), "Mengunduh " + stage + " (" + value + "/" + items.size() + ")");
                        }
                        return null;
                    }));
                }
                try {
                    for (Future<?> future : futures) future.get();
                } catch (Exception e) {
                    for (Future<?> future : futures) future.cancel(true);
                    throw e;
                }
            }
        } finally {
            workers.shutdownNow();
        }
    }

    private long totalBytes(List<DownloadItem> items) {
        long total = 0;
        for (DownloadItem item : items) {
            if (item.size > 0) {
                if (Long.MAX_VALUE - total < item.size) return Long.MAX_VALUE;
                total += item.size;
            }
        }
        return total;
    }

    private void checkStorage(File dir, long expected) throws Exception {
        long available = dir.getUsableSpace();
        long required = expected + 128L * 1024L * 1024L;
        if (available > 0 && required > available) {
            throw new IllegalStateException("Ruang penyimpanan tidak cukup. Dibutuhkan sekitar " + (required / (1024L * 1024L)) + " MB.");
        }
    }

    private void downloadVerified(String address, File destination, String expectedSha1, long expectedSize) throws Exception {
        requireAllowedUrl(address);
        if (expectedSize > MAX_FILE_BYTES) throw new IllegalStateException("Ukuran artifact melewati batas 512 MB.");
        if (destination.isFile() && (expectedSize < 0 || destination.length() == expectedSize)
                && expectedSha1.matches("(?i)[0-9a-f]{40}")
                && expectedSha1.equalsIgnoreCase(digest(destination))) return;

        File parent = destination.getParentFile();
        ensureDir(parent);
        File partial = new File(parent, destination.getName() + ".axis-part");
        Exception last = null;
        for (int attempt = 1; attempt <= 3; attempt++) {
            HttpURLConnection connection = null;
            partial.delete();
            try {
                connection = (HttpURLConnection) new URL(address).openConnection();
                connection.setConnectTimeout(25_000);
                connection.setReadTimeout(35_000);
                connection.setInstanceFollowRedirects(true);
                connection.setRequestProperty("User-Agent", "IMZYY-AXIS-Launcher/1.1");
                connection.setRequestProperty("Accept-Encoding", "identity");
                int code = connection.getResponseCode();
                if (code != HttpURLConnection.HTTP_OK) throw new IllegalStateException("HTTP " + code + " saat mengambil file Minecraft.");
                requireAllowedUrl(connection.getURL().toString());
                long contentLength = connection.getContentLengthLong();
                if (contentLength > MAX_FILE_BYTES) throw new IllegalStateException("Server mengirim file terlalu besar.");
                try (InputStream in = new BufferedInputStream(connection.getInputStream());
                     FileOutputStream out = new FileOutputStream(partial)) {
                    byte[] buffer = new byte[64 * 1024];
                    long total = 0;
                    int read;
                    while ((read = in.read(buffer)) != -1) {
                        if (Thread.currentThread().isInterrupted()) throw new InterruptedException("Download dibatalkan.");
                        total += read;
                        if (total > MAX_FILE_BYTES) throw new IllegalStateException("File melewati batas ukuran aman.");
                        out.write(buffer, 0, read);
                    }
                    out.getFD().sync();
                }
                if (expectedSize >= 0 && partial.length() != expectedSize) throw new IllegalStateException("Ukuran file tidak cocok (" + partial.length() + "/" + expectedSize + " byte).");
                if (!expectedSha1.isEmpty()) {
                    if (!expectedSha1.matches("(?i)[0-9a-f]{40}")) throw new IllegalStateException("Metadata SHA-1 tidak valid.");
                    if (!expectedSha1.equalsIgnoreCase(digest(partial))) throw new SecurityException("Checksum SHA-1 tidak cocok; file sementara dibuang.");
                }
                try {
                    Files.move(partial.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                } catch (Exception unsupported) {
                    Files.move(partial.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING);
                }
                return;
            } catch (Exception e) {
                last = e;
                partial.delete();
                if (attempt < 3) {
                    try { Thread.sleep(attempt * 500L); } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        throw interrupted;
                    }
                }
            } finally {
                if (connection != null) connection.disconnect();
            }
        }
        throw last == null ? new IllegalStateException("Unduhan gagal.") : last;
    }

    private String httpGet(String address) throws Exception {
        requireAllowedUrl(address);
        HttpURLConnection connection = (HttpURLConnection) new URL(address).openConnection();
        try {
            connection.setConnectTimeout(20_000);
            connection.setReadTimeout(30_000);
            connection.setRequestProperty("User-Agent", "IMZYY-AXIS-Launcher/1.1");
            int code = connection.getResponseCode();
            if (code < 200 || code >= 300) throw new IllegalStateException("HTTP " + code + " saat mengambil metadata Mojang.");
            requireAllowedUrl(connection.getURL().toString());
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(connection.getInputStream(), StandardCharsets.UTF_8))) {
                StringBuilder out = new StringBuilder();
                String line;
                while ((line = reader.readLine()) != null) out.append(line);
                return out.toString();
            }
        } finally {
            connection.disconnect();
        }
    }

    private static void requireAllowedUrl(String address) throws Exception {
        URL url = new URL(address);
        if (!"https".equalsIgnoreCase(url.getProtocol()) || !ALLOWED_HOSTS.contains(url.getHost().toLowerCase(Locale.ROOT))) {
            throw new SecurityException("Host download tidak diizinkan: " + url.getHost());
        }
    }

    private String digest(File file) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-1");
        try (InputStream in = new BufferedInputStream(new FileInputStream(file))) {
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = in.read(buffer)) != -1) md.update(buffer, 0, read);
        }
        StringBuilder value = new StringBuilder();
        for (byte b : md.digest()) value.append(String.format(Locale.ROOT, "%02x", b & 0xff));
        return value.toString();
    }

    private String readText(File file) throws Exception {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8))) {
            StringBuilder value = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) value.append(line);
            return value.toString();
        }
    }

    private void writeAtomic(File file, byte[] data) throws Exception {
        ensureDir(file.getParentFile());
        File temporary = new File(file.getParentFile(), file.getName() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(temporary)) {
            out.write(data);
            out.getFD().sync();
        }
        try {
            Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (Exception unsupported) {
            Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static String safeRelative(String path) {
        if (path == null || path.isEmpty()) return "";
        String value = path.replace('\\', '/');
        if (value.startsWith("/") || value.matches("^[A-Za-z]:.*")) throw new SecurityException("Metadata berisi absolute artifact path.");
        for (String part : value.split("/")) if (part.equals("..")) throw new SecurityException("Metadata berisi path traversal.");
        return value.replace('/', File.separatorChar);
    }

    private static String cleanVersionId(String value) {
        if (value == null) return "";
        String id = value.trim();
        return id.matches("[A-Za-z0-9._-]{1,64}") ? id : "";
    }

    private static void ensureDir(File file) throws Exception {
        if (file != null && !file.isDirectory() && !file.mkdirs() && !file.isDirectory()) {
            throw new IllegalStateException("Folder tidak dapat dibuat: " + file.getName());
        }
    }

    private void emit(String stage, int current, int total, String text) {
        if (listener == null) return;
        try {
            listener.onProgress(new JSONObject().put("stage", stage).put("current", current)
                    .put("total", total).put("message", text));
        } catch (Exception ignored) {
        }
    }

    private static JSONObject failure(String message) {
        try { return new JSONObject().put("ok", false).put("message", message); }
        catch (Exception ignored) { return new JSONObject(); }
    }

    private static String safeMessage(Exception e) {
        return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
    }

    private static final class DownloadItem {
        final String url;
        final File destination;
        final String sha1;
        final long size;
        DownloadItem(String url, File destination, String sha1, long size) {
            this.url = url;
            this.destination = destination;
            this.sha1 = sha1 == null ? "" : sha1;
            this.size = size;
        }
    }
}
