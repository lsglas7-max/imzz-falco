package com.imzyyaxis.launcher;

import android.content.Context;
import android.content.pm.ApplicationInfo;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Enumeration;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Locates the directory that holds AXIS' bundled ARM64 shared objects (libaxisengine.so, libopenal.so,
 * libmobileglues.so, libpojavexec.so ...) as real files.
 *
 * <p>The Bionic JVM child process is started through /system/bin/linker64 and every pre-flight check looks
 * for these libraries as plain files, so they must exist on disk. Android normally unpacks them into
 * {@link ApplicationInfo#nativeLibraryDir} at install time, but some installers/ROMs (and updates over an
 * APK that was packaged with extractNativeLibs=false) leave that directory empty while the app process can
 * still load the libraries straight from the APK. Then every check failed with
 * "libaxisengine.so tidak ditemukan di folder nativeLibraryDir aplikasi".
 *
 * <p>When the official directory is complete it is returned untouched. Otherwise the lib/arm64-v8a/*.so
 * entries are copied from the installed APK (base and split APKs) into the app's private files directory,
 * once per installed APK build, and that directory is returned instead.
 */
final class AxisNativeLibraries {
    static final String ENGINE_LIBRARY = "libaxisengine.so";
    private static final String ABI_FOLDER = "lib/arm64-v8a/";
    private static final String ROOT_FOLDER = "axis-native";
    private static final String COMPLETE_MARKER = ".axis-native-complete";
    private static final long MAX_LIBRARY_BYTES = 256L * 1024L * 1024L;
    private static final long MAX_TOTAL_BYTES = 768L * 1024L * 1024L;

    private AxisNativeLibraries() { }

    /** Directory containing the AXIS native libraries as files. Never null; callers still check isDirectory(). */
    static synchronized File directory(Context context) {
        ApplicationInfo info = context.getApplicationInfo();
        File official = info.nativeLibraryDir == null ? null : new File(info.nativeLibraryDir);
        if (official != null && new File(official, ENGINE_LIBRARY).isFile()) return official;
        try {
            File extracted = extractFromApk(context, info);
            if (extracted != null) return extracted;
        } catch (Exception ignored) {
            // Fall through to the official directory so callers report their usual, specific error.
        }
        return official != null ? official : new File(context.getFilesDir(), ROOT_FOLDER + "/missing");
    }

    private static File extractFromApk(Context context, ApplicationInfo info) throws IOException {
        File base = info.sourceDir == null ? null : new File(info.sourceDir);
        if (base == null || !base.isFile()) return null;
        File root = new File(context.getFilesDir(), ROOT_FOLDER);
        String stamp = Long.toHexString(base.length()) + "-" + Long.toHexString(base.lastModified());
        File target = new File(root, stamp);
        if (isComplete(target)) return target;

        if (!root.isDirectory() && !root.mkdirs() && !root.isDirectory()) {
            throw new IOException("Folder native AXIS tidak dapat dibuat.");
        }
        File staging = new File(root, ".tmp-" + UUID.randomUUID());
        if (!staging.mkdirs()) throw new IOException("Folder sementara native AXIS tidak dapat dibuat.");
        boolean committed = false;
        try {
            long[] total = {0L};
            extractApk(base, staging, total);
            if (info.splitSourceDirs != null) {
                for (String split : info.splitSourceDirs) {
                    if (split != null) extractApk(new File(split), staging, total);
                }
            }
            if (!new File(staging, ENGINE_LIBRARY).isFile()) return null;
            try (OutputStream marker = new FileOutputStream(new File(staging, COMPLETE_MARKER))) {
                marker.write(stamp.getBytes("UTF-8"));
            }
            if (!staging.renameTo(target)) {
                // Another AXIS process (the game runs in :axis_game) may have finished first.
                if (!isComplete(target)) throw new IOException("Native library AXIS tidak dapat dipasang.");
            } else {
                committed = true;
            }
            deleteStale(root, target);
            return target;
        } finally {
            if (!committed) deleteTree(staging);
        }
    }

    private static boolean isComplete(File directory) {
        return new File(directory, COMPLETE_MARKER).isFile() && new File(directory, ENGINE_LIBRARY).isFile();
    }

    private static void extractApk(File apk, File destination, long[] total) throws IOException {
        if (!apk.isFile()) return;
        try (ZipFile zip = new ZipFile(apk)) {
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                String name = entry.getName();
                if (entry.isDirectory() || !name.startsWith(ABI_FOLDER) || !name.endsWith(".so")) continue;
                String fileName = name.substring(ABI_FOLDER.length());
                if (!fileName.matches("lib[A-Za-z0-9_.+-]{1,120}\\.so") || fileName.contains("..")) continue;
                File out = new File(destination, fileName);
                try (InputStream in = zip.getInputStream(entry); OutputStream stream = new FileOutputStream(out)) {
                    byte[] buffer = new byte[64 * 1024];
                    long copied = 0L;
                    int read;
                    while ((read = in.read(buffer)) > 0) {
                        copied += read;
                        total[0] += read;
                        if (copied > MAX_LIBRARY_BYTES || total[0] > MAX_TOTAL_BYTES) {
                            throw new IOException("Native library AXIS melebihi batas ukuran: " + fileName);
                        }
                        stream.write(buffer, 0, read);
                    }
                }
                out.setReadable(true, false);
            }
        }
    }

    private static void deleteStale(File root, File keep) {
        File[] children = root.listFiles();
        if (children == null) return;
        for (File child : children) {
            if (!child.equals(keep) && !child.getName().startsWith(".tmp-")) deleteTree(child);
        }
    }

    private static void deleteTree(File file) {
        File[] children = file.listFiles();
        if (children != null) for (File child : children) deleteTree(child);
        //noinspection ResultOfMethodCallIgnored
        file.delete();
    }
}
