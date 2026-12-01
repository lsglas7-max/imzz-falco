package com.imzyyaxis.launcher;

import android.content.ContentResolver;
import android.content.Context;
import android.net.Uri;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/** Safe import/export helpers for self-contained AXIS instance backups. */
final class InstanceBackupManager {
    private static final String BACKUP_MARKER = "axis-backup.json";
    private static final long MAX_ARCHIVE_BYTES = 1024L * 1024L * 1024L;
    private static final long MAX_EXPANDED_BYTES = 3L * 1024L * 1024L * 1024L;
    private static final long MAX_SINGLE_FILE_BYTES = 768L * 1024L * 1024L;
    private static final int MAX_ENTRIES = 80_000;
    private final Context context;

    InstanceBackupManager(Context context) {
        this.context = context.getApplicationContext();
    }

    JSONObject exportBackup(File instanceDir, Uri destination) throws Exception {
        if (instanceDir == null || !instanceDir.isDirectory()) throw new IllegalArgumentException("Instance sumber tidak ditemukan.");
        ContentResolver resolver = context.getContentResolver();
        OutputStream raw = resolver.openOutputStream(destination, "w");
        if (raw == null) throw new IOException("File tujuan backup tidak dapat dibuka.");
        CounterOutputStream counter = new CounterOutputStream(raw);
        int[] files = {0};
        try (ZipOutputStream zip = new ZipOutputStream(new BufferedOutputStream(counter))) {
            JSONObject marker = new JSONObject();
            marker.put("format", "imzyy-axis-instance-backup");
            marker.put("formatVersion", 1);
            marker.put("createdAt", System.currentTimeMillis());
            marker.put("app", "IMZYY AXIS LAUNCHER LITE");
            putBytes(zip, BACKUP_MARKER, marker.toString(2).getBytes(StandardCharsets.UTF_8));
            addDirectory(zip, instanceDir, instanceDir, files);
            zip.finish();
        }
        return new JSONObject().put("ok", true)
                .put("files", files[0])
                .put("bytes", counter.count)
                .put("message", "Backup instance berhasil diekspor (" + files[0] + " file).");
    }

    JSONObject importBackup(Uri source, File stagingDir) throws Exception {
        if (stagingDir.exists() && !deleteRecursively(stagingDir)) throw new IOException("Folder staging lama tidak dapat dibersihkan.");
        if (!stagingDir.mkdirs()) throw new IOException("Folder staging backup tidak dapat dibuat.");
        ContentResolver resolver = context.getContentResolver();
        InputStream input = resolver.openInputStream(source);
        if (input == null) throw new IOException("File backup tidak dapat dibuka.");
        CountingInputStream counted = new CountingInputStream(input, MAX_ARCHIVE_BYTES);
        long totalExpanded = 0;
        int entries = 0;
        Set<String> seen = new HashSet<>();
        byte[] buffer = new byte[32 * 1024];
        try (InputStream raw = counted; ZipInputStream zip = new ZipInputStream(new BufferedInputStream(raw))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                if (++entries > MAX_ENTRIES) throw new IllegalArgumentException("Backup memiliki terlalu banyak file.");
                String relative = safePath(entry.getName());
                if (relative.isEmpty()) { zip.closeEntry(); continue; }
                String key = relative.toLowerCase(java.util.Locale.ROOT);
                if (!seen.add(key)) throw new IllegalArgumentException("Backup memiliki path duplikat: " + relative);
                File target = new File(stagingDir, relative);
                ensureContained(stagingDir, target);
                if (entry.isDirectory()) {
                    if (!target.isDirectory() && !target.mkdirs()) throw new IOException("Folder backup tidak dapat dibuat.");
                    zip.closeEntry();
                    continue;
                }
                File parent = target.getParentFile();
                if (parent != null && !parent.isDirectory() && !parent.mkdirs()) throw new IOException("Folder file backup tidak dapat dibuat.");
                long fileBytes = 0;
                try (FileOutputStream out = new FileOutputStream(target)) {
                    int read;
                    while ((read = zip.read(buffer)) != -1) {
                        fileBytes += read;
                        totalExpanded += read;
                        if (fileBytes > MAX_SINGLE_FILE_BYTES || totalExpanded > MAX_EXPANDED_BYTES) {
                            throw new IllegalArgumentException("Backup melewati batas ekstraksi yang aman.");
                        }
                        out.write(buffer, 0, read);
                    }
                    out.getFD().sync();
                }
                zip.closeEntry();
            }
        } catch (Exception e) {
            deleteRecursively(stagingDir);
            throw e;
        }
        if (counted.count <= 0 || counted.count > MAX_ARCHIVE_BYTES) throw new IllegalArgumentException("Arsip backup kosong atau terlalu besar.");
        File markerFile = new File(stagingDir, BACKUP_MARKER);
        File metadataFile = new File(stagingDir, "instance.json");
        if (!markerFile.isFile() || !metadataFile.isFile()) throw new IllegalArgumentException("ZIP bukan backup instance AXIS yang valid.");
        JSONObject marker = new JSONObject(readSmallText(markerFile, 64 * 1024));
        if (!"imzyy-axis-instance-backup".equals(marker.optString("format")) || marker.optInt("formatVersion", -1) != 1) {
            throw new IllegalArgumentException("Format backup AXIS tidak didukung.");
        }
        JSONObject instance = new JSONObject(readSmallText(metadataFile, 1024 * 1024));
        String version = instance.optString("version", "").trim();
        if (!version.matches("[A-Za-z0-9._-]{1,32}")) throw new IllegalArgumentException("Metadata backup tidak memiliki ID versi Minecraft yang valid.");
        String loader = instance.optString("loader", "vanilla").trim().toLowerCase(java.util.Locale.ROOT);
        if (!loader.matches("vanilla|fabric|forge|neoforge|quilt")) throw new IllegalArgumentException("Metadata backup memakai loader yang tidak didukung.");
        instance.put("loader", loader);
        if (instance.optString("name", "").trim().isEmpty()) instance.put("name", "Imported instance");
        markerFile.delete();
        ensureDefaultFolders(stagingDir);
        return instance;
    }

    void copyInstance(File source, File destination) throws Exception {
        if (source == null || !source.isDirectory()) throw new IOException("Folder instance sumber tidak ditemukan.");
        if (destination.exists() && !deleteRecursively(destination)) throw new IOException("Folder clone lama tidak dapat dibersihkan.");
        if (!destination.mkdirs()) throw new IOException("Folder clone tidak dapat dibuat.");
        copyDirectory(source, source, destination);
    }

    private void addDirectory(ZipOutputStream zip, File root, File current, int[] files) throws Exception {
        File[] children = current.listFiles();
        if (children == null) return;
        for (File child : children) {
            String name = child.getName();
            if (name.startsWith(".axis-") || name.startsWith(".import-") || name.endsWith(".part") || "pending-installers".equals(name)) continue;
            // instance/.minecraft/<folder> are symlinks to instance/<folder>; the real folder is archived once.
            if (java.nio.file.Files.isSymbolicLink(child.toPath())) continue;
            String rootPath = root.getCanonicalPath();
            String path = child.getCanonicalPath();
            if (!path.startsWith(rootPath + File.separator)) throw new SecurityException("File instance keluar dari root backup.");
            if (child.isDirectory()) {
                addDirectory(zip, root, child, files);
            } else if (child.isFile()) {
                String relative = path.substring(rootPath.length() + 1).replace(File.separatorChar, '/');
                try (InputStream in = new BufferedInputStream(new FileInputStream(child))) {
                    zip.putNextEntry(new ZipEntry(relative));
                    byte[] buffer = new byte[32 * 1024];
                    int read;
                    while ((read = in.read(buffer)) != -1) zip.write(buffer, 0, read);
                    zip.closeEntry();
                }
                files[0]++;
            }
        }
    }

    private void putBytes(ZipOutputStream zip, String name, byte[] bytes) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(bytes);
        zip.closeEntry();
    }

    private void copyDirectory(File root, File current, File destinationRoot) throws Exception {
        File[] children = current.listFiles();
        if (children == null) return;
        for (File child : children) {
            String name = child.getName();
            if (name.startsWith(".axis-") || name.startsWith(".import-") || name.endsWith(".part") || "pending-installers".equals(name)) continue;
            // Symlinks to instance/<folder> are recreated at launch; the real folder is copied once.
            if (java.nio.file.Files.isSymbolicLink(child.toPath())) continue;
            String rootPath = root.getCanonicalPath();
            String path = child.getCanonicalPath();
            if (!path.startsWith(rootPath + File.separator)) throw new SecurityException("Path clone keluar dari instance sumber.");
            String relative = path.substring(rootPath.length() + 1);
            File target = new File(destinationRoot, relative);
            ensureContained(destinationRoot, target);
            if (child.isDirectory()) {
                if (!target.exists() && !target.mkdirs()) throw new IOException("Folder clone tidak dapat dibuat.");
                copyDirectory(root, child, destinationRoot);
            } else if (child.isFile()) {
                File parent = target.getParentFile();
                if (parent != null && !parent.exists() && !parent.mkdirs()) throw new IOException("Folder clone tidak dapat dibuat.");
                try (InputStream in = new BufferedInputStream(new FileInputStream(child)); FileOutputStream out = new FileOutputStream(target)) {
                    byte[] buffer = new byte[32 * 1024];
                    int read;
                    while ((read = in.read(buffer)) != -1) out.write(buffer, 0, read);
                    out.getFD().sync();
                }
            }
        }
    }

    private void ensureDefaultFolders(File root) throws IOException {
        String[] folders = {"mods", "config", "resourcepacks", "shaderpacks", "saves", "screenshots", "logs", "controls/imported"};
        for (String relative : folders) {
            File folder = new File(root, relative);
            ensureContained(root, folder);
            if (!folder.isDirectory() && !folder.mkdirs()) throw new IOException("Folder instance " + relative + " tidak dapat dibuat.");
        }
    }

    private static String safePath(String value) {
        if (value == null || value.trim().isEmpty()) return "";
        String normalized = value.replace('\\', '/');
        if (normalized.startsWith("/") || normalized.matches("^[A-Za-z]:.*")) throw new SecurityException("Backup berisi absolute path.");
        StringBuilder result = new StringBuilder();
        for (String part : normalized.split("/")) {
            if (part.isEmpty()) continue;
            if (part.equals(".") || part.equals("..") || part.indexOf('\0') >= 0) throw new SecurityException("Backup berisi path traversal.");
            if (result.length() > 0) result.append(File.separator);
            result.append(part);
        }
        return result.toString();
    }

    private static void ensureContained(File root, File target) throws IOException {
        String base = root.getCanonicalPath();
        String path = target.getCanonicalPath();
        if (!path.equals(base) && !path.startsWith(base + File.separator)) throw new SecurityException("Path file keluar dari folder yang diizinkan.");
    }

    private static String readSmallText(File file, long maxBytes) throws Exception {
        if (!file.isFile() || file.length() > maxBytes) throw new IOException("Metadata backup tidak valid atau terlalu besar.");
        try (FileInputStream input = new FileInputStream(file)) {
            byte[] bytes = new byte[(int) file.length()];
            int offset = 0;
            while (offset < bytes.length) {
                int read = input.read(bytes, offset, bytes.length - offset);
                if (read < 0) break;
                offset += read;
            }
            return new String(bytes, 0, offset, StandardCharsets.UTF_8);
        }
    }

    private static boolean deleteRecursively(File file) {
        if (file == null) return true;
        if (java.nio.file.Files.isSymbolicLink(file.toPath())) return file.delete();
        if (!file.exists()) return true;
        File[] children = file.listFiles();
        if (children != null) for (File child : children) if (!deleteRecursively(child)) return false;
        return file.delete() || !file.exists();
    }

    private static final class CountingInputStream extends FilterInputStream {
        final long limit;
        long count;
        CountingInputStream(InputStream input, long limit) { super(input); this.limit = limit; }
        @Override public int read() throws IOException {
            int value = super.read();
            if (value >= 0) add(1);
            return value;
        }
        @Override public int read(byte[] b, int off, int len) throws IOException {
            int n = super.read(b, off, len);
            if (n > 0) add(n);
            return n;
        }
        private void add(int amount) throws IOException {
            count += amount;
            if (count > limit) throw new IOException("Backup terkompresi melewati batas 1 GB.");
        }
    }

    private static final class CounterOutputStream extends java.io.FilterOutputStream {
        long count;
        CounterOutputStream(OutputStream out) { super(out); }
        @Override public void write(int value) throws IOException { out.write(value); count++; }
        @Override public void write(byte[] buffer, int offset, int length) throws IOException { out.write(buffer, offset, length); count += length; }
    }
}
