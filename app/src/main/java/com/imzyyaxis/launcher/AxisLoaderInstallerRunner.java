package com.imzyyaxis.launcher;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.jar.Attributes;
import java.util.jar.Manifest;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Runs official Forge/NeoForge client installers inside the isolated Android/Bionic child JVM. */
final class AxisLoaderInstallerRunner {
    static final long DEFAULT_TIMEOUT_MS = 15L * 60L * 1000L;
    private static final int MAX_CLASS_BYTES = 16 * 1024 * 1024;

    interface ProcessHost {
        int spawn(String linker, String javaBinary, String runtimeHome,
                String workingDirectory, String nativeLibraryPath, String logPath,
                String inputSocketPath, String[] arguments);
        int waitFor(int processId);
        boolean signal(int processId, boolean force);
    }

    static final class InstallerInfo {
        final String mainClass;
        final String clientArgument;

        InstallerInfo(String mainClass, String clientArgument) {
            this.mainClass = mainClass;
            this.clientArgument = clientArgument;
        }
    }

    private AxisLoaderInstallerRunner() { }

    static InstallerInfo inspectInstaller(File installerJar, String loader) throws IOException {
        if (installerJar == null || !installerJar.isFile() || installerJar.length() < 22L) {
            throw new IOException("Installer " + loader + " tidak ditemukan atau kosong.");
        }
        String cleanLoader = normalizeLoader(loader);
        try (ZipFile zip = new ZipFile(installerJar)) {
            ZipEntry manifestEntry = zip.getEntry("META-INF/MANIFEST.MF");
            if (manifestEntry == null) throw new IOException("Installer tidak memiliki manifest JAR.");
            Manifest manifest;
            try (InputStream input = zip.getInputStream(manifestEntry)) {
                manifest = new Manifest(input);
            }
            Attributes attributes = manifest.getMainAttributes();
            String mainClass = attributes.getValue(Attributes.Name.MAIN_CLASS);
            if (mainClass == null || !mainClass.matches("[A-Za-z_$][A-Za-z0-9_$.]*")) {
                throw new IOException("Installer tidak memiliki Main-Class Java yang valid.");
            }
            if (zip.getEntry("install_profile.json") == null && zip.getEntry("META-INF/INSTALLER.JSON") == null) {
                throw new IOException("Installer tidak memiliki install profile yang dikenal.");
            }
            String entryName = mainClass.replace('.', '/') + ".class";
            ZipEntry mainEntry = zip.getEntry(entryName);
            if (mainEntry == null || mainEntry.getSize() > MAX_CLASS_BYTES) {
                throw new IOException("Entry point installer tidak ditemukan atau terlalu besar.");
            }
            byte[] classBytes;
            try (InputStream input = zip.getInputStream(mainEntry)) {
                classBytes = readBounded(input, MAX_CLASS_BYTES);
            }
            // The flag is inspected in the exact downloaded installer build. Legacy Forge builds
            // without a client CLI are rejected rather than accidentally opening the Swing UI.
            String clientArgument = containsAscii(classBytes, "installClient") ? "--installClient"
                    : containsAscii(classBytes, "install-client") ? "--install-client" : "";
            if (clientArgument.isEmpty()) {
                throw new IOException("Build " + cleanLoader + " ini tidak menyediakan opsi CLI install client. Versi installer lama tidak dapat dipasang headless dengan aman.");
            }
            return new InstallerInfo(mainClass, clientArgument);
        }
    }

    static String[] buildArguments(File installerJar, String loader, File gameDir,
            File userHome, File tempDir) throws IOException {
        InstallerInfo info = inspectInstaller(installerJar, loader);
        File installer = requireCanonicalFile(installerJar, "installer");
        File game = requireCanonicalDirectory(gameDir, "direktori .minecraft");
        File home = requireCanonicalDirectory(userHome, "direktori home");
        File temp = requireCanonicalDirectory(tempDir, "direktori temporary");
        List<String> args = new ArrayList<>();
        args.add("-Djava.awt.headless=true");
        args.add("-Djava.net.preferIPv4Stack=true");
        args.add("-Duser.home=" + home.getAbsolutePath());
        args.add("-Djava.io.tmpdir=" + temp.getAbsolutePath());
        args.add("-jar");
        args.add(installer.getAbsolutePath());
        args.add(info.clientArgument);
        args.add(game.getAbsolutePath());
        return args.toArray(new String[0]);
    }

    static int run(File installerJar, String loader, File javaBinary, File runtimeHome,
            File gameDir, File nativeLibraryPath, File logFile, File userHome, File tempDir,
            ProcessHost host, long timeoutMs) throws Exception {
        if (host == null) throw new IllegalArgumentException("Native process host wajib tersedia.");
        if (timeoutMs < 1000L || timeoutMs > 60L * 60L * 1000L) {
            throw new IllegalArgumentException("Batas waktu installer tidak valid.");
        }
        String[] arguments = buildArguments(installerJar, loader, gameDir, userHome, tempDir);
        File java = requireCanonicalFile(javaBinary, "bin/java");
        File home = requireCanonicalDirectory(runtimeHome, "runtime home");
        if (!java.getPath().startsWith(home.getPath() + File.separator)) {
            throw new SecurityException("bin/java installer keluar dari root runtime yang dipilih.");
        }
        if (!java.canExecute() && !java.setExecutable(true, false)) {
            throw new IOException("bin/java runtime installer tidak dapat dieksekusi.");
        }
        if (!java.canExecute()) throw new IOException("bin/java runtime installer tidak memiliki izin eksekusi.");
        File work = requireCanonicalDirectory(gameDir, "direktori .minecraft");
        File nativeRoot = requireCanonicalDirectory(nativeLibraryPath, "nativeLibraryDir");
        File output = canonicalOutputFile(logFile);
        File parent = output.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
            throw new IOException("Folder log installer tidak dapat dibuat.");
        }
        if (output.exists() && !output.delete()) throw new IOException("Log installer lama tidak dapat dibersihkan.");

        int processId = host.spawn("/system/bin/linker64", java.getAbsolutePath(), home.getAbsolutePath(),
                work.getAbsolutePath(), nativeRoot.getAbsolutePath(), output.getAbsolutePath(), "", arguments);
        if (processId <= 0) {
            throw new IOException("Android/Bionic gagal membuat proses installer. Kode native: " + processId);
        }

        CountDownLatch completed = new CountDownLatch(1);
        AtomicInteger exitCode = new AtomicInteger(Integer.MIN_VALUE);
        Thread waiter = new Thread(() -> {
            try { exitCode.set(host.waitFor(processId)); }
            finally { completed.countDown(); }
        }, "axis-" + normalizeLoader(loader) + "-installer-wait");
        waiter.setDaemon(true);
        waiter.start();
        boolean finished;
        try {
            finished = completed.await(timeoutMs, TimeUnit.MILLISECONDS);
        } catch (InterruptedException interrupted) {
            host.signal(processId, true);
            Thread.currentThread().interrupt();
            throw interrupted;
        }
        if (!finished) {
            host.signal(processId, false);
            if (!completed.await(8L, TimeUnit.SECONDS)) {
                host.signal(processId, true);
                if (!completed.await(8L, TimeUnit.SECONDS)) {
                    throw new IOException("Installer melewati batas waktu dan proses Bionic tidak berhenti setelah SIGKILL.");
                }
            }
            throw new IOException("Installer " + normalizeLoader(loader) + " melewati batas waktu "
                    + TimeUnit.MILLISECONDS.toMinutes(timeoutMs) + " menit. Periksa log: " + output.getAbsolutePath());
        }
        int code = exitCode.get();
        if (code == Integer.MIN_VALUE) throw new IOException("Proses installer berakhir tanpa exit code.");
        if (code != 0) throw new IOException("Installer " + normalizeLoader(loader) + " gagal dengan exit code "
                + code + ". Periksa log: " + output.getAbsolutePath());
        return code;
    }

    private static File requireCanonicalFile(File file, String label) throws IOException {
        if (file == null) throw new IOException(label + " tidak tersedia.");
        File canonical = file.getCanonicalFile();
        if (!canonical.isFile() || !canonical.canRead()) throw new IOException(label + " tidak dapat dibaca.");
        return canonical;
    }

    private static File requireCanonicalDirectory(File file, String label) throws IOException {
        if (file == null) throw new IOException(label + " tidak tersedia.");
        File canonical = file.getCanonicalFile();
        if (!canonical.isDirectory() && !canonical.mkdirs()) throw new IOException(label + " tidak dapat dibuat.");
        if (!canonical.isDirectory() || !canonical.canRead() || !canonical.canWrite()) {
            throw new IOException(label + " tidak dapat dibaca/ditulis.");
        }
        return canonical;
    }

    private static File canonicalOutputFile(File file) throws IOException {
        if (file == null) throw new IOException("Log installer tidak ditentukan.");
        return file.getCanonicalFile();
    }

    private static String normalizeLoader(String loader) {
        String value = loader == null ? "" : loader.trim().toLowerCase(java.util.Locale.ROOT);
        if (!"forge".equals(value) && !"neoforge".equals(value)) {
            throw new IllegalArgumentException("Loader installer harus Forge atau NeoForge.");
        }
        return value;
    }

    private static byte[] readBounded(InputStream input, int limit) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int count;
        while ((count = input.read(buffer)) != -1) {
            if (output.size() + count > limit) throw new IOException("Entry installer melewati batas ukuran.");
            output.write(buffer, 0, count);
        }
        return output.toByteArray();
    }

    private static boolean containsAscii(byte[] bytes, String value) {
        byte[] needle = value.getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        outer: for (int i = 0; i <= bytes.length - needle.length; i++) {
            for (int j = 0; j < needle.length; j++) if (bytes[i + j] != needle[j]) continue outer;
            return true;
        }
        return false;
    }
}
