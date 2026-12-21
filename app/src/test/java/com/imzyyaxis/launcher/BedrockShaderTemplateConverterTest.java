package com.imzyyaxis.launcher;

import org.junit.Test;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;
import static org.junit.Assert.*;

public class BedrockShaderTemplateConverterTest {
    private byte[] zip() throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream out = new ZipOutputStream(bytes)) {
            out.putNextEntry(new ZipEntry("shaders/program/gbuffers_basic.vsh"));
            out.write("void main(){}".getBytes(StandardCharsets.UTF_8));
            out.closeEntry();
            out.putNextEntry(new ZipEntry("assets/minecraft/textures/sky/test.png"));
            out.write(java.util.Base64.getDecoder().decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNkYPhfDwAChwGA60e6kgAAAABJRU5ErkJggg=="));
            out.closeEntry();
        }
        return bytes.toByteArray();
    }

    @Test public void createsPbrPackAndReportsUnconvertedGlsl() throws Exception {
        File dir = new File(System.getProperty("java.io.tmpdir"), "axis-bedrock-shader-test-" + System.nanoTime());
        assertTrue(dir.mkdirs());
        BedrockShaderTemplateConverter.Result result = BedrockShaderTemplateConverter.convert(new ByteArrayInputStream(zip()), dir, "java.zip");
        assertTrue(result.mcpack.isFile());
        assertEquals(1, result.shaderProgramsFound);
        assertEquals(1, result.texturesCopied);
        boolean manifestPbr = false;
        boolean textureSet = false;
        boolean sampleColor = false;
        boolean report = false;
        try (ZipInputStream input = new ZipInputStream(new java.io.FileInputStream(result.mcpack))) {
            ZipEntry entry;
            byte[] buffer = new byte[8192];
            while ((entry = input.getNextEntry()) != null) {
                if ("manifest.json".equals(entry.getName())) {
                    ByteArrayOutputStream value = new ByteArrayOutputStream();
                    int read; while ((read = input.read(buffer)) != -1) value.write(buffer, 0, read);
                    String text = value.toString("UTF-8");
                    manifestPbr = text.contains("1, 21, 120") && text.contains("\\\"pbr\\\"");
                } else if (entry.getName().endsWith(".texture_set.json")) textureSet = true;
                else if (entry.getName().endsWith("axis_pbr_sample.png")) sampleColor = true;
                else if ("AXIS_SHADER_PORT_REPORT.txt".equals(entry.getName())) {
                    ByteArrayOutputStream value = new ByteArrayOutputStream();
                    int read; while ((read = input.read(buffer)) != -1) value.write(buffer, 0, read);
                    report = value.toString("UTF-8").contains("NOT converted");
                }
                input.closeEntry();
            }
        }
        assertTrue(manifestPbr);
        assertTrue(textureSet);
        assertTrue(sampleColor);
        assertTrue(report);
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
