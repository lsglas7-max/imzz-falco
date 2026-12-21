package com.imzyyaxis.launcher;

import org.junit.Test;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.jar.Attributes;
import java.util.jar.Manifest;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class AxisLoaderInstallerRunnerTest {
    @Test
    public void buildsForgeHeadlessClientInstallerArguments() throws Exception {
        Fixture fixture = new Fixture("installClient");
        try {
            String[] args = AxisLoaderInstallerRunner.buildArguments(fixture.installer, "forge",
                    fixture.gameDir, fixture.home, fixture.temp);
            assertTrue(Arrays.asList(args).contains("--installClient"));
            assertTrue(Arrays.asList(args).contains(fixture.gameDir.getCanonicalPath()));
            assertTrue(Arrays.asList(args).contains("-Djava.awt.headless=true"));
            assertTrue(Arrays.asList(args).contains("-Djava.io.tmpdir=" + fixture.temp.getCanonicalPath()));
            assertEquals("-jar", args[4]);
        } finally { fixture.delete(); }
    }

    @Test
    public void acceptsNeoForgeKebabCaseClientFlag() throws Exception {
        Fixture fixture = new Fixture("install-client");
        try {
            String[] args = AxisLoaderInstallerRunner.buildArguments(fixture.installer, "neoforge",
                    fixture.gameDir, fixture.home, fixture.temp);
            assertTrue(Arrays.asList(args).contains("--install-client"));
        } finally { fixture.delete(); }
    }

    @Test
    public void rejectsInstallerWithoutExplicitHeadlessClientAction() throws Exception {
        Fixture fixture = new Fixture("installServer");
        try {
            AxisLoaderInstallerRunner.buildArguments(fixture.installer, "forge",
                    fixture.gameDir, fixture.home, fixture.temp);
            fail("Installer without client CLI action must not be executed");
        } catch (java.io.IOException expected) {
            assertTrue(expected.getMessage().contains("tidak menyediakan opsi CLI"));
        } finally { fixture.delete(); }
    }

    @Test
    public void waitsForNativeChildAndReturnsInstallerExitCode() throws Exception {
        Fixture fixture = new Fixture("installClient");
        try {
            AtomicReference<String[]> captured = new AtomicReference<>();
            int result = AxisLoaderInstallerRunner.run(fixture.installer, "forge", fixture.javaBinary,
                    fixture.runtimeHome, fixture.gameDir, fixture.nativeDir, fixture.log,
                    fixture.home, fixture.temp, new AxisLoaderInstallerRunner.ProcessHost() {
                        @Override public int spawn(String linker, String java, String runtime,
                                String working, String nativePath, String logPath, String socket, String[] args) {
                            assertEquals("/system/bin/linker64", linker);
                            captured.set(args);
                            return 321;
                        }
                        @Override public int waitFor(int processId) { assertEquals(321, processId); return 0; }
                        @Override public boolean signal(int processId, boolean force) { return false; }
                    }, 5000L);
            assertEquals(0, result);
            assertTrue(Arrays.asList(captured.get()).contains("--installClient"));
        } finally { fixture.delete(); }
    }

    @Test
    public void stopsInstallerWhenItExceedsTimeout() throws Exception {
        Fixture fixture = new Fixture("installClient");
        try {
            CountDownLatch killed = new CountDownLatch(1);
            try {
                AxisLoaderInstallerRunner.run(fixture.installer, "forge", fixture.javaBinary,
                        fixture.runtimeHome, fixture.gameDir, fixture.nativeDir, fixture.log,
                        fixture.home, fixture.temp, new AxisLoaderInstallerRunner.ProcessHost() {
                            @Override public int spawn(String linker, String java, String runtime,
                                    String working, String nativePath, String logPath, String socket, String[] args) { return 654; }
                            @Override public int waitFor(int processId) {
                                try { killed.await(10, TimeUnit.SECONDS); }
                                catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
                                return 137;
                            }
                            @Override public boolean signal(int processId, boolean force) {
                                if (force) killed.countDown();
                                return true;
                            }
                        }, 1000L);
                fail("Installer timeout must fail the operation");
            } catch (java.io.IOException expected) {
                assertTrue(expected.getMessage().contains("melewati batas waktu"));
            }
        } finally { fixture.delete(); }
    }

    private static final class Fixture {
        final File root;
        final File installer;
        final File gameDir;
        final File home;
        final File temp;
        final File runtimeHome;
        final File javaBinary;
        final File nativeDir;
        final File log;

        Fixture(String clientFlag) throws Exception {
            root = Files.createTempDirectory("axis-installer-runner-").toFile();
            installer = new File(root, "installer.jar");
            gameDir = new File(root, ".minecraft");
            home = new File(root, "home");
            temp = new File(root, "tmp");
            runtimeHome = new File(root, "runtime");
            javaBinary = new File(runtimeHome, "bin/java");
            nativeDir = new File(root, "native");
            log = new File(root, "installer.log");
            gameDir.mkdirs(); home.mkdirs(); temp.mkdirs(); javaBinary.getParentFile().mkdirs(); javaBinary.createNewFile(); nativeDir.mkdirs();
            Manifest manifest = new Manifest();
            manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
            manifest.getMainAttributes().put(Attributes.Name.MAIN_CLASS, "example.Installer");
            try (ZipOutputStream output = new ZipOutputStream(new FileOutputStream(installer))) {
                output.putNextEntry(new ZipEntry("META-INF/MANIFEST.MF"));
                manifest.write(output);
                output.closeEntry();
                output.putNextEntry(new ZipEntry("install_profile.json"));
                output.write("{}".getBytes(StandardCharsets.UTF_8));
                output.closeEntry();
                output.putNextEntry(new ZipEntry("example/Installer.class"));
                output.write(("constant-pool:" + clientFlag).getBytes(StandardCharsets.UTF_8));
                output.closeEntry();
            }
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
