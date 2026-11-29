package com.imzyyaxis.desktop;

import org.junit.Test;
import java.io.File;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import static org.junit.Assert.*;

public class AxisDesktopRuntimeTest {
    @Test public void commandContainsDesktopNativePathAndClasspath() throws Exception {
        File root = Files.createTempDirectory("axis-desktop-runtime").toFile();
        File java = new File(root, "java");
        File nativeDir = new File(root, "natives");
        File gameDir = new File(root, "game");
        File jar = new File(root, "client.jar");
        nativeDir.mkdirs();
        gameDir.mkdirs();
        Files.write(java.toPath(), new byte[]{1});
        Files.write(jar.toPath(), new byte[]{1});
        DesktopLaunchRequest request = new DesktopLaunchRequest(java, gameDir, nativeDir,
                "net.minecraft.client.main.Main", Collections.singletonList(jar),
                Collections.singletonList("-Xmx2G"), Arrays.asList("--username", "Axis"));
        List<String> command = AxisDesktopRuntime.buildCommand(request);
        assertTrue(command.contains("-Djava.library.path=" + nativeDir.getCanonicalPath()));
        assertTrue(command.contains("-Dorg.lwjgl.librarypath=" + nativeDir.getCanonicalPath()));
        assertTrue(command.contains("net.minecraft.client.main.Main"));
        assertTrue(command.contains("--username"));
        delete(root);
    }

    @Test public void rejectsLauncherOwnedNativeProperties() throws Exception {
        File root = Files.createTempDirectory("axis-desktop-managed").toFile();
        File java = new File(root, "java");
        File nativeDir = new File(root, "natives");
        File gameDir = new File(root, "game");
        File jar = new File(root, "client.jar");
        nativeDir.mkdirs(); gameDir.mkdirs();
        Files.write(java.toPath(), new byte[]{1}); Files.write(jar.toPath(), new byte[]{1});
        DesktopLaunchRequest request = new DesktopLaunchRequest(java, gameDir, nativeDir,
                "example.Main", Collections.singletonList(jar),
                Collections.singletonList("-Djava.library.path=/tmp/other"), Collections.<String>emptyList());
        try { AxisDesktopRuntime.buildCommand(request); fail("Managed JVM args must be blocked."); }
        catch (IllegalArgumentException expected) { }
        delete(root);
    }

    private static void delete(File file) {
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) for (File child : children) delete(child);
        }
        if (file.exists()) file.delete();
    }
}
