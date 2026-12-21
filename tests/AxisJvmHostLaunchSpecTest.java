package com.imzyyaxis.launcher;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.io.FileOutputStream;
import java.util.Arrays;

/** Host-side test for safe child-JVM command construction. */
public final class AxisJvmHostLaunchSpecTest {
    private AxisJvmHostLaunchSpecTest() { }

    public static void main(String[] args) throws Exception {
        File root = Files.createTempDirectory("axis-jvm-launch-spec").toFile();
        File bridge = new File(root, "axis-runtime-bridge.jar");
        File nativeDir = new File(root, "native");
        File renderer = new File(nativeDir, "libng_gl4es.so");
        File lwjglOpenGl = new File(nativeDir, "liblwjgl_opengl.so");
        File openAl = new File(nativeDir, "libopenal.so");
        File status = new File(root, "status.json");
        if (!bridge.createNewFile() || !nativeDir.mkdirs()) {
            throw new AssertionError("Unable to create temporary JVM launch-spec files");
        }
        try {
            writeNativeFixture(renderer);
            writeNativeFixture(lwjglOpenGl);
            writeNativeFixture(openAl);
            String gameClasspath = "/game/client.jar" + File.pathSeparator + "/game/libraries/*";
            String[] built = AxisJvmHost.buildJavaArguments(bridge, nativeDir, gameClasspath,
                    "net.minecraft.client.main.Main", new String[]{"-Xmx2G", "-Dfile.encoding=UTF-8"},
                    new String[]{"--username", "Player", "--version", "1.21.1"});
            if (built.length != 10) throw new AssertionError("Unexpected child JVM argument count: " + Arrays.toString(built));
            if (!"-Xmx2G".equals(built[0]) || !"-Dfile.encoding=UTF-8".equals(built[1])) {
                throw new AssertionError("User JVM options were not preserved");
            }
            if (!built[2].equals("-Djava.library.path=" + nativeDir.getCanonicalPath())) {
                throw new AssertionError("AXIS native library path was not injected");
            }
            if (!"-cp".equals(built[3])) throw new AssertionError("Classpath flag is missing");
            String expectedClasspath = bridge.getCanonicalPath() + File.pathSeparator + gameClasspath;
            if (!expectedClasspath.equals(built[4])) throw new AssertionError("Bridge JAR was not prepended to game classpath");
            if (!"net.minecraft.client.main.Main".equals(built[5])) throw new AssertionError("Main class mismatch");
            if (!"--username".equals(built[6]) || !"Player".equals(built[7])
                    || !"--version".equals(built[8]) || !"1.21.1".equals(built[9])) {
                throw new AssertionError("Minecraft arguments were not preserved: " + Arrays.toString(built));
            }
            assertRejected(bridge, nativeDir, gameClasspath, "bad class name!", new String[0]);
            assertRejected(bridge, nativeDir, gameClasspath, "net.minecraft.Main", new String[]{"-cp"});
            assertRejected(bridge, nativeDir, "  ", "net.minecraft.Main", new String[0]);

            String selected = AxisJvmHost.resolveRenderer("auto", nativeDir, false, true);
            if (!"gl4es".equals(selected)) throw new AssertionError("Auto renderer did not select the available GLES2 backend");
            String[] embedded = AxisJvmHost.buildEmbeddedGameArguments(bridge, nativeDir,
                    gameClasspath, "net.minecraft.client.main.Main", new String[]{"-Xmx2G"},
                    new String[]{"--username", "Player"}, status, "gl4es");
            if (!"-Xmx2G".equals(embedded[0])) throw new AssertionError("Embedded launch did not preserve user JVM options");
            if (!contains(embedded, "-Daxis.game.rendererLibrary=libng_gl4es.so")
                    || !contains(embedded, "-Daxis.game.rendererPath=" + renderer.getCanonicalPath())
                    || !contains(embedded, "-Dorg.lwjgl.opengl.libname=" + lwjglOpenGl.getCanonicalPath())
                    || !contains(embedded, "-Dorg.lwjgl.openal.libname=" + openAl.getCanonicalPath())
                    || !contains(embedded, "-Dorg.lwjgl.librarypath=" + nativeDir.getCanonicalPath())
                    || !contains(embedded, "-Daxis.game.statusFile=" + status.getCanonicalPath())) {
                throw new AssertionError("Embedded game bootstrap did not receive renderer/status properties");
            }
            if (!"com.imzyyaxis.runtime.AxisGameBootstrap".equals(embedded[embedded.length - 4])) {
                throw new AssertionError("Embedded child JVM main class is not AXIS bootstrap: " + Arrays.toString(embedded));
            }
            if (!"net.minecraft.client.main.Main".equals(embedded[embedded.length - 3])
                    || !"--username".equals(embedded[embedded.length - 2])
                    || !"Player".equals(embedded[embedded.length - 1])) {
                throw new AssertionError("Minecraft main class/arguments were not delegated by bootstrap: " + Arrays.toString(embedded));
            }
            assertRejectedEmbeddedOverride(bridge, nativeDir, gameClasspath, status,
                    "-Dorg.lwjgl.opengl.libname=/tmp/renderer-is-not-a-binding.so");
            assertRejectedEmbeddedOverride(bridge, nativeDir, gameClasspath, status,
                    "-Dorg.lwjgl.openal.libname=/tmp/untrusted-openal.so");
            assertRendererRejected(nativeDir, "mobileglues", false, true);
            assertRendererRejected(nativeDir, "zink", true, true);
            System.out.println("AXIS child-JVM launch argument and native renderer selection tests passed");
        } finally {
            bridge.delete();
            renderer.delete();
            lwjglOpenGl.delete();
            openAl.delete();
            nativeDir.delete();
            status.delete();
            root.delete();
        }
    }

    private static void writeNativeFixture(File file) throws IOException {
        try (FileOutputStream output = new FileOutputStream(file)) {
            output.write(new byte[8192]);
        }
    }

    private static void assertRejectedEmbeddedOverride(File bridge, File nativeDir,
            String classpath, File status, String override) throws Exception {
        try {
            AxisJvmHost.buildEmbeddedGameArguments(bridge, nativeDir, classpath,
                    "net.minecraft.client.main.Main", new String[]{override},
                    new String[0], status, "gl4es");
            throw new AssertionError("Embedded JVM accepted a caller override of an LWJGL native binding");
        } catch (IllegalArgumentException expected) {
            // Expected: LWJGL native library bindings are owned by the Android host.
        }
    }

    private static boolean contains(String[] values, String expected) {
        for (String value : values) if (expected.equals(value)) return true;
        return false;
    }

    private static void assertRendererRejected(File nativeDir, String renderer,
            boolean gles3, boolean gles2) throws Exception {
        try {
            AxisJvmHost.resolveRenderer(renderer, nativeDir, gles3, gles2);
            throw new AssertionError("Unsupported renderer selection was accepted: " + renderer);
        } catch (IllegalArgumentException | IllegalStateException expected) {
            // Expected: unavailable renderer or unsupported device API.
        }
    }

    private static void assertRejected(File bridge, File nativeDir, String classpath,
            String mainClass, String[] options) throws IOException {
        try {
            AxisJvmHost.buildJavaArguments(bridge, nativeDir, classpath, mainClass, options, null);
            throw new AssertionError("Invalid child-JVM launch spec was accepted");
        } catch (IllegalArgumentException expected) {
            // Expected: malformed classpath/class name or caller override of host-managed JVM flags.
        }
    }
}
