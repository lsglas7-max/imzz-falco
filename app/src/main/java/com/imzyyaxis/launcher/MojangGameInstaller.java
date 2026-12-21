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
    private static final long MAX_METADATA_RESPONSE_BYTES = 16L * 1024L * 1024L;
    private static final long MAX_PREFLIGHT_METADATA_BYTES = 24L * 1024L * 1024L;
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

    static final class VersionMetadataPlan {
        final File instanceDir;
        final String versionId;
        final JSONObject versionMetadata;
        final DownloadItem client;
        final long manifestBytes;
        final long versionMetadataBytes;

        VersionMetadataPlan(File instanceDir, String versionId, JSONObject versionMetadata,
                DownloadItem client, long manifestBytes, long versionMetadataBytes) {
            this.instanceDir = instanceDir;
            this.versionId = versionId;
            this.versionMetadata = versionMetadata;
            this.client = client;
            this.manifestBytes = manifestBytes;
            this.versionMetadataBytes = versionMetadataBytes;
        }
    }

    static final class Plan {
        final File instanceDir;
        final String versionId;
        final JSONObject versionMetadata;
        final File versionsDir;
        final File librariesDir;
        final File assetsDir;
        final File versionDir;
        final File clientJar;
        final DownloadItem client;
        final File assetIndexFile;
        final String assetIndexJson;
        final String assetIndexId;
        final String assetIndexSha1;
        final long assetIndexSize;
        final long metadataPreflightBytes;
        final List<DownloadItem> libraries;
        final List<DownloadItem> assets;

        Plan(File instanceDir, String versionId, JSONObject versionMetadata, File versionsDir,
                File librariesDir, File assetsDir, File versionDir, File clientJar,
                DownloadItem client, File assetIndexFile, String assetIndexJson, String assetIndexId,
                String assetIndexSha1, long assetIndexSize, long metadataPreflightBytes,
                List<DownloadItem> libraries, List<DownloadItem> assets) {
            this.instanceDir = instanceDir;
            this.versionId = versionId;
            this.versionMetadata = versionMetadata;
            this.versionsDir = versionsDir;
            this.librariesDir = librariesDir;
            this.assetsDir = assetsDir;
            this.versionDir = versionDir;
            this.clientJar = clientJar;
            this.client = client;
            this.assetIndexFile = assetIndexFile;
            this.assetIndexJson = assetIndexJson;
            this.assetIndexId = assetIndexId;
            this.assetIndexSha1 = assetIndexSha1;
            this.assetIndexSize = assetIndexSize;
            this.metadataPreflightBytes = metadataPreflightBytes;
            this.libraries = libraries;
            this.assets = assets;
        }
    }

    VersionMetadataPlan fetchVersionMetadata(File instanceDir, String versionId) throws Exception {
        if (instanceDir == null) throw new IllegalArgumentException("Instance tujuan tidak valid.");
        File canonicalInstance = instanceDir.getCanonicalFile();
        String cleanVersion = cleanVersionId(versionId);
        if (cleanVersion.isEmpty()) throw new IllegalArgumentException("ID versi Minecraft tidak valid.");
        File versionDir = new File(new File(new File(canonicalInstance, ".minecraft"), "versions"), cleanVersion);
        File clientJar = new File(versionDir, cleanVersion + ".jar");

        emit("preflight-version-metadata", 0, 2, "Memeriksa manifest dan metadata versi Mojang. Belum mengunduh file game.");
        String manifestText = httpGet(MANIFEST_URL, MAX_METADATA_RESPONSE_BYTES);
        long manifestBytes = manifestText.getBytes(StandardCharsets.UTF_8).length;
        if (manifestBytes >= MAX_PREFLIGHT_METADATA_BYTES) {
            throw new IllegalStateException("Manifest Mojang memakai seluruh batas metadata preflight 24 MiB; instalasi dibatalkan.");
        }
        JSONObject manifest = new JSONObject(manifestText);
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
        long remainingMetadataBudget = MAX_PREFLIGHT_METADATA_BYTES - manifestBytes;
        String metadataText = httpGet(metadataUrl, Math.min(MAX_METADATA_RESPONSE_BYTES, remainingMetadataBudget));
        long versionMetadataBytes = metadataText.getBytes(StandardCharsets.UTF_8).length;
        if (safeAdd(manifestBytes, versionMetadataBytes) > MAX_PREFLIGHT_METADATA_BYTES) {
            throw new IllegalStateException("Metadata manifest + versi melewati batas 24 MiB; instalasi dibatalkan.");
        }
        JSONObject versionJson = new JSONObject(metadataText);
        JSONObject downloads = versionJson.optJSONObject("downloads");
        JSONObject clientMetadata = downloads == null ? null : downloads.optJSONObject("client");
        if (clientMetadata == null) throw new IllegalStateException("Metadata tidak menyediakan client JAR.");
        DownloadItem client = downloadItem(clientMetadata, clientJar, "client JAR");
        emit("preflight-version-metadata", 2, 2, "Versi dan kebutuhan Java/LWJGL sudah diketahui. Memvalidasi engine sebelum membaca asset index.");
        return new VersionMetadataPlan(canonicalInstance, cleanVersion, versionJson, client,
                manifestBytes, versionMetadataBytes);
    }

    Plan buildPlan(VersionMetadataPlan versionPlan) throws Exception {
        if (versionPlan == null) throw new IllegalArgumentException("Metadata versi belum diperiksa.");
        File canonicalInstance = versionPlan.instanceDir.getCanonicalFile();
        if (!canonicalInstance.equals(versionPlan.instanceDir)) throw new SecurityException("Path instance berubah setelah preflight metadata.");
        JSONObject versionJson = versionPlan.versionMetadata;
        File gameDir = new File(canonicalInstance, ".minecraft").getCanonicalFile();
        File versionsDir = new File(gameDir, "versions");
        File librariesDir = new File(gameDir, "libraries");
        File assetsDir = new File(gameDir, "assets");
        File versionDir = new File(versionsDir, versionPlan.versionId);
        File clientJar = versionPlan.client.destination;

        JSONObject assetIndex = versionJson.optJSONObject("assetIndex");
        if (assetIndex == null) throw new IllegalStateException("Metadata tidak memiliki assetIndex.");
        String assetId = cleanVersionId(assetIndex.optString("id", versionPlan.versionId));
        if (assetId.isEmpty()) throw new IllegalStateException("ID asset index tidak valid.");
        String indexUrl = assetIndex.optString("url", "");
        requireAllowedUrl(indexUrl);
        String indexSha1 = assetIndex.optString("sha1", "");
        long indexSize = assetIndex.optLong("size", -1L);
        validateDownloadMetadata(indexSha1, indexSize, "asset index");
        // This is the only substantial pre-confirmation network response. It is
        // deliberately fetched only after native/runtime/LWJGL preflight passes.
        long priorMetadataBytes = safeAdd(versionPlan.manifestBytes, versionPlan.versionMetadataBytes);
        long remainingMetadataBudget = MAX_PREFLIGHT_METADATA_BYTES - priorMetadataBytes;
        if (remainingMetadataBudget <= 0L) throw new IllegalStateException("Batas metadata preflight 24 MiB sudah tercapai sebelum asset index.");
        String indexJsonText = httpGet(indexUrl, Math.min(MAX_METADATA_RESPONSE_BYTES, remainingMetadataBudget));
        byte[] indexBytes = indexJsonText.getBytes(StandardCharsets.UTF_8);
        if (indexBytes.length != indexSize || !indexSha1.equalsIgnoreCase(digest(indexBytes))) {
            throw new SecurityException("Metadata asset index gagal cocok dengan ukuran/SHA-1 Mojang.");
        }
        File indexFile = new File(new File(assetsDir, "indexes"), assetId + ".json");
        JSONObject indexJson = new JSONObject(indexJsonText);
        JSONObject objects = indexJson.optJSONObject("objects");
        if (objects == null) throw new IllegalStateException("Asset index tidak valid.");
        if (objects.length() > MAX_ASSET_OBJECTS) throw new IllegalStateException("Asset index melewati batas jumlah objek aman.");

        List<DownloadItem> libraries = collectLibraries(versionJson, librariesDir);
        List<DownloadItem> assets = collectAssets(objects, assetsDir);
        validatePlanItems(libraries, "libraries");
        validatePlanItems(assets, "assets");
        long metadataBytes = safeAdd(safeAdd(versionPlan.manifestBytes, versionPlan.versionMetadataBytes), indexBytes.length);
        if (metadataBytes > MAX_PREFLIGHT_METADATA_BYTES) {
            throw new IllegalStateException("Respons metadata preflight melewati batas 24 MiB; instalasi dibatalkan.");
        }
        emit("preflight-assets", 1, 1, "Asset index terverifikasi. Menghitung transfer sisa dan cache lokal; client JAR, libraries, dan asset objects belum diunduh.");
        return new Plan(canonicalInstance, versionPlan.versionId, versionJson, versionsDir,
                librariesDir, assetsDir, versionDir, clientJar, versionPlan.client, indexFile,
                indexJsonText, assetId, indexSha1, indexSize, metadataBytes, libraries, assets);
    }

    JSONObject estimate(Plan plan) throws Exception {
        if (plan == null) throw new IllegalArgumentException("Rencana instalasi tidak tersedia.");
        long clientRemaining = remainingBytes(plan.client);
        long libraryRemaining = totalRemainingBytes(plan.libraries);
        long assetRemaining = totalRemainingBytes(plan.assets);
        DownloadItem indexItem = new DownloadItem("", plan.assetIndexFile, plan.assetIndexSha1, plan.assetIndexSize);
        long indexStorageBytes = isVerifiedExisting(indexItem) ? 0L : plan.assetIndexSize;
        long additionalDownload = safeAdd(clientRemaining, safeAdd(libraryRemaining, assetRemaining));
        long totalSessionNetwork = safeAdd(plan.metadataPreflightBytes, additionalDownload);
        long requiredStorage = safeAdd(safeAdd(additionalDownload, indexStorageBytes), 128L * 1024L * 1024L);
        long cachedBytes = safeAdd(verifiedBytes(plan.client),
                safeAdd(verifiedBytes(plan.libraries), verifiedBytes(plan.assets)));
        if (isVerifiedExisting(indexItem)) cachedBytes = safeAdd(cachedBytes, plan.assetIndexSize);
        long resumablePartialBytes = safeAdd(resumablePartialBytes(plan.client),
                safeAdd(totalResumablePartialBytes(plan.libraries), totalResumablePartialBytes(plan.assets)));
        if (totalSessionNetwork > MAX_TOTAL_BYTES) {
            throw new IllegalStateException("Total jaringan termasuk metadata preflight " + formatBytes(totalSessionNetwork)
                    + " melewati batas aman 3 GB. Tidak ada file game yang diunduh.");
        }
        checkStorage(plan.instanceDir, safeAdd(additionalDownload, indexStorageBytes));
        JSONObject result = new JSONObject();
        result.put("ok", true);
        result.put("version", plan.versionId);
        result.put("metadataPreflightBytes", plan.metadataPreflightBytes);
        result.put("metadataPreflightMiB", mibOneDecimal(plan.metadataPreflightBytes));
        result.put("downloadBytes", additionalDownload);
        result.put("downloadMiB", mibOneDecimal(additionalDownload));
        result.put("totalSessionNetworkBytes", totalSessionNetwork);
        result.put("totalSessionNetworkMiB", mibOneDecimal(totalSessionNetwork));
        result.put("payloadEstimateExcludesHttpTlsRedirectOverhead", true);
        result.put("downloadResumeMode", "HTTP_RANGE_WHEN_SUPPORTED");
        result.put("requiredStorageBytes", requiredStorage);
        result.put("requiredStorageMiB", mibOneDecimal(requiredStorage));
        result.put("cachedBytes", cachedBytes);
        result.put("resumablePartialBytes", resumablePartialBytes);
        result.put("resumablePartialMiB", mibOneDecimal(resumablePartialBytes));
        result.put("clientBytes", clientRemaining);
        result.put("libraryBytes", libraryRemaining);
        result.put("assetIndexBytesToWrite", indexStorageBytes);
        result.put("assetBytes", assetRemaining);
        result.put("libraryCount", plan.libraries.size());
        result.put("assetCount", plan.assets.size());
        result.put("javaMajor", MinecraftRuntimeProfile.requiredJavaMajor(plan.versionId, plan.versionMetadata));
        result.put("lwjglVersion", MinecraftLaunchSpecBuilder.requiredLwjglVersion(plan.versionMetadata));
        result.put("metadataOnly", true);
        result.put("gameFilesDownloaded", false);
        result.put("message", "Versi dan asset index telah diambil sebagai metadata preflight. Client JAR, libraries, dan asset objects belum diunduh.");
        return result;
    }

    JSONObject install(File instanceDir, Plan plan) {
        try {
            if (plan == null || !plan.instanceDir.equals(instanceDir.getCanonicalFile())) {
                throw new SecurityException("Rencana instalasi tidak cocok dengan instance tujuan.");
            }
            JSONObject estimate = estimate(plan); // Storage and transfer are checked before any game binary download.
            long downloadBytes = estimate.optLong("downloadBytes", Long.MAX_VALUE);
            emit("preflight-approved", 0, 4, "Preflight file selesai. Tambahan unduhan " + formatBytes(downloadBytes)
                    + "; metadata Mojang/asset index yang sudah diambil " + formatBytes(plan.metadataPreflightBytes) + ".");

            ensureDir(plan.versionsDir);
            ensureDir(plan.librariesDir);
            ensureDir(new File(plan.assetsDir, "indexes"));
            ensureDir(new File(plan.assetsDir, "objects"));
            ensureDir(plan.versionDir);

            emit("client", 0, 4, "Mengunduh client JAR setelah pemeriksaan total ukuran dan ruang penyimpanan.");
            downloadVerified(plan.client.url, plan.client.destination, plan.client.sha1, plan.client.size);
            writeAtomic(new File(plan.versionDir, plan.versionId + ".json"), plan.versionMetadata.toString(2).getBytes(StandardCharsets.UTF_8));
            emit("client", 1, 4, "Client JAR terverifikasi: " + plan.clientJar.getName());

            downloadBatch(plan.libraries, "libraries");
            emit("libraries", 2, 4, "Library JAR vanilla selesai dipasang");

            DownloadItem indexItem = new DownloadItem("", plan.assetIndexFile, plan.assetIndexSha1, plan.assetIndexSize);
            if (!isVerifiedExisting(indexItem)) {
                writeAtomic(plan.assetIndexFile, plan.assetIndexJson.getBytes(StandardCharsets.UTF_8));
                if (!isVerifiedExisting(indexItem)) throw new SecurityException("Asset index lokal gagal diverifikasi setelah ditulis.");
            }
            downloadBatch(plan.assets, "assets");
            emit("complete", 4, 4, "Client JAR, libraries, asset index, dan assets resmi terverifikasi.");

            JSONObject result = new JSONObject();
            result.put("ok", true);
            result.put("version", plan.versionId);
            result.put("clientJar", plan.clientJar.getAbsolutePath());
            result.put("libraryCount", plan.libraries.size());
            result.put("assetCount", plan.assets.size());
            result.put("clientBytes", plan.client.size);
            result.put("metadataPreflightBytes", plan.metadataPreflightBytes);
            result.put("additionalDownloadBytes", downloadBytes);
            result.put("cachedBytes", estimate.optLong("cachedBytes", 0L));
            result.put("totalLibraryBytes", totalBytes(plan.libraries));
            result.put("totalAssetBytes", totalBytes(plan.assets));
            result.put("gameFilesInstalled", true);
            result.put("launchReady", false);
            result.put("message", "File game vanilla resmi terverifikasi. Instalasi file tidak membuktikan runtime/renderer siap; proses launch tetap memerlukan preflight terpisah.");
            return result;
        } catch (Exception e) {
            emit("failed", 0, 0, safeMessage(e));
            return failure("Instalasi file Minecraft gagal: " + safeMessage(e));
        }
    }

    private DownloadItem downloadItem(JSONObject metadata, File destination, String label) throws Exception {
        String url = metadata == null ? "" : metadata.optString("url", "");
        String sha1 = metadata == null ? "" : metadata.optString("sha1", "");
        long size = metadata == null ? -1L : metadata.optLong("size", -1L);
        requireAllowedUrl(url);
        validateDownloadMetadata(sha1, size, label);
        return new DownloadItem(url, destination, sha1, size);
    }

    private void validatePlanItems(List<DownloadItem> items, String label) throws Exception {
        for (DownloadItem item : items) {
            requireAllowedUrl(item.url);
            validateDownloadMetadata(item.sha1, item.size, label + " artifact");
        }
    }

    private void validateDownloadMetadata(String sha1, long size, String label) {
        if (sha1 == null || !sha1.matches("(?i)[0-9a-f]{40}")) {
            throw new SecurityException("SHA-1 metadata " + label + " tidak valid.");
        }
        if (size <= 0L || size > MAX_FILE_BYTES) {
            throw new IllegalStateException("Ukuran metadata " + label + " tidak valid atau melewati 512 MB.");
        }
    }

    private long remainingBytes(DownloadItem item) throws Exception {
        if (isVerifiedExisting(item)) return 0L;
        return Math.max(0L, item.size - resumablePartialBytes(item));
    }

    private long totalRemainingBytes(List<DownloadItem> items) throws Exception {
        long total = 0L;
        for (DownloadItem item : items) total = safeAdd(total, remainingBytes(item));
        return total;
    }

    private long verifiedBytes(DownloadItem item) throws Exception {
        return isVerifiedExisting(item) ? item.size : 0L;
    }

    private long verifiedBytes(List<DownloadItem> items) throws Exception {
        long total = 0L;
        for (DownloadItem item : items) total = safeAdd(total, verifiedBytes(item));
        return total;
    }

    /** Counts only resumable bytes from incomplete .axis-part files; these are not trusted cache yet. */
    private long resumablePartialBytes(DownloadItem item) {
        if (item == null || item.destination == null || item.size <= 0L) return 0L;
        File partial = partialFile(item.destination);
        if (!partial.isFile()) return 0L;
        long length = partial.length();
        return length > 0L && length < item.size ? length : 0L;
    }

    private long totalResumablePartialBytes(List<DownloadItem> items) {
        long total = 0L;
        for (DownloadItem item : items) total = safeAdd(total, resumablePartialBytes(item));
        return total;
    }

    private static File partialFile(File destination) {
        return new File(destination.getParentFile(), destination.getName() + ".axis-part");
    }

    private boolean isVerifiedExisting(DownloadItem item) throws Exception {
        File file = item.destination;
        return file.isFile() && file.length() == item.size
                && item.sha1.matches("(?i)[0-9a-f]{40}")
                && item.sha1.equalsIgnoreCase(digest(file));
    }

    private static long safeAdd(long left, long right) {
        if (left < 0L || right < 0L || Long.MAX_VALUE - left < right) return Long.MAX_VALUE;
        return left + right;
    }

    private static double mibOneDecimal(long bytes) {
        return Math.round((bytes / (1024d * 1024d)) * 10d) / 10d;
    }

    private static String formatBytes(long bytes) {
        return String.format(Locale.ROOT, "%.1f MiB", bytes / (1024d * 1024d));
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
        long bytes = totalRemainingBytes(items);
        if (bytes > MAX_TOTAL_BYTES) throw new IllegalStateException("Ukuran unduhan tersisa tahap " + stage + " melewati batas 3 GB.");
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
        long total = 0L;
        for (DownloadItem item : items) {
            if (item.size > 0L) total = safeAdd(total, item.size);
        }
        return total;
    }

    private void checkStorage(File dir, long expected) throws Exception {
        if (dir == null || !dir.isDirectory()) throw new IllegalStateException("Folder instance tidak tersedia untuk pemeriksaan ruang penyimpanan.");
        long available = dir.getUsableSpace();
        long required = safeAdd(expected, 128L * 1024L * 1024L);
        if (available <= 0L) {
            throw new IllegalStateException("Ruang kosong tidak dapat dipastikan oleh Android; AXIS memblokir unduhan agar penyimpanan tidak penuh.");
        }
        if (required > available) {
            throw new IllegalStateException("Ruang penyimpanan tidak cukup. Dibutuhkan sekitar " + (required / (1024L * 1024L)) + " MB.");
        }
    }

    private void downloadVerified(String address, File destination, String expectedSha1, long expectedSize) throws Exception {
        requireAllowedUrl(address);
        validateDownloadMetadata(expectedSha1, expectedSize, destination == null ? "artifact" : destination.getName());
        if (destination == null) throw new IllegalArgumentException("Tujuan download tidak valid.");
        if (isVerifiedExisting(new DownloadItem(address, destination, expectedSha1, expectedSize))) return;

        File parent = destination.getParentFile();
        ensureDir(parent);
        File partial = new File(parent, destination.getName() + ".axis-part");
        if (partial.isFile() && partial.length() > expectedSize && !partial.delete()) {
            throw new IllegalStateException("File parsial melebihi ukuran target dan tidak dapat dibersihkan.");
        }
        if (partial.isFile() && partial.length() == expectedSize) {
            if (expectedSha1.equalsIgnoreCase(digest(partial))) {
                moveVerifiedPartial(partial, destination);
                return;
            }
            if (!partial.delete()) throw new SecurityException("File parsial lengkap tetapi checksum salah dan tidak dapat dibersihkan.");
            throw new SecurityException("Checksum file parsial tidak cocok; file dibuang dan unduhan dihentikan.");
        }

        Exception last = null;
        for (int attempt = 1; attempt <= 3; attempt++) {
            HttpURLConnection connection = null;
            long offset = partial.isFile() ? partial.length() : 0L;
            if (offset < 0L || offset >= expectedSize) {
                throw new SecurityException("Offset file parsial tidak valid; unduhan diblokir.");
            }
            try {
                connection = (HttpURLConnection) new URL(address).openConnection();
                connection.setConnectTimeout(25_000);
                connection.setReadTimeout(35_000);
                connection.setInstanceFollowRedirects(true);
                connection.setRequestProperty("User-Agent", "IMZYY-AXIS-Launcher/1.1");
                connection.setRequestProperty("Accept-Encoding", "identity");
                if (offset > 0L) connection.setRequestProperty("Range", "bytes=" + offset + "-");

                int code = connection.getResponseCode();
                requireAllowedUrl(connection.getURL().toString());
                if (offset == 0L) {
                    if (code != HttpURLConnection.HTTP_OK) {
                        throw new IllegalStateException("HTTP " + code + " saat mengambil file Minecraft.");
                    }
                } else {
                    if (code == 200) {
                        // Do not silently restart a large artifact from byte zero after a partial transfer.
                        throw new IllegalStateException("Server tidak mendukung HTTP Range resume. File parsial "
                                + formatBytes(offset) + " dipertahankan; AXIS tidak mengunduh ulang dari awal.");
                    }
                    if (code != 206) {
                        throw new IllegalStateException("HTTP " + code + " saat melanjutkan file parsial Minecraft.");
                    }
                    validateContentRange(connection.getHeaderField("Content-Range"), offset, expectedSize);
                }

                long contentLength = connection.getContentLengthLong();
                long remainingExpected = expectedSize - offset;
                if (contentLength > remainingExpected) {
                    throw new SecurityException("Server mengirim lebih banyak byte daripada sisa ukuran metadata Mojang.");
                }
                if (offset > 0L && contentLength >= 0L && contentLength != remainingExpected) {
                    throw new SecurityException("Content-Length Range tidak sama dengan sisa ukuran file yang diminta.");
                }
                try (InputStream in = new BufferedInputStream(connection.getInputStream());
                     FileOutputStream out = new FileOutputStream(partial, offset > 0L)) {
                    byte[] buffer = new byte[64 * 1024];
                    long received = 0L;
                    int read;
                    while ((read = in.read(buffer)) != -1) {
                        if (Thread.currentThread().isInterrupted()) throw new InterruptedException("Download dibatalkan.");
                        received = safeAdd(received, read);
                        if (received > remainingExpected) {
                            throw new SecurityException("File melebihi ukuran target selama transfer.");
                        }
                        out.write(buffer, 0, read);
                    }
                    out.getFD().sync();
                }

                if (partial.length() < expectedSize) {
                    throw new java.io.EOFException("Koneksi berhenti setelah " + formatBytes(partial.length())
                            + "; AXIS akan melanjutkan dari byte terakhir jika server mendukung Range.");
                }
                if (partial.length() != expectedSize) {
                    throw new SecurityException("Ukuran file final tidak cocok dengan metadata Mojang.");
                }
                if (!expectedSha1.equalsIgnoreCase(digest(partial))) {
                    throw new SecurityException("Checksum SHA-1 tidak cocok; file parsial dibuang.");
                }
                moveVerifiedPartial(partial, destination);
                return;
            } catch (Exception error) {
                last = error;
                if (error instanceof InterruptedException) {
                    Thread.currentThread().interrupt();
                    throw error; // Keep verified progress so the next explicit retry can resume.
                }
                String failureText = error.getMessage() == null ? "" : error.getMessage().toLowerCase(Locale.ROOT);
                if (failureText.contains("server tidak mendukung http range resume")) {
                    if (partial.exists() && !partial.delete()) {
                        throw new IllegalStateException("Server tidak mendukung HTTP Range; AXIS tidak membaca ulang payload. File parsial tidak dapat dibersihkan, hapus file .axis-part sebelum estimasi baru.", error);
                    }
                    throw new IllegalStateException("Server tidak mendukung HTTP Range. AXIS berhenti sebelum membaca ulang payload dan membuang file parsial yang tidak dapat dilanjutkan. Jalankan estimasi baru; file akan dihitung penuh sebelum unduhan berikutnya.", error);
                }
                boolean integrityFailure = error instanceof SecurityException
                        || failureText.contains("ukuran file final tidak cocok")
                        || failureText.contains("server mengirim lebih banyak byte")
                        || failureText.contains("file melebihi ukuran target");
                if (integrityFailure) {
                    partial.delete();
                    throw error;
                }
                boolean retryable = error instanceof java.io.IOException
                        || failureText.contains("http 408") || failureText.contains("http 429")
                        || failureText.matches(".*http 5[0-9][0-9].*");
                if (!retryable || attempt >= 3) throw error; // Resume only; never restart the payload at byte zero.
                try { Thread.sleep(attempt * 500L); }
                catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw interrupted;
                }
            } finally {
                if (connection != null) connection.disconnect();
            }
        }
        throw last == null ? new IllegalStateException("Unduhan gagal.") : last;
    }

    private static void validateContentRange(String value, long expectedStart, long expectedTotal) {
        if (value == null || !value.matches("(?i)bytes\\s+[0-9]+-[0-9]+/[0-9]+")) {
            throw new SecurityException("Header Content-Range server tidak valid; file parsial dipertahankan.");
        }
        String normalized = value.toLowerCase(Locale.ROOT).replace("bytes", "").trim();
        String[] rangeAndTotal = normalized.split("/", 2);
        String[] bounds = rangeAndTotal[0].trim().split("-", 2);
        try {
            long start = Long.parseLong(bounds[0]);
            long end = Long.parseLong(bounds[1]);
            long total = Long.parseLong(rangeAndTotal[1]);
            if (start != expectedStart || end < start || total != expectedTotal || end != total - 1L) {
                throw new SecurityException("Content-Range tidak cocok dengan offset/ukuran file yang diminta.");
            }
        } catch (NumberFormatException | ArrayIndexOutOfBoundsException error) {
            throw new SecurityException("Header Content-Range tidak dapat diproses.", error);
        }
    }

    private static void moveVerifiedPartial(File partial, File destination) throws Exception {
        try {
            Files.move(partial.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (Exception unsupported) {
            Files.move(partial.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private String httpGet(String address) throws Exception {
        return httpGet(address, MAX_METADATA_RESPONSE_BYTES);
    }

    private String httpGet(String address, long maximumBytes) throws Exception {
        requireAllowedUrl(address);
        if (maximumBytes <= 0L || maximumBytes > MAX_METADATA_RESPONSE_BYTES) {
            throw new IllegalArgumentException("Batas metadata HTTP tidak valid.");
        }
        HttpURLConnection connection = (HttpURLConnection) new URL(address).openConnection();
        try {
            connection.setConnectTimeout(20_000);
            connection.setReadTimeout(30_000);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty("User-Agent", "IMZYY-AXIS-Launcher/1.1");
            connection.setRequestProperty("Accept-Encoding", "identity");
            int code = connection.getResponseCode();
            if (code < 200 || code >= 300) throw new IllegalStateException("HTTP " + code + " saat mengambil metadata Mojang.");
            requireAllowedUrl(connection.getURL().toString());
            long declaredLength = connection.getContentLengthLong();
            if (declaredLength > maximumBytes) throw new IllegalStateException("Respons metadata Mojang melewati sisa batas preflight.");
            try (InputStream input = new BufferedInputStream(connection.getInputStream());
                 java.io.ByteArrayOutputStream output = new java.io.ByteArrayOutputStream()) {
                byte[] buffer = new byte[32 * 1024];
                long total = 0L;
                int count;
                while ((count = input.read(buffer)) != -1) {
                    total += count;
                    if (total > maximumBytes) throw new IllegalStateException("Respons metadata Mojang melewati sisa batas preflight.");
                    output.write(buffer, 0, count);
                }
                return new String(output.toByteArray(), StandardCharsets.UTF_8);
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

    private String digest(byte[] data) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-1");
        md.update(data);
        StringBuilder value = new StringBuilder();
        for (byte b : md.digest()) value.append(String.format(Locale.ROOT, "%02x", b & 0xff));
        return value.toString();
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

    static final class DownloadItem {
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
