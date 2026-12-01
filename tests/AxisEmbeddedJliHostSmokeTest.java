package com.imzyyaxis.launcher;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/** Host smoke test for AXIS' embedded libjvm/libjli/JLI_Launch JNI path. */
public final class AxisEmbeddedJliHostSmokeTest {
    private AxisEmbeddedJliHostSmokeTest() { }

    public static void main(String[] args) throws Exception {
        if (args.length != 1) throw new AssertionError("Pass the fake Android-JRE root directory");
        if (!AxisNativeEngine.isLoaded()) throw new AssertionError("AXIS native engine did not load");

        File runtimeRoot = new File(args[0]).getCanonicalFile();
        File jvm = new File(runtimeRoot, "lib/server/libjvm.so");
        File jli = new File(runtimeRoot, "lib/libjli.so");
        File nativeDirectory = new File(System.getProperty("java.library.path").split(File.pathSeparator)[0]).getCanonicalFile();
        File engine = new File(nativeDirectory, "libaxisengine.so");
        if (!jvm.isFile() || !jli.isFile() || !engine.isFile()) {
            throw new AssertionError("Fake JRE/JLI/AXIS engine files are incomplete");
        }

        File work = Files.createTempDirectory("axis-jli-work").toFile();
        File log = new File(work, "jli-version.log");
        File socket = new File(work, "probe.sock");
        int exit = AxisNativeEngine.launchEmbeddedJvm(jli.getAbsolutePath(), runtimeRoot.getAbsolutePath(),
                work.getAbsolutePath(), nativeDirectory.getAbsolutePath(), log.getAbsolutePath(),
                socket.getAbsolutePath(), "probe", new String[]{"-version"});
        String output = Files.readString(log.toPath(), StandardCharsets.UTF_8);
        if (exit != 0 || !output.contains("openjdk version \"21.0.1\"")) {
            throw new AssertionError("Embedded JLI invocation failed: exit=" + exit + ", output=" + output);
        }
        System.out.println("AXIS embedded JLI JNI smoke passed: dlopen(libjvm/libjli) -> JLI_Launch(-version)");
    }
}
