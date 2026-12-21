package com.imzyyaxis.desktop;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Safely extracts only host-native files from Mojang desktop classifier archives. */
public final class DesktopNativeExtractor {
    private static final Set<String> NATIVE_SUFFIXES;
    static {
        Set<String> values = new HashSet<String>();
        values.add(".dll");
        values.add(".so");
        values.add(".dylib");
        values.add(".jnilib");
        NATIVE_SUFFIXES = Collections.unmodifiableSet(values);
    }

    private DesktopNativeExtractor() { }

    public static int extract(File archive, File destination, Set<String> excludedPrefixes) throws IOException {
        if (archive == null || !archive.isFile() || !archive.canRead()) {
            throw new IOException("Desktop native classifier archive is missing or unreadable.");
        }
        if (destination == null) throw new IllegalArgumentException("Native destination is required.");
        File root = destination.getCanonicalFile();
        if (!root.isDirectory() && !root.mkdirs()) throw new IOException("Cannot create desktop native directory.");
        Set<String> excludes = excludedPrefixes == null ? Collections.<String>emptySet() : excludedPrefixes;
        int extracted = 0;
        try (ZipFile zip = new ZipFile(archive)) {
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                if (entry.isDirectory() || excluded(entry.getName(), excludes) || !isNative(entry.getName())) continue;
                String relative = safeRelative(entry.getName());
                File output = new File(root, relative).getCanonicalFile();
                if (!output.toPath().startsWith(root.toPath())) {
                    throw new IOException("Native archive entry escaped destination: " + entry.getName());
                }
                File parent = output.getParentFile();
                if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
                    throw new IOException("Cannot create native output directory: " + parent);
                }
                File temporary = File.createTempFile("axis-native-", ".part", parent);
                boolean moved = false;
                try (InputStream input = zip.getInputStream(entry);
                     FileOutputStream outputStream = new FileOutputStream(temporary)) {
                    byte[] buffer = new byte[16384];
                    int read;
                    while ((read = input.read(buffer)) != -1) outputStream.write(buffer, 0, read);
                    outputStream.getFD().sync();
                }
                try {
                    Files.move(temporary.toPath(), output.toPath(), StandardCopyOption.REPLACE_EXISTING,
                            StandardCopyOption.ATOMIC_MOVE);
                    moved = true;
                } catch (java.nio.file.AtomicMoveNotSupportedException unsupported) {
                    Files.move(temporary.toPath(), output.toPath(), StandardCopyOption.REPLACE_EXISTING);
                    moved = true;
                } finally {
                    if (!moved) Files.deleteIfExists(temporary.toPath());
                }
                extracted++;
            }
        }
        return extracted;
    }

    private static boolean excluded(String entry, Set<String> prefixes) {
        for (String prefix : prefixes) {
            if (prefix != null && !prefix.isEmpty() && entry.startsWith(prefix)) return true;
        }
        return false;
    }

    private static boolean isNative(String value) {
        String lower = value.toLowerCase(java.util.Locale.ROOT);
        for (String suffix : NATIVE_SUFFIXES) if (lower.endsWith(suffix)) return true;
        return false;
    }

    private static String safeRelative(String value) throws IOException {
        if (value == null || value.isEmpty() || value.startsWith("/") || value.startsWith("\\")
                || value.indexOf('\0') >= 0 || value.indexOf(':') >= 0) {
            throw new IOException("Unsafe native archive path.");
        }
        String normalized = value.replace('\\', '/');
        for (String part : normalized.split("/")) {
            if (part.isEmpty() || part.equals(".") || part.equals("..")) {
                throw new IOException("Unsafe native archive path: " + value);
            }
        }
        return normalized;
    }
}
