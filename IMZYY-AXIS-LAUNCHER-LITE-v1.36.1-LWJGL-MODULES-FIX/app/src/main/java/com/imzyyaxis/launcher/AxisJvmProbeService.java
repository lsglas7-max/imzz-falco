package com.imzyyaxis.launcher;

import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.IBinder;
import android.os.Process;

import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * Runs the exact Amethyst/Pojav embedded-JLI entry point in a disposable Android
 * process. A fresh process is required because an OpenJDK VM must not be launched
 * twice in one process and must never share ART's process with the launcher.
 */
public final class AxisJvmProbeService extends Service {
    private static final String EXTRA_RUNTIME_ID = "axis.jvm.probe.runtime_id";
    private static final String EXTRA_TOKEN = "axis.jvm.probe.token";
    private static final int MAX_LOG_BYTES = 128 * 1024;

    static File resultFile(Context context, String runtimeId, String token) throws Exception {
        File root = new File(context.getCacheDir(), "axis/jvm-probes").getCanonicalFile();
        File runtimeDirectory = new File(root, runtimeId).getCanonicalFile();
        if (!runtimeDirectory.getParentFile().equals(root)) {
            throw new SecurityException("Runtime probe result directory escapes AXIS cache.");
        }
        return new File(runtimeDirectory, token + ".json").getCanonicalFile();
    }

    static void start(Context context, String runtimeId, String token) {
        Intent intent = new Intent(context, AxisJvmProbeService.class)
                .putExtra(EXTRA_RUNTIME_ID, runtimeId)
                .putExtra(EXTRA_TOKEN, token);
        context.startService(intent);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String runtimeId = intent == null ? "" : intent.getStringExtra(EXTRA_RUNTIME_ID);
        String token = intent == null ? "" : intent.getStringExtra(EXTRA_TOKEN);
        Thread worker = new Thread(() -> runProbe(runtimeId, token, startId), "axis-jli-runtime-probe");
        worker.setDaemon(true);
        worker.start();
        return START_NOT_STICKY;
    }

    private void runProbe(String runtimeId, String token, int startId) {
        JSONObject result = new JSONObject();
        File destination = null;
        try {
            if (runtimeId == null || !runtimeId.matches("[A-Za-z0-9][A-Za-z0-9._-]{5,95}")
                    || runtimeId.contains("..") || token == null || !token.matches("[a-f0-9]{32}")) {
                throw new SecurityException("Runtime probe identifier is invalid.");
            }
            destination = resultFile(this, runtimeId, token);
            File runtimesRoot = new File(new File(getFilesDir(), "axis"), "runtimes").getCanonicalFile();
            File runtimeBase = new File(runtimesRoot, runtimeId).getCanonicalFile();
            if (!runtimeBase.isDirectory() || !runtimeBase.getParentFile().equals(runtimesRoot)) {
                throw new IllegalStateException("Paket runtime tidak ditemukan di penyimpanan AXIS.");
            }
            File metadataFile = new File(runtimeBase, "axis-runtime.json");
            JSONObject metadata = new JSONObject(readText(metadataFile, 256 * 1024));
            if (!metadata.optBoolean("bionicCompatible", false)
                    || !"/system/bin/linker64".equals(metadata.optString("bionicInterpreter", ""))) {
                throw new IllegalStateException("Runtime bukan Android/Bionic ARM64 yang telah divalidasi.");
            }
            String rootRelative = metadata.optString("root", "");
            File runtimeRoot = (rootRelative.isEmpty() ? runtimeBase : new File(runtimeBase, rootRelative)).getCanonicalFile();
            if (!runtimeRoot.equals(runtimeBase)) requireChild(runtimeRoot, runtimeBase, "Root JRE");
            String jvmRelative = metadata.optString("jvmInRoot", "");
            String jliRelative = metadata.optString("jliInRoot", "");
            if (jvmRelative.isEmpty() || jliRelative.isEmpty()
                    || !metadata.optBoolean("jliLaunchExportVerified", false)) {
                throw new IllegalStateException("Paket JRE tidak memiliki libjvm.so/libjli.so dengan simbol JLI_Launch.");
            }
            File jvmLibrary = new File(runtimeRoot, jvmRelative).getCanonicalFile();
            File jliLibrary = new File(runtimeRoot, jliRelative).getCanonicalFile();
            requireChild(jvmLibrary, runtimeRoot, "libjvm.so");
            requireChild(jliLibrary, runtimeRoot, "libjli.so");
            if (!jvmLibrary.isFile() || !jliLibrary.isFile()) {
                throw new IllegalStateException("libjvm.so atau libjli.so tidak ditemukan pada paket runtime.");
            }

            File nativeDirectory = AxisNativeLibraries.directory(this).getCanonicalFile();
            if (!nativeDirectory.isDirectory() || !new File(nativeDirectory, "libaxisengine.so").isFile()) {
                throw new IllegalStateException("libaxisengine.so tidak tersedia untuk host embedded JLI.");
            }
            JSONObject jliElf = AxisNativeEngine.inspectElf(jliLibrary.getAbsolutePath(), false);
            JSONObject jvmElf = AxisNativeEngine.inspectElf(jvmLibrary.getAbsolutePath(), true);
            if (!jliElf.optBoolean("ok", false) || !jliElf.optBoolean("jliLaunchExport", false)
                    || !jvmElf.optBoolean("ok", false) || !jvmElf.optBoolean("jniCreateJavaVmExport", false)) {
                throw new IllegalStateException("ELF/JNI export JRE berubah atau tidak valid setelah impor.");
            }

            File probeDirectory = new File(getCacheDir(), "axis/jvm-probes/" + runtimeId + "/" + token).getCanonicalFile();
            File probeRoot = new File(getCacheDir(), "axis/jvm-probes/" + runtimeId).getCanonicalFile();
            requireChild(probeDirectory, probeRoot, "JVM probe workspace");
            File workDirectory = new File(probeDirectory, "work");
            if (!workDirectory.isDirectory() && !workDirectory.mkdirs()) {
                throw new IllegalStateException("Folder kerja JVM probe tidak dapat dibuat.");
            }
            File logFile = new File(probeDirectory, "jli-version.log");
            File socketPath = new File(probeDirectory, "probe-input.sock");
            if (logFile.exists() && !logFile.delete()) throw new IllegalStateException("Log probe lama tidak dapat dibersihkan.");

            // This mirrors Amethyst/Pojav's jre_launcher.c: dlopen libjvm/libjli,
            // resolve JLI_Launch, then invoke the same launcher entry point used by Minecraft.
            // It intentionally never executes <runtime>/bin/java.
            int exitCode = AxisNativeEngine.launchEmbeddedJvm(jliLibrary.getAbsolutePath(),
                    runtimeRoot.getAbsolutePath(), workDirectory.getAbsolutePath(), nativeDirectory.getAbsolutePath(),
                    logFile.getAbsolutePath(), socketPath.getAbsolutePath(), "probe", new String[]{"-version"});
            String output = readBounded(logFile);
            boolean banner = output.toLowerCase(java.util.Locale.ROOT).contains("version")
                    || output.toLowerCase(java.util.Locale.ROOT).contains("openjdk");
            boolean verified = exitCode == 0 && banner;
            result.put("ok", verified);
            result.put("runtimeExecutionVerified", verified);
            result.put("executionMode", "ANDROID_BIONIC_EMBEDDED_JLI");
            result.put("exitCode", exitCode);
            result.put("javaMajor", metadata.optInt("javaMajor", 0));
            result.put("output", output);
            result.put("message", verified
                    ? "Embedded OpenJDK JLI berhasil memuat libjvm.so dan menjalankan java -version di proses Android terpisah."
                    : "JLI probe gagal. Periksa log JRE; executable bin/java tidak digunakan pada jalur ini.");
        } catch (Throwable error) {
            try {
                result.put("ok", false);
                result.put("runtimeExecutionVerified", false);
                result.put("executionMode", "ANDROID_BIONIC_EMBEDDED_JLI");
                result.put("error", error.getClass().getSimpleName());
                result.put("message", error.getMessage() == null ? error.toString() : error.getMessage());
            } catch (Exception ignored) { }
        } finally {
            try {
                if (destination == null && runtimeId != null && token != null
                        && runtimeId.matches("[A-Za-z0-9][A-Za-z0-9._-]{5,95}")
                        && token.matches("[a-f0-9]{32}")) destination = resultFile(this, runtimeId, token);
                if (destination != null) writeAtomic(destination, result.toString());
            } catch (Throwable ignored) { }
            stopSelf(startId);
            // JLI may only initialize one OpenJDK VM per process. Terminate this
            // disposable probe process after its fsynced result is committed.
            Process.killProcess(Process.myPid());
        }
    }

    private static void requireChild(File child, File parent, String label) throws Exception {
        File canonicalParent = parent.getCanonicalFile();
        File canonicalChild = child.getCanonicalFile();
        if (!canonicalChild.getPath().startsWith(canonicalParent.getPath() + File.separator)) {
            throw new SecurityException(label + " escapes its parent directory.");
        }
    }

    private static String readText(File file, int maximumBytes) throws Exception {
        if (!file.isFile() || file.length() <= 0 || file.length() > maximumBytes) {
            throw new IllegalStateException("Metadata JRE tidak ditemukan atau ukurannya tidak valid.");
        }
        byte[] bytes = new byte[(int) file.length()];
        try (FileInputStream input = new FileInputStream(file)) {
            int offset = 0;
            while (offset < bytes.length) {
                int read = input.read(bytes, offset, bytes.length - offset);
                if (read < 0) throw new IllegalStateException("Metadata JRE terpotong.");
                offset += read;
            }
        }
        return new String(bytes, StandardCharsets.UTF_8);
    }

    private static String readBounded(File file) {
        if (!file.isFile()) return "";
        try (FileInputStream input = new FileInputStream(file)) {
            byte[] bytes = new byte[MAX_LOG_BYTES];
            int offset = 0;
            while (offset < bytes.length) {
                int count = input.read(bytes, offset, bytes.length - offset);
                if (count < 0) break;
                if (count == 0) continue;
                offset += count;
            }
            return offset == 0 ? "" : new String(bytes, 0, offset, StandardCharsets.UTF_8);
        } catch (Exception error) {
            return "Tidak dapat membaca log embedded JLI: " + error.getMessage();
        }
    }

    private static void writeAtomic(File destination, String value) throws Exception {
        File parent = destination.getParentFile();
        if (parent == null || (!parent.isDirectory() && !parent.mkdirs())) {
            throw new IllegalStateException("Folder hasil probe JVM tidak dapat dibuat.");
        }
        File temporary = new File(parent, destination.getName() + ".part");
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        try (FileOutputStream output = new FileOutputStream(temporary)) {
            output.write(bytes);
            output.getFD().sync();
        }
        if (destination.exists() && !destination.delete()) throw new IllegalStateException("Hasil probe lama tidak dapat diganti.");
        if (!temporary.renameTo(destination)) throw new IllegalStateException("Hasil probe JVM tidak dapat disimpan secara atomik.");
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
