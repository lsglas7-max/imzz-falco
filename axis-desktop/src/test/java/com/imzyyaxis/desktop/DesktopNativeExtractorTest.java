package com.imzyyaxis.desktop;

import org.junit.Test;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.file.Files;
import java.util.Collections;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import static org.junit.Assert.*;

public class DesktopNativeExtractorTest {
    @Test public void extractsOnlyNativeFilesAndHonorsExclusions() throws Exception {
        File root = Files.createTempDirectory("axis-desktop-native-test").toFile();
        File archive = new File(root, "native.jar");
        try (ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(archive))) {
            add(zip, "org/example/libdemo.so", "native");
            add(zip, "META-INF/INDEX.LIST", "metadata");
            add(zip, "readme.txt", "text");
        }
        File output = new File(root, "out");
        assertEquals(1, DesktopNativeExtractor.extract(archive, output, Collections.singleton("META-INF/")));
        assertTrue(new File(output, "org/example/libdemo.so").isFile());
        assertFalse(new File(output, "META-INF/INDEX.LIST").exists());
        assertFalse(new File(output, "readme.txt").exists());
        delete(root);
    }

    @Test public void rejectsZipSlipEntry() throws Exception {
        File root = Files.createTempDirectory("axis-desktop-slip-test").toFile();
        File archive = new File(root, "native.jar");
        try (ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(archive))) {
            add(zip, "../escape.dll", "bad");
        }
        try {
            DesktopNativeExtractor.extract(archive, new File(root, "out"), Collections.<String>emptySet());
            fail("Zip-slip paths must be rejected.");
        } catch (java.io.IOException expected) { }
        assertFalse(new File(root.getParentFile(), "escape.dll").exists());
        delete(root);
    }

    private static void add(ZipOutputStream zip, String name, String content) throws Exception {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(content.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        zip.closeEntry();
    }

    private static void delete(File file) {
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) for (File child : children) delete(child);
        }
        if (file.exists()) file.delete();
    }
}
