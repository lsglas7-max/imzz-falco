package com.imzyyaxis.launcher;

import org.json.JSONObject;

import java.io.File;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Collections;

/** Verifies that estimates subtract resumable partial bytes without calling them verified cache. */
public final class MojangInstallEstimatePartialCacheTest {
    private static byte[] bytes(int size, int seed) {
        byte[] data = new byte[size];
        for (int i = 0; i < size; i++) data[i] = (byte) ((i * 31 + seed) & 0xff);
        return data;
    }

    private static String sha1(byte[] input) throws Exception {
        byte[] digest = MessageDigest.getInstance("SHA-1").digest(input);
        StringBuilder text = new StringBuilder();
        for (byte value : digest) text.append(String.format("%02x", value & 0xff));
        return text.toString();
    }

    private static void writePartial(File destination, byte[] complete, int partialBytes) throws Exception {
        Files.createDirectories(destination.getParentFile().toPath());
        Files.write(new File(destination.getParentFile(), destination.getName() + ".axis-part").toPath(),
                Arrays.copyOf(complete, partialBytes));
    }

    public static void main(String[] args) throws Exception {
        File root = Files.createTempDirectory("axis-estimate-partials").toFile();
        root.deleteOnExit();
        byte[] client = bytes(1000, 1);
        byte[] library = bytes(500, 2);
        byte[] asset = bytes(300, 3);

        File clientFile = new File(root, "versions/1.20.1/1.20.1.jar");
        File libraryFile = new File(root, "libraries/example/library.jar");
        File assetFile = new File(root, "assets/objects/aa/asset");
        File indexFile = new File(root, "assets/indexes/1.20.1.json");
        writePartial(clientFile, client, 250);
        writePartial(libraryFile, library, 100);
        Files.createDirectories(assetFile.getParentFile().toPath());
        Files.write(assetFile.toPath(), asset); // This file is fully verified cache.

        MojangGameInstaller.DownloadItem clientItem = new MojangGameInstaller.DownloadItem(
                "https://piston-data.mojang.com/client.jar", clientFile, sha1(client), client.length);
        MojangGameInstaller.DownloadItem libraryItem = new MojangGameInstaller.DownloadItem(
                "https://libraries.minecraft.net/library.jar", libraryFile, sha1(library), library.length);
        MojangGameInstaller.DownloadItem assetItem = new MojangGameInstaller.DownloadItem(
                "https://resources.download.minecraft.net/aa/asset", assetFile, sha1(asset), asset.length);

        MojangGameInstaller.Plan plan = new MojangGameInstaller.Plan(root, "1.20.1", new JSONObject(),
                new File(root, "versions"), new File(root, "libraries"), new File(root, "assets"),
                new File(root, "versions/1.20.1"), clientFile, clientItem, indexFile, "{}", "1.20.1",
                sha1(bytes(200, 4)), 200L, 100L, Collections.singletonList(libraryItem),
                Collections.singletonList(assetItem));
        JSONObject estimate = new MojangGameInstaller(progress -> { }).estimate(plan);

        long expectedRemaining = (1000L - 250L) + (500L - 100L);
        long expectedSessionNetwork = 100L + expectedRemaining;
        long expectedStorage = expectedRemaining + 200L + 128L * 1024L * 1024L;
        if (estimate.optLong("downloadBytes", -1L) != expectedRemaining) {
            throw new AssertionError("download estimate did not subtract resumable partial bytes: " + estimate.optLong("downloadBytes", -1L));
        }
        if (estimate.optLong("totalSessionNetworkBytes", -1L) != expectedSessionNetwork) {
            throw new AssertionError("session network estimate is incorrect");
        }
        if (estimate.optLong("cachedBytes", -1L) != asset.length) {
            throw new AssertionError("unverified partial bytes were counted as trusted cache");
        }
        if (estimate.optLong("resumablePartialBytes", -1L) != 350L) {
            throw new AssertionError("resumable partial bytes were not disclosed");
        }
        if (estimate.optLong("requiredStorageBytes", -1L) != expectedStorage) {
            throw new AssertionError("required free storage estimate is incorrect");
        }
        System.out.println("PASS: estimate subtracts resumable partial bytes, counts only SHA-1 verified cache, and reports remaining storage/data.");
    }
}
