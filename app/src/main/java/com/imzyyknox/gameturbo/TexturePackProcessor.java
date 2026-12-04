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
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;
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
        final long inputBytes;
        final int shrunk;
        Result(int c, int s, long b, Format f, long in, int shr) {
            converted = c; skipped = s; outputBytes = b; format = f; inputBytes = in; shrunk = shr;
        }
    }

    /** Progress + cancel hook. Called from the converting thread only. */
    interface Progress {
        void onProgress(int done, int total);
        boolean isCancelled();
    }

    /** One real texture taken from the user's pack, decoded for the before/after slider. */
    static final class Sample {
        final String name;
        final Bitmap bitmap;
        final int originalWidth;
        final int originalHeight;
        final long pngBytes;
        Sample(String n, Bitmap b, int ow, int oh, long bytes) {
            name = n; bitmap = b; originalWidth = ow; originalHeight = oh; pngBytes = bytes;
        }
    }

    static final int[] BLOCKS = {2, 3, 4, 6, 8};

    private static final int MAX_ARCHIVE_ENTRIES = 30000;
    private static final long MAX_ARCHIVE_BYTES = 512L * 1024L * 1024L;
    private static final int MAX_TEXTURE_BYTES = 32 * 1024 * 1024;
    private static final long MAX_TEXTURE_PIXELS = 6_000_000L;
    private static final int SMALL_ENTRY_BYTES = 1024 * 1024;
    private static final long MAX_QUEUE_BYTES = 24L * 1024L * 1024L;
    private static final int SAMPLE_MAX_BYTES = 256 * 1024;
    private static final int SAMPLE_MAX_EDGE = 256;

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
        return convert(source, output, pixelBlock, false, null);
    }

    /**
     * Converts every PNG under textures/ into a potato texture.
     * Reading and zip writing stay sequential (keeps entry order and a small memory footprint),
     * while PNG decode / box-average / re-encode run on up to three worker threads.
     *
     * @param shrinkVram Java only: block/item textures (without .mcmeta animation data) are written
     *                   at their reduced size, which really lowers GPU texture memory. Everything else
     *                   keeps its original dimensions.
     */
    static Result convert(File source, File output, final int pixelBlock, boolean shrinkVram, Progress progress) throws Exception {
        if (pixelBlock != 2 && pixelBlock != 3 && pixelBlock != 4 && pixelBlock != 6 && pixelBlock != 8) {
            throw new IllegalArgumentException("Ukuran pixel tidak valid");
        }
        final PackInfo info = inspect(source);
        final boolean shrink = shrinkVram && info.format == Format.JAVA;
        final HashSet<String> animated = new HashSet<>();
        int totalEntries;
        try (ZipFile scan = new ZipFile(source)) {
            totalEntries = Math.max(1, scan.size());
            if (shrink) {
                Enumeration<? extends ZipEntry> names = scan.entries();
                int seen = 0;
                while (names.hasMoreElements() && seen++ < MAX_ARCHIVE_ENTRIES) {
                    String n = names.nextElement().getName().replace('\\', '/');
                    if (n.endsWith(".mcmeta")) animated.add(n.substring(0, n.length() - 7));
                }
            }
        }
        final int threads = Math.max(1, Math.min(3, Runtime.getRuntime().availableProcessors() - 1));
        final int maxQueue = threads * 6;
        final AtomicInteger shrunk = new AtomicInteger();
        final int[] counters = new int[2]; // 0 = converted, 1 = skipped
        final ArrayDeque<Job> queue = new ArrayDeque<>();
        final HashSet<String> written = new HashSet<>();
        long queuedBytes = 0L;
        int entries = 0;
        long expandedBytes = 0L;
        ExecutorService pool = Executors.newFixedThreadPool(threads, new ThreadFactory() {
            @Override public Thread newThread(Runnable r) {
                Thread t = new Thread(r, "knox-potato-worker");
                t.setDaemon(true);
                t.setPriority(Thread.NORM_PRIORITY - 1);
                return t;
            }
        });
        try (ZipFile zip = new ZipFile(source);
             FileOutputStream fileOut = new FileOutputStream(output);
             ZipOutputStream out = new ZipOutputStream(new java.io.BufferedOutputStream(fileOut, 64 * 1024))) {
            Enumeration<? extends ZipEntry> enumeration = zip.entries();
            while (enumeration.hasMoreElements()) {
                if (progress != null && progress.isCancelled()) throw new CancellationException("Dibatalkan");
                ZipEntry entry = enumeration.nextElement();
                if (++entries > MAX_ARCHIVE_ENTRIES) throw new IllegalArgumentException("Pack memiliki terlalu banyak file");
                if (entry.getSize() > 0) {
                    expandedBytes += entry.getSize();
                    if (expandedBytes > MAX_ARCHIVE_BYTES) throw new IllegalArgumentException("Total isi resource pack melebihi batas aman 512 MB");
                }
                if (progress != null && (entries & 15) == 0) progress.onProgress(entries, totalEntries);
                String rawName = entry.getName().replace('\\', '/');
                if (!rawName.startsWith(info.rootPrefix)) continue;
                final String name = rawName.substring(info.rootPrefix.length());
                if (name.isEmpty() || name.startsWith("../") || name.contains("/../")) continue;
                // A Java client.jar is also a ZIP. Export only resource-pack content, never class files or META-INF.
                if (info.format == Format.JAVA
                        && !("pack.mcmeta".equals(name) || "pack.png".equals(name)
                        || name.startsWith("assets/") || name.startsWith("overlays/"))) continue;
                if (!written.add(name)) continue; // duplicate names would make ZipOutputStream throw
                Job job = new Job(name, entry.getTime(), entry.isDirectory());
                if (job.dir) {
                    // nothing to read
                } else if ("manifest.json".equals(name) && info.format == Format.BEDROCK) {
                    try (InputStream in = zip.getInputStream(entry)) {
                        job.data = regenerateBedrockManifest(readLimited(in, MAX_TEXTURE_BYTES));
                    }
                } else if (isTexturePng(name) && entry.getSize() <= MAX_TEXTURE_BYTES) {
                    try (InputStream in = zip.getInputStream(entry)) {
                        job.original = readLimited(in, MAX_TEXTURE_BYTES);
                    }
                    job.texture = true;
                    final byte[] bytes = job.original;
                    final boolean allowShrink = shrink && eligibleForShrink(name, animated);
                    job.future = pool.submit(new Callable<byte[]>() {
                        @Override public byte[] call() throws Exception {
                            return pixelatePng(bytes, pixelBlock, allowShrink, shrunk);
                        }
                    });
                } else if (entry.getSize() >= 0 && entry.getSize() <= SMALL_ENTRY_BYTES) {
                    try (InputStream in = zip.getInputStream(entry)) {
                        job.data = readLimited(in, SMALL_ENTRY_BYTES);
                    }
                } else {
                    // Large or unknown-size asset: flush everything queued first, then stream it
                    // straight through so nothing big is held in memory.
                    while (!queue.isEmpty()) writeHead(queue, out, counters);
                    queuedBytes = 0L;
                    out.putNextEntry(job.zipEntry());
                    try (InputStream in = zip.getInputStream(entry)) {
                        transfer(in, out, MAX_ARCHIVE_BYTES);
                    }
                    out.closeEntry();
                    if (isTexturePng(name)) counters[1]++;
                    continue;
                }
                queue.addLast(job);
                queuedBytes += job.weight();
                while (queue.size() > maxQueue || queuedBytes > MAX_QUEUE_BYTES) {
                    queuedBytes -= writeHead(queue, out, counters);
                    if (queue.isEmpty()) break;
                }
            }
            while (!queue.isEmpty()) writeHead(queue, out, counters);
            out.finish();
        } finally {
            pool.shutdownNow();
        }
        if (progress != null) progress.onProgress(totalEntries, totalEntries);
        if (counters[0] == 0) {
            // Do not leave a file that looks like a successful pixel pack.
            // The caller deletes the output on this exception.
            throw new IllegalArgumentException("Tidak ada tekstur PNG di folder textures/ yang bisa diproses. TGA dan format lain dipertahankan tanpa perubahan.");
        }
        return new Result(counters[0], counters[1], output.length(), info.format, source.length(), shrunk.get());
    }

    private static final class Job {
        final String name;
        final long time;
        final boolean dir;
        boolean texture;
        byte[] data;
        byte[] original;
        Future<byte[]> future;
        Job(String n, long t, boolean d) { name = n; time = t; dir = d; }
        long weight() { return (data != null ? data.length : 0L) + (original != null ? original.length : 0L); }
        ZipEntry zipEntry() {
            ZipEntry e = new ZipEntry(name);
            if (time > 0) e.setTime(time);
            return e;
        }
    }

    /** Writes the oldest queued entry. Returns the bytes it had been holding, for queue accounting. */
    private static long writeHead(ArrayDeque<Job> queue, ZipOutputStream out, int[] counters) throws Exception {
        Job job = queue.pollFirst();
        if (job == null) return 0L;
        long weight = job.weight();
        byte[] payload = job.data;
        if (job.texture) {
            byte[] transformed = null;
            try {
                transformed = job.future.get();
            } catch (ExecutionException ignored) {
                transformed = null; // keep the original texture rather than failing the whole pack
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new CancellationException("Dibatalkan");
            }
            if (transformed != null) { payload = transformed; counters[0]++; }
            else { payload = job.original; counters[1]++; }
        }
        out.putNextEntry(job.zipEntry());
        if (!job.dir && payload != null) out.write(payload);
        out.closeEntry();
        job.data = null; job.original = null; job.future = null;
        return weight;
    }

    /** Only static block/item art is safe to shrink. GUI sprites, fonts, entities, animations stay at full size. */
    private static boolean eligibleForShrink(String name, HashSet<String> animated) {
        if (!name.startsWith("assets/")) return false;
        String lower = name.toLowerCase(Locale.ROOT);
        boolean blockOrItem = lower.contains("/textures/block/") || lower.contains("/textures/blocks/")
                || lower.contains("/textures/item/") || lower.contains("/textures/items/");
        if (!blockOrItem) return false;
        return !animated.contains(name);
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

    private static byte[] pixelatePng(byte[] input, int block, boolean shrink, AtomicInteger shrunk) throws Exception {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(input, 0, input.length, bounds);
        int width = bounds.outWidth;
        int height = bounds.outHeight;
        if (width < 8 || height < 8 || (long) width * (long) height > MAX_TEXTURE_PIXELS) return null;
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inPreferredConfig = Bitmap.Config.ARGB_8888;
        Bitmap original = BitmapFactory.decodeByteArray(input, 0, input.length, options);
        if (original == null) return null;
        Bitmap result = null;
        try {
            result = potatoBitmap(original, block, shrink);
            if (result == null) return null;
            if (result.getWidth() != original.getWidth() || result.getHeight() != original.getHeight()) shrunk.incrementAndGet();
            ByteArrayOutputStream encoded = new ByteArrayOutputStream(Math.min(input.length + 256, 1024 * 1024));
            if (!result.compress(Bitmap.CompressFormat.PNG, 100, encoded)) return null;
            return encoded.toByteArray();
        } finally {
            if (result != null && result != original) result.recycle();
            original.recycle();
        }
    }

    /**
     * The potato filter. Each block x block cell becomes one flat colour (alpha-weighted average, so
     * transparent pixels never bleed dark fringes). Textures that only use fully opaque / fully
     * transparent pixels (leaves, glass, plants) stay cut-out, so they still render correctly in game.
     *
     * @param shrink when true and the size divides evenly, returns the small block-grid image itself
     *               (real VRAM saving). Otherwise the result has the same size as {@code src}.
     */
    static Bitmap potatoBitmap(Bitmap src, int block, boolean shrink) {
        if (src == null || block < 2) return null;
        final int w = src.getWidth();
        final int h = src.getHeight();
        if (w <= 0 || h <= 0) return null;
        int[] px = new int[w * h];
        src.getPixels(px, 0, w, 0, 0, w, h);
        boolean binaryAlpha = true;
        for (int i = 0; i < px.length; i++) {
            int a = px[i] >>> 24;
            if (a != 0 && a != 255) { binaryAlpha = false; break; }
        }
        final int bw = (w + block - 1) / block;
        final int bh = (h + block - 1) / block;
        final boolean small = shrink && w % block == 0 && h % block == 0 && bw >= 4 && bh >= 4;
        final int[] low = small ? new int[bw * bh] : null;
        for (int by = 0; by < bh; by++) {
            final int y0 = by * block;
            final int y1 = Math.min(h, y0 + block);
            for (int bx = 0; bx < bw; bx++) {
                final int x0 = bx * block;
                final int x1 = Math.min(w, x0 + block);
                long sa = 0, sr = 0, sg = 0, sb = 0;
                final int n = (y1 - y0) * (x1 - x0);
                for (int y = y0; y < y1; y++) {
                    int row = y * w;
                    for (int x = x0; x < x1; x++) {
                        int c = px[row + x];
                        int a = c >>> 24;
                        sa += a;
                        sr += ((c >> 16) & 255) * a;
                        sg += ((c >> 8) & 255) * a;
                        sb += (c & 255) * a;
                    }
                }
                int color = 0;
                if (sa > 0) {
                    int a = (int) ((sa + n / 2) / n);
                    if (binaryAlpha) a = a >= 128 ? 255 : 0;
                    if (a > 0) {
                        int r = (int) ((sr + sa / 2) / sa);
                        int g = (int) ((sg + sa / 2) / sa);
                        int b = (int) ((sb + sa / 2) / sa);
                        color = (a << 24) | (r << 16) | (g << 8) | b;
                    }
                }
                if (small) {
                    low[by * bw + bx] = color;
                } else {
                    for (int y = y0; y < y1; y++) {
                        int row = y * w;
                        for (int x = x0; x < x1; x++) px[row + x] = color;
                    }
                }
            }
        }
        return small
                ? Bitmap.createBitmap(low, bw, bh, Bitmap.Config.ARGB_8888)
                : Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888);
    }

    /** Size of the bitmap once written as PNG. Used only for the preview numbers. */
    static int pngSize(Bitmap bitmap) {
        if (bitmap == null) return 0;
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream(4096);
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
            return out.size();
        } catch (Throwable ignored) { return 0; }
    }

    // ------------------------------------------------------------------ preview samples
    private static final String[] PREFERRED = {
            "grass_block_side", "grass_side", "stone", "dirt", "cobblestone", "oak_planks", "planks_oak",
            "diamond_ore", "oak_log", "log_oak", "sand", "bricks", "brick", "iron_ore", "gold_ore",
            "coal_ore", "grass_block_top", "grass_top", "oak_leaves", "leaves_oak", "glass", "netherrack"
    };

    private static final class Candidate {
        final String name; final ZipEntry entry; final int score;
        Candidate(String n, ZipEntry e, int s) { name = n; entry = e; score = s; }
    }

    private static String baseName(String path) {
        int slash = path.lastIndexOf('/');
        String file = slash < 0 ? path : path.substring(slash + 1);
        return file.toLowerCase(Locale.ROOT).replace(".png", "");
    }

    /**
     * Picks a handful of real block textures from the pack for the before/after slider.
     * Square, non-animated textures only; large ones are decoded at reduced size for the preview.
     */
    static List<Sample> extractSamples(File archive, int max) throws Exception {
        PackInfo info = inspect(archive);
        ArrayList<Candidate> candidates = new ArrayList<>();
        try (ZipFile zip = new ZipFile(archive)) {
            Enumeration<? extends ZipEntry> entries = zip.entries();
            int seen = 0;
            while (entries.hasMoreElements() && seen++ < MAX_ARCHIVE_ENTRIES) {
                ZipEntry entry = entries.nextElement();
                if (entry.isDirectory() || entry.getSize() <= 0 || entry.getSize() > SAMPLE_MAX_BYTES) continue;
                String raw = entry.getName().replace('\\', '/');
                if (!raw.startsWith(info.rootPrefix)) continue;
                String name = raw.substring(info.rootPrefix.length());
                if (info.format == Format.JAVA && !name.startsWith("assets/")) continue;
                if (!isTexturePng(name)) continue;
                String lower = name.toLowerCase(Locale.ROOT);
                if (!(lower.contains("/block/") || lower.contains("/blocks/") || lower.contains("textures/blocks/"))) continue;
                String base = baseName(name);
                int score = 1000;
                for (int i = 0; i < PREFERRED.length; i++) if (PREFERRED[i].equals(base)) { score = i; break; }
                candidates.add(new Candidate(name, entry, score));
            }
            Collections.sort(candidates, (x, y) -> x.score != y.score ? Integer.compare(x.score, y.score) : x.name.compareTo(y.name));
            ArrayList<Sample> samples = new ArrayList<>();
            HashSet<String> usedNames = new HashSet<>();
            for (Candidate c : candidates) {
                if (samples.size() >= max) break;
                String base = baseName(c.name);
                if (!usedNames.add(base)) continue;
                byte[] bytes;
                try (InputStream in = zip.getInputStream(c.entry)) { bytes = readLimited(in, SAMPLE_MAX_BYTES); }
                BitmapFactory.Options bounds = new BitmapFactory.Options();
                bounds.inJustDecodeBounds = true;
                BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
                int w = bounds.outWidth, h = bounds.outHeight;
                if (w < 8 || h != w) continue; // skips animation strips and tiny files
                BitmapFactory.Options options = new BitmapFactory.Options();
                options.inPreferredConfig = Bitmap.Config.ARGB_8888;
                int sample = 1;
                while (w / sample > SAMPLE_MAX_EDGE) sample *= 2;
                options.inSampleSize = sample;
                Bitmap decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
                if (decoded == null) continue;
                samples.add(new Sample(base.toUpperCase(Locale.ROOT).replace('_', ' '), decoded, w, h, c.entry.getSize()));
            }
            return samples;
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
