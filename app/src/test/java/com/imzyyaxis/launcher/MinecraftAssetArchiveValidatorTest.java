package com.imzyyaxis.launcher;

import org.json.JSONObject;
import org.junit.Test;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class MinecraftAssetArchiveValidatorTest {
    @Test public void acceptsValidJavaResourcePackZip() throws Exception {
        File zip = archive(
                "pack.mcmeta", "{\"pack\":{\"pack_format\":15,\"description\":\"Test pack\"}}",
                "assets/minecraft/textures/block/test.png", "not-a-real-png-but-a-file-entry"
        );
        JSONObject metadata = MinecraftAssetArchiveValidator.validateResourcePack(zip);
        assertEquals(15, metadata.getInt("packFormat"));
    }

    @Test public void rejectsResourcePackWithoutRootMetadata() throws Exception {
        File zip = archive("assets/minecraft/lang/en_us.json", "{}" );
        expectInvalid(() -> MinecraftAssetArchiveValidator.validateResourcePack(zip));
    }

    @Test public void rejectsResourcePackWithInvalidMetadata() throws Exception {
        File zip = archive("pack.mcmeta", "{bad json", "assets/minecraft/lang/en_us.json", "{}" );
        expectInvalid(() -> MinecraftAssetArchiveValidator.validateResourcePack(zip));
    }

    @Test public void acceptsShaderPackWithRootShaderPrograms() throws Exception {
        File zip = archive(
                "shaders/core/basic.vsh", "void main() {}",
                "shaders/core/basic.fsh", "void main() {}"
        );
        MinecraftAssetArchiveValidator.validateShaderPack(zip);
    }

    @Test public void rejectsRandomZipAsShaderPack() throws Exception {
        File zip = archive("textures/stone.png", "not-a-real-png");
        expectInvalid(() -> MinecraftAssetArchiveValidator.validateShaderPack(zip));
    }

    @Test public void recognizesFabricMetadataAsModJar() throws Exception {
        File jar = archive("fabric.mod.json", "{\"schemaVersion\":1,\"id\":\"testmod\",\"version\":\"1.0.0\"}");
        MinecraftAssetArchiveValidator.validateModJar(jar);
    }

    @Test public void rejectsOrdinaryJavaLibraryJarAsMod() throws Exception {
        File jar = archive("META-INF/MANIFEST.MF", "Manifest-Version: 1.0\n", "example/Library.class", "not-real-bytecode");
        expectInvalid(() -> MinecraftAssetArchiveValidator.validateModJar(jar));
    }

    @Test public void rejectsArchivePathTraversal() throws Exception {
        File zip = archive("shaders/../outside.vsh", "void main() {}");
        expectInvalid(() -> MinecraftAssetArchiveValidator.validateShaderPack(zip));
    }

    private interface CheckedAction { void run() throws Exception; }

    private static void expectInvalid(CheckedAction action) throws Exception {
        try { action.run(); fail("Expected archive to be rejected"); }
        catch (IllegalArgumentException expected) { assertTrue(expected.getMessage() != null); }
    }

    private static File archive(String... nameAndContent) throws Exception {
        if (nameAndContent.length % 2 != 0) throw new IllegalArgumentException("Pairs required");
        File file = Files.createTempFile("axis-asset-test-", ".zip").toFile();
        file.deleteOnExit();
        try (ZipOutputStream out = new ZipOutputStream(new FileOutputStream(file))) {
            for (int i = 0; i < nameAndContent.length; i += 2) {
                out.putNextEntry(new ZipEntry(nameAndContent[i]));
                out.write(nameAndContent[i + 1].getBytes(StandardCharsets.UTF_8));
                out.closeEntry();
            }
        }
        return file;
    }
}
