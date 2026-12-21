package com.imzyyaxis.launcher;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.jar.Attributes;
import java.util.jar.Manifest;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Host smoke tests for the official Forge/NeoForge installer child-process boundary. */
public final class AxisLoaderInstallerRunnerSmokeTest {
    private AxisLoaderInstallerRunnerSmokeTest() { }

    public static void main(String[] args) throws Exception {
        testForgeArguments();
        testNeoForgeArguments();
        testRejectsInstallerWithoutHeadlessClientFlag();
        testWaitsForNativeProcess();
        testTimeoutSignalsNativeProcess();
        System.out.println("AxisLoaderInstallerRunner smoke tests: PASS (5)");
    }

    private static void testForgeArguments() throws Exception {
        Fixture fixture = new Fixture("installClient");
        try {
            String[] values = AxisLoaderInstallerRunner.buildArguments(fixture.installer, "forge",
                    fixture.game, fixture.home, fixture.temp);
            check(Arrays.asList(values).contains("--installClient"), "Forge must use the installer-verified client CLI flag");
            check(Arrays.asList(values).contains(fixture.game.getCanonicalPath()), "Forge target directory must be explicit");
            check(Arrays.asList(values).contains("-Djava.awt.headless=true"), "Installer must run headless");
        } finally { fixture.close(); }
    }

    private static void testNeoForgeArguments() throws Exception {
        Fixture fixture = new Fixture("install-client");
        try {
            String[] values = AxisLoaderInstallerRunner.buildArguments(fixture.installer, "neoforge",
                    fixture.game, fixture.home, fixture.temp);
            check(Arrays.asList(values).contains("--install-client"), "NeoForge kebab-case CLI must be accepted");
        } finally { fixture.close(); }
    }

    private static void testRejectsInstallerWithoutHeadlessClientFlag() throws Exception {
        Fixture fixture = new Fixture("installServer");
        try {
            try {
                AxisLoaderInstallerRunner.buildArguments(fixture.installer, "forge", fixture.game, fixture.home, fixture.temp);
                throw new AssertionError("An installer without a client CLI action was accepted");
            } catch (java.io.IOException expected) {
                check(expected.getMessage().contains("tidak menyediakan opsi CLI"), "Failure must explain missing client CLI");
            }
        } finally { fixture.close(); }
    }

    private static void testWaitsForNativeProcess() throws Exception {
        Fixture fixture = new Fixture("installClient");
        try {
            int result = AxisLoaderInstallerRunner.run(fixture.installer, "forge", fixture.javaBinary,
                    fixture.runtime, fixture.game, fixture.nativeDir, fixture.log, fixture.home, fixture.temp,
                    new AxisLoaderInstallerRunner.ProcessHost() {
                        @Override public int spawn(String linker, String java, String runtime, String work,
                                String nativePath, String log, String socket, String[] arguments) {
                            check("/system/bin/linker64".equals(linker), "Android linker64 must be used");
                            check(Arrays.asList(arguments).contains("--installClient"), "Installer CLI arguments must reach child process");
                            return 321;
                        }
                        @Override public int waitFor(int processId) { check(processId == 321, "Wrong child PID"); return 0; }
                        @Override public boolean signal(int processId, boolean force) { return false; }
                    }, 5000L);
            check(result == 0, "Successful installer child process must return exit code zero");
        } finally { fixture.close(); }
    }

    private static void testTimeoutSignalsNativeProcess() throws Exception {
        Fixture fixture = new Fixture("installClient");
        try {
            CountDownLatch signalled = new CountDownLatch(1);
            try {
                AxisLoaderInstallerRunner.run(fixture.installer, "forge", fixture.javaBinary,
                        fixture.runtime, fixture.game, fixture.nativeDir, fixture.log, fixture.home, fixture.temp,
                        new AxisLoaderInstallerRunner.ProcessHost() {
                            @Override public int spawn(String linker, String java, String runtime, String work,
                                    String nativePath, String log, String socket, String[] arguments) { return 654; }
                            @Override public int waitFor(int processId) {
                                try { signalled.await(); }
                                catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
                                return 143;
                            }
                            @Override public boolean signal(int processId, boolean force) {
                                signalled.countDown();
                                return true;
                            }
                        }, 1000L);
                throw new AssertionError("Installer timeout was not reported");
            } catch (java.io.IOException expected) {
                check(expected.getMessage().contains("melewati batas waktu"), "Timeout must be clearly reported");
            }
        } finally { fixture.close(); }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static final class Fixture {
        final File root;
        final File installer;
        final File game;
        final File home;
        final File temp;
        final File runtime;
        final File javaBinary;
        final File nativeDir;
        final File log;

        Fixture(String flag) throws Exception {
            root = Files.createTempDirectory("axis-loader-runner-").toFile();
            installer = new File(root, "loader-installer.jar");
            game = new File(root, ".minecraft");
            home = new File(root, "home");
            temp = new File(root, "tmp");
            runtime = new File(root, "runtime");
            javaBinary = new File(runtime, "bin/java");
            nativeDir = new File(root, "native");
            log = new File(root, "installer.log");
            game.mkdirs(); home.mkdirs(); temp.mkdirs(); javaBinary.getParentFile().mkdirs();
            javaBinary.createNewFile(); javaBinary.setExecutable(true, false); nativeDir.mkdirs();
            Manifest manifest = new Manifest();
            manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
            manifest.getMainAttributes().put(Attributes.Name.MAIN_CLASS, "example.Installer");
            try (ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(installer))) {
                zip.putNextEntry(new ZipEntry("META-INF/MANIFEST.MF")); manifest.write(zip); zip.closeEntry();
                zip.putNextEntry(new ZipEntry("install_profile.json")); zip.write("{}".getBytes(StandardCharsets.UTF_8)); zip.closeEntry();
                zip.putNextEntry(new ZipEntry("example/Installer.class"));
                zip.write(("constant-pool:" + flag).getBytes(StandardCharsets.UTF_8)); zip.closeEntry();
            }
        }

        void close() { delete(root); }
        private static void delete(File file) {
            if (file == null || !file.exists()) return;
            File[] children = file.listFiles();
            if (children != null) for (File child : children) delete(child);
            file.delete();
        }
    }
}
