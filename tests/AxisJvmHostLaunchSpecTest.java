package com.imzyyaxis.launcher;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;

/** Host-side test for safe child-JVM command construction. */
public final class AxisJvmHostLaunchSpecTest {
    private AxisJvmHostLaunchSpecTest() { }

    public static void main(String[] args) throws Exception {
        File root = Files.createTempDirectory("axis-jvm-launch-spec").toFile();
        File bridge = new File(root, "axis-runtime-bridge.jar");
        File nativeDir = new File(root, "native");
        if (!bridge.createNewFile() || !nativeDir.mkdirs()) {
            throw new AssertionError("Unable to create temporary JVM launch-spec files");
        }
        try {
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
            System.out.println("AXIS child-JVM launch argument tests passed");
        } finally {
            bridge.delete();
            nativeDir.delete();
            root.delete();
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
