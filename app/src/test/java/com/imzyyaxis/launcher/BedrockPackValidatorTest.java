package com.imzyyaxis.launcher;

import org.junit.Test;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import static org.junit.Assert.*;

public class BedrockPackValidatorTest {
    private static final String HEADER_ID = "10ddf34a-ea6f-4c87-9a82-0b7c14e7d001";
    private static final String MODULE_ID = "20ddf34a-ea6f-4c87-9a82-0b7c14e7d002";
    private byte[] zip(String... entries) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream out = new ZipOutputStream(bytes)) {
            for (int i = 0; i < entries.length; i += 2) {
                out.putNextEntry(new ZipEntry(entries[i]));
                out.write(entries[i + 1].getBytes(StandardCharsets.UTF_8));
                out.closeEntry();
            }
        }
        return bytes.toByteArray();
    }

    private final String manifest = "{\"format_version\":2,\"header\":{\"name\":\"test\",\"uuid\":\"" + HEADER_ID + "\",\"version\":[1,0,0],\"min_engine_version\":[1,20,0]},\"modules\":[{\"type\":\"resources\",\"uuid\":\"" + MODULE_ID + "\",\"version\":[1,0,0]}]}";

    private byte[] zipBytes(String name, byte[] value) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream out = new ZipOutputStream(bytes)) {
            out.putNextEntry(new ZipEntry(name));
            out.write(value);
            out.closeEntry();
        }
        return bytes.toByteArray();
    }

    @Test public void acceptsMcpackWithCompleteRootManifest() throws Exception {
        BedrockPackValidator.Result result = BedrockPackValidator.validate(new ByteArrayInputStream(zip("manifest.json", manifest, "textures/test.txt", "x")), "pack.mcpack");
        assertTrue(result.message, result.valid);
        assertEquals("resource-or-behavior-pack", result.kind);
    }

    @Test public void rejectsMcpackWithoutManifest() throws Exception {
        BedrockPackValidator.Result result = BedrockPackValidator.validate(new ByteArrayInputStream(zip("textures/test.png", "x")), "pack.mcpack");
        assertFalse(result.valid);
    }

    @Test public void rejectsManifestWithoutUuidAndModuleVersion() throws Exception {
        String bad = "{\"header\":{\"uuid\":\"test\",\"version\":[1,0,0]},\"modules\":[{\"type\":\"resources\",\"uuid\":\"" + MODULE_ID + "\"}]}";
        BedrockPackValidator.Result result = BedrockPackValidator.validate(new ByteArrayInputStream(zip("manifest.json", bad)), "pack.mcpack");
        assertFalse(result.valid);
    }

    @Test public void rejectsMalformedManifestJson() throws Exception {
        BedrockPackValidator.Result result = BedrockPackValidator.validate(new ByteArrayInputStream(zip("manifest.json", "{\"header\": [}")), "pack.mcpack");
        assertFalse(result.valid);
    }

    @Test public void acceptsWorldWithLevelDatAndDb() throws Exception {
        BedrockPackValidator.Result result = BedrockPackValidator.validate(new ByteArrayInputStream(zip("level.dat", "x", "db/CURRENT", "x")), "world.mcworld");
        assertTrue(result.valid);
        assertEquals("world", result.kind);
    }

    @Test public void rejectsPathTraversal() throws Exception {
        BedrockPackValidator.Result result = BedrockPackValidator.validate(new ByteArrayInputStream(zip("../manifest.json", manifest)), "bad.mcpack");
        assertFalse(result.valid);
        assertTrue(result.message.contains("path"));
    }

    @Test public void validatesNestedPackInsideAddonContainer() throws Exception {
        byte[] innerPack = zip("manifest.json", manifest, "textures/sample.txt", "texture");
        byte[] addon = zipBytes("packs/base.mcpack", innerPack);
        BedrockPackValidator.Result result = BedrockPackValidator.validate(new ByteArrayInputStream(addon), "addon.mcaddon");
        assertTrue(result.message, result.valid);
        assertEquals(1, result.nestedPackCount);
        assertTrue(result.entries >= 3);
    }

    @Test public void rejectsInvalidNestedPackInsideAddonContainer() throws Exception {
        byte[] invalidInnerPack = zip("manifest.json", "{\"header\":[}");
        byte[] addon = zipBytes("packs/base.mcpack", invalidInnerPack);
        BedrockPackValidator.Result result = BedrockPackValidator.validate(new ByteArrayInputStream(addon), "addon.mcaddon");
        assertFalse(result.valid);
        assertTrue(result.message.contains("tidak valid"));
    }
}
