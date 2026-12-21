package com.imzyyaxis.launcher;

import org.junit.Test;
import java.io.File;
import java.io.FileInputStream;
import java.util.HashSet;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import static org.junit.Assert.*;

public class BedrockQuickActionsPackGeneratorTest {
    @Test public void generatesTwelveUniquePlayerInvokedFunctions() throws Exception {
        File dir = new File(System.getProperty("java.io.tmpdir"), "axis-bedrock-actions-test-" + System.nanoTime());
        assertTrue(dir.mkdirs());
        File pack = BedrockQuickActionsPackGenerator.create(dir);
        assertTrue(pack.isFile());
        Set<String> functions = new HashSet<>();
        boolean eduNote = false;
        try (ZipInputStream input = new ZipInputStream(new FileInputStream(pack))) {
            ZipEntry entry;
            byte[] buffer = new byte[4096];
            while ((entry = input.getNextEntry()) != null) {
                if (entry.getName().startsWith("functions/axis/") && entry.getName().endsWith(".mcfunction")) functions.add(entry.getName());
                if ("README.txt".equals(entry.getName())) {
                    java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
                    int read; while ((read = input.read(buffer)) != -1) bytes.write(buffer, 0, read);
                    eduNote = bytes.toString("UTF-8").contains("Education feature");
                }
                input.closeEntry();
            }
        }
        assertEquals(12, functions.size());
        assertTrue(eduNote);
        assertEquals(12, BedrockQuickActionsPackGenerator.ACTIONS.length);
        delete(dir);
    }

    private void delete(File file) {
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) for (File child : children) delete(child);
        }
        //noinspection ResultOfMethodCallIgnored
        file.delete();
    }
}
