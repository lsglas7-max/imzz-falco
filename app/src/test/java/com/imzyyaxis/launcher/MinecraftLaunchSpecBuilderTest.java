package com.imzyyaxis.launcher;

import org.json.JSONObject;
import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class MinecraftLaunchSpecBuilderTest {
    @Test
    public void buildsLegacyAndModernMetadataArgumentsFromSafeDirectories() throws Exception {
        Fixture fixture = new Fixture();
        try {
            JSONObject metadata = new JSONObject()
                    .put("id", "1.20.1")
                    .put("mainClass", "net.minecraft.client.main.Main")
                    .put("type", "release")
                    .put("assets", "legacy")
                    .put("libraries", new org.json.JSONArray()
                            .put(new JSONObject().put("name", "org.lwjgl:lwjgl:3.3.3"))
                            .put(new JSONObject().put("name", "org.lwjgl:lwjgl-glfw:3.3.3")))
                    .put("minecraftArguments", "--username ${auth_player_name} --version ${version_name} "
                            + "--gameDir ${game_directory} --assetsDir ${assets_root} --assetIndex ${assets_index_name} "
                            + "--uuid ${auth_uuid} --accessToken ${auth_access_token} --userType ${user_type}");

            MinecraftLaunchSpecBuilder.LaunchSpec spec = fixture.build(metadata, null, "-Dfile.encoding=UTF-8");

            assertEquals("1.20.1", spec.versionId);
            assertTrue(Arrays.asList(spec.jvmArguments).contains("-Dorg.lwjgl.system.allocator=system"));
            assertEquals("net.minecraft.client.main.Main", spec.mainClass);
            assertEquals(17, spec.requiredJavaMajor);
            assertEquals(3, spec.lwjglMajor);
            assertEquals("3.3.3", spec.lwjglVersion);
            assertTrue(spec.classpath.contains(new File(fixture.versionDir, "1.20.1.jar").getCanonicalPath()));
            assertEquals("--username", spec.gameArguments[0]);
            assertEquals("AxisGuest", spec.gameArguments[1]);
            assertTrue(Arrays.asList(spec.jvmArguments).contains("-Dfile.encoding=UTF-8"));
            assertTrue(!Arrays.asList(spec.jvmArguments).contains("-Djava.library.path=" + fixture.nativeDir.getCanonicalPath()));
            assertEquals(0, spec.ignoredDesktopNativeCount);
        } finally {
            fixture.delete();
        }
    }

    @Test
    public void injectsServerAddressIntoLegacyMinecraftArguments() throws Exception {
        Fixture fixture = new Fixture();
        try {
            MinecraftLaunchSpecBuilder.LaunchSpec spec = fixture.buildWithServer(
                    fixture.baseMetadata(), null, "", "127.0.0.1:43127");
            java.util.List<String> args = Arrays.asList(spec.gameArguments);
            assertTrue(args.contains("--server"));
            assertTrue(args.contains("127.0.0.1"));
            assertTrue(args.contains("--port"));
            assertTrue(args.contains("43127"));
        } finally {
            fixture.delete();
        }
    }

    @Test
    public void modernQuickPlayReceivesTheInviteAddress() throws Exception {
        Fixture fixture = new Fixture();
        try {
            JSONObject metadata = fixture.baseMetadata()
                    .put("arguments", new JSONObject().put("game", new org.json.JSONArray()
                            .put("--quickPlayMultiplayer").put("${quickPlayMultiplayer}")));
            MinecraftLaunchSpecBuilder.LaunchSpec spec = fixture.buildWithServer(
                    metadata, null, "", "example.org:25565");
            assertEquals("--quickPlayMultiplayer", spec.gameArguments[0]);
            assertEquals("example.org:25565", spec.gameArguments[1]);
            assertTrue(!Arrays.asList(spec.gameArguments).contains("--server"));
        } finally {
            fixture.delete();
        }
    }

    @Test
    public void forwardsGraphicsProfileToChildJvmProperties() throws Exception {
        Fixture fixture = new Fixture();
        try {
            MinecraftLaunchSpecBuilder.LaunchSpec spec = MinecraftLaunchSpecBuilder.build(
                    fixture.gameDir, fixture.baseMetadata(), null, fixture.nativeDir,
                    fixture.runtimeNativeDir, 1280, 720, 512, 2048, "", "play.example:25565",
                    "gl4es", 90, 0.75f, false);
            java.util.List<String> jvm = Arrays.asList(spec.jvmArguments);
            assertTrue(jvm.contains("-Daxis.launch.lwjglMajor=3"));
            assertTrue(jvm.contains("-Daxis.launch.lwjglVersion=3.3.3"));
            assertTrue(jvm.contains("-Daxis.launch.rendererPreference=gl4es"));
            assertTrue(jvm.stream().anyMatch(argument -> argument.startsWith("-Daxis.launch.gl4esLibrary=")));
            assertTrue(jvm.contains("-Daxis.launch.fpsLimit=90"));
            assertTrue(jvm.contains("-Daxis.launch.renderScale=0.75"));
            assertTrue(jvm.contains("-Daxis.launch.vsync=false"));
            assertEquals("gl4es", spec.rendererPreference);
            assertEquals(90, spec.fpsLimit);
            assertEquals(0.75f, spec.renderScale, 0.0001f);
            assertTrue(!spec.vsync);
            java.util.List<String> game = Arrays.asList(spec.gameArguments);
            assertTrue(game.contains("play.example"));
            assertTrue(game.contains("25565"));
        } finally {
            fixture.delete();
        }
    }

    @Test
    public void resolvesInheritedFabricStyleProfileAndUsesParentClientJar() throws Exception {
        Fixture fixture = new Fixture();
        try {
            JSONObject parent = fixture.baseMetadata();
            File parentJson = new File(fixture.versionDir, "1.20.1.json");
            Files.write(parentJson.toPath(), parent.toString().getBytes(StandardCharsets.UTF_8));

            String childId = "fabric-loader-0.15.11-1.20.1";
            JSONObject childLibrary = new JSONObject().put("name", "net.fabricmc:fabric-loader:0.15.11");
            File loaderJar = new File(fixture.gameDir, "libraries/net/fabricmc/fabric-loader/0.15.11/fabric-loader-0.15.11.jar");
            Files.createDirectories(loaderJar.getParentFile().toPath());
            try (java.util.zip.ZipOutputStream archive = new java.util.zip.ZipOutputStream(Files.newOutputStream(loaderJar.toPath()))) {
                archive.putNextEntry(new java.util.zip.ZipEntry("fabric/loader.marker"));
                archive.write(new byte[]{1});
                archive.closeEntry();
            }

            JSONObject child = new JSONObject().put("id", childId).put("inheritsFrom", "1.20.1")
                    .put("mainClass", "net.fabricmc.loader.impl.launch.knot.KnotClient")
                    .put("libraries", new org.json.JSONArray().put(childLibrary));
            File childDir = new File(fixture.gameDir, "versions/" + childId);
            Files.createDirectories(childDir.toPath());
            Files.write(new File(childDir, childId + ".json").toPath(), child.toString().getBytes(StandardCharsets.UTF_8));

            MinecraftLaunchSpecBuilder.LaunchSpec spec = fixture.build(child, null, "");
            assertEquals(childId, spec.versionId);
            assertEquals("net.fabricmc.loader.impl.launch.knot.KnotClient", spec.mainClass);
            assertEquals(3, spec.lwjglMajor);
            assertEquals("3.3.3", spec.lwjglVersion);
            assertEquals(17, spec.requiredJavaMajor);
            assertTrue(spec.classpath.contains(new File(fixture.versionDir, "1.20.1.jar").getCanonicalPath()));
            assertTrue(spec.classpath.contains(loaderJar.getCanonicalPath()));
            assertEquals("--username", spec.gameArguments[0]);
            assertEquals("AxisGuest", spec.gameArguments[1]);
        } finally {
            fixture.delete();
        }
    }

    @Test
    public void rejectsMissingInheritedVersionMetadata() throws Exception {
        Fixture fixture = new Fixture();
        try {
            JSONObject child = new JSONObject().put("id", "fabric-loader-0.15.11-1.20.1")
                    .put("inheritsFrom", "1.20.1").put("mainClass", "net.fabricmc.loader.impl.launch.knot.KnotClient");
            try {
                MinecraftLaunchSpecBuilder.resolveInheritedMetadata(fixture.gameDir, child);
                fail("Missing inherited parent metadata was accepted");
            } catch (java.io.IOException expected) {
                assertTrue(expected.getMessage().contains("Inherited Minecraft metadata is missing"));
            }
        } finally {
            fixture.delete();
        }
    }

    @Test
    public void resolvesNativeModulesFromMojangLibraryCoordinates() throws Exception {
        JSONObject metadata = new JSONObject().put("id", "1.20.1").put("libraries", new org.json.JSONArray()
                .put(new JSONObject().put("name", "org.lwjgl:lwjgl:3.3.3"))
                .put(new JSONObject().put("name", "org.lwjgl:lwjgl-glfw:3.3.3"))
                .put(new JSONObject().put("name", "org.lwjgl:lwjgl-opengl:3.3.3"))
                .put(new JSONObject().put("name", "org.lwjgl:lwjgl-openal:3.3.3"))
                .put(new JSONObject().put("name", "org.lwjgl:lwjgl-jemalloc:3.3.3"))
                .put(new JSONObject().put("name", "org.lwjgl:lwjgl-stb:3.3.3")));
        java.util.Set<String> modules = MinecraftLaunchSpecBuilder.requiredLwjglModules(metadata);
        assertTrue(modules.contains("core"));
        assertTrue(modules.contains("glfw"));
        assertTrue(modules.contains("jemalloc"));
        assertTrue(modules.contains("stb"));
    }

    @Test
    public void resolvesExactLwjglVersionFromMojangLibraryCoordinates() throws Exception {
        JSONObject metadata = new JSONObject().put("libraries", new org.json.JSONArray()
                .put(new JSONObject().put("name", "org.lwjgl:lwjgl:3.3.3"))
                .put(new JSONObject().put("name", "org.lwjgl:lwjgl-glfw:3.3.3"))
                .put(new JSONObject().put("name", "org.lwjgl:lwjgl-opengl:3.3.3"))
                .put(new JSONObject().put("name", "org.lwjgl:lwjgl-openal:3.3.3")));
        assertEquals("3.3.3", MinecraftLaunchSpecBuilder.requiredLwjglVersion(metadata));
    }

    @Test
    public void rejectsConflictingLwjglVersionsInMojangMetadata() throws Exception {
        JSONObject metadata = new JSONObject().put("libraries", new org.json.JSONArray()
                .put(new JSONObject().put("name", "org.lwjgl:lwjgl:3.3.3"))
                .put(new JSONObject().put("name", "org.lwjgl:lwjgl-glfw:3.2.3")));
        try {
            MinecraftLaunchSpecBuilder.requiredLwjglVersion(metadata);
            fail("Conflicting LWJGL versions were accepted");
        } catch (IllegalArgumentException expected) {
            // Expected.
        }
    }

    @Test
    public void selectsLegacyAndModernLwjglMajorByMinecraftVersion() {
        assertEquals(2, MinecraftLaunchSpecBuilder.requiredLwjglMajor("1.12.2"));
        assertEquals(2, MinecraftLaunchSpecBuilder.requiredLwjglMajor("1.7.10"));
        assertEquals(3, MinecraftLaunchSpecBuilder.requiredLwjglMajor("1.13"));
        assertEquals(3, MinecraftLaunchSpecBuilder.requiredLwjglMajor("1.21.4-fabric"));
        assertEquals(2, MinecraftLaunchSpecBuilder.requiredLwjglMajor("18w42a"));
        assertEquals(3, MinecraftLaunchSpecBuilder.requiredLwjglMajor("18w43a"));
    }

    @Test
    public void rejectsInvalidGraphicsProfile() throws Exception {
        Fixture fixture = new Fixture();
        try {
            try {
                MinecraftLaunchSpecBuilder.build(fixture.gameDir, fixture.baseMetadata(), null,
                        fixture.nativeDir, fixture.runtimeNativeDir, 1280, 720, 512, 2048,
                        "", "", "unknown-renderer", 77, 0.43f, true);
                fail("Invalid graphics profile was accepted");
            } catch (IllegalArgumentException expected) {
                // Expected validation result.
            }
        } finally {
            fixture.delete();
        }
    }

    @Test
    public void rejectsMalformedInviteAddress() throws Exception {
        Fixture fixture = new Fixture();
        try {
            try {
                fixture.buildWithServer(fixture.baseMetadata(), null, "", "bad host:99999");
                fail("Malformed invite address was accepted");
            } catch (IllegalArgumentException expected) {
                // Expected.
            }
        } finally {
            fixture.delete();
        }
    }

    @Test
    public void rejectsVersionDirectoryTraversal() throws Exception {
        Fixture fixture = new Fixture();
        try {
            JSONObject metadata = fixture.baseMetadata().put("id", "../escape");
            expectRejected(fixture, metadata, "");
        } finally {
            fixture.delete();
        }
    }

    @Test
    public void rejectsAssetIndexTraversal() throws Exception {
        Fixture fixture = new Fixture();
        try {
            JSONObject metadata = fixture.baseMetadata().put("assetIndex", new JSONObject().put("id", "../escape"));
            expectRejected(fixture, metadata, "");
        } finally {
            fixture.delete();
        }
    }

    @Test
    public void rejectsCallerOverrideOfLwjglExtractionPath() throws Exception {
        Fixture fixture = new Fixture();
        try {
            expectRejected(fixture, fixture.baseMetadata(), "-Dorg.lwjgl.system.SharedLibraryExtractPath=/tmp/override");
        } finally {
            fixture.delete();
        }
    }

    @Test
    public void rejectsCallerOverrideOfOpenGlNativeBinding() throws Exception {
        Fixture fixture = new Fixture();
        try {
            expectRejected(fixture, fixture.baseMetadata(), "-Dorg.lwjgl.opengl.libname=/tmp/libng_gl4es.so");
        } finally {
            fixture.delete();
        }
    }

    @Test
    public void rejectsCallerOverrideOfOpenAlNativeBinding() throws Exception {
        Fixture fixture = new Fixture();
        try {
            expectRejected(fixture, fixture.baseMetadata(), "-Dorg.lwjgl.openal.libname=/tmp/libopenal.so");
        } finally {
            fixture.delete();
        }
    }

    private static void expectRejected(Fixture fixture, JSONObject metadata, String extraArgs) throws Exception {
        try {
            fixture.build(metadata, null, extraArgs);
            fail("Unsafe launch metadata or JVM option was accepted");
        } catch (IllegalArgumentException | SecurityException expected) {
            // Expected validation result.
        }
    }

    private static final class Fixture {
        final File root;
        final File gameDir;
        final File versionDir;
        final File nativeDir;
        final File runtimeNativeDir;

        Fixture() throws Exception {
            root = Files.createTempDirectory("axis-launch-spec").toFile();
            gameDir = new File(root, ".minecraft");
            versionDir = new File(gameDir, "versions/1.20.1");
            nativeDir = new File(root, "native");
            runtimeNativeDir = new File(root, "runtime-natives");
            if (!new File(versionDir, "1.20.1.jar").getParentFile().mkdirs()
                    || !nativeDir.mkdirs() || !runtimeNativeDir.mkdirs()
                    || !new File(gameDir, "assets/indexes").mkdirs()) {
                throw new IllegalStateException("Unable to prepare launch-spec fixture");
            }
            Files.write(new File(gameDir, "assets/indexes/legacy.json").toPath(),
                    "{}".getBytes(StandardCharsets.UTF_8));
            try (java.util.zip.ZipOutputStream archive = new java.util.zip.ZipOutputStream(
                    Files.newOutputStream(new File(versionDir, "1.20.1.jar").toPath()))) {
                archive.putNextEntry(new java.util.zip.ZipEntry("META-INF/MANIFEST.MF"));
                archive.write("Manifest-Version: 1.0\n".getBytes(StandardCharsets.UTF_8));
                archive.closeEntry();
            }
            new File(gameDir, "libraries").mkdirs();
            writeJar("org/lwjgl/lwjgl/3.3.3/lwjgl-3.3.3.jar");
            writeJar("org/lwjgl/lwjgl-glfw/3.3.3/lwjgl-glfw-3.3.3.jar");
        }

        private void writeJar(String relative) throws Exception {
            File jar = new File(new File(gameDir, "libraries"), relative);
            Files.createDirectories(jar.getParentFile().toPath());
            try (java.util.zip.ZipOutputStream archive = new java.util.zip.ZipOutputStream(Files.newOutputStream(jar.toPath()))) {
                archive.putNextEntry(new java.util.zip.ZipEntry("META-INF/MANIFEST.MF"));
                archive.write("Manifest-Version: 1.0\n".getBytes(StandardCharsets.UTF_8));
                archive.closeEntry();
            }
        }

        JSONObject baseMetadata() throws Exception {
            return new JSONObject()
                    .put("id", "1.20.1")
                    .put("mainClass", "net.minecraft.client.main.Main")
                    .put("type", "release")
                    .put("assets", "legacy")
                    .put("libraries", new org.json.JSONArray()
                            .put(new JSONObject().put("name", "org.lwjgl:lwjgl:3.3.3"))
                            .put(new JSONObject().put("name", "org.lwjgl:lwjgl-glfw:3.3.3")))
                    .put("minecraftArguments", "--username ${auth_player_name} --version ${version_name}");
        }

        MinecraftLaunchSpecBuilder.LaunchSpec build(JSONObject metadata, JSONObject account,
                String extraArgs) throws Exception {
            return MinecraftLaunchSpecBuilder.build(gameDir, metadata, account,
                    nativeDir, runtimeNativeDir, 1280, 720, 384, 1536, extraArgs);
        }

        MinecraftLaunchSpecBuilder.LaunchSpec buildWithServer(JSONObject metadata, JSONObject account,
                String extraArgs, String serverAddress) throws Exception {
            return MinecraftLaunchSpecBuilder.build(gameDir, metadata, account,
                    nativeDir, runtimeNativeDir, 1280, 720, 384, 1536, extraArgs, serverAddress);
        }

        void delete() {
            deleteRecursively(root);
        }

        private static void deleteRecursively(File file) {
            if (file == null || !file.exists()) return;
            File[] children = file.listFiles();
            if (children != null) for (File child : children) deleteRecursively(child);
            file.delete();
        }
    }
}
