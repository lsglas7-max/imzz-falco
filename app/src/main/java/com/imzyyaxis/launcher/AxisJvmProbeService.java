package com.imzyyaxis.launcher;

import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Process;

import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

/** Runs the Java Core diagnostic through the same embedded JLI path used by Minecraft. */
public final class AxisJvmProbeService extends Service {
    private static final String EXTRA_REQUEST_PATH = "axis.jvm.probe.request.path";
    private static final int MAX_LOG_BYTES = 256 * 1024;
    private volatile boolean running;

    static void start(Context context, File requestFile) {
        if (context == null || requestFile == null) throw new IllegalArgumentException("JVM probe request is required.");
        Intent intent = new Intent(context.getApplicationContext(), AxisJvmProbeService.class)
                .putExtra(EXTRA_REQUEST_PATH, requestFile.getAbsolutePath());
        context.getApplicationContext().startService(intent);
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public synchronized int onStartCommand(Intent intent, int flags, int startId) {
        String requestPath = intent == null ? null : intent.getStringExtra(EXTRA_REQUEST_PATH);
        if (running) {
            writeDuplicateFailure(requestPath);
            return START_NOT_STICKY;
        }
        if (requestPath == null || requestPath.trim().isEmpty()) {
            stopSelf(startId);
            return START_NOT_STICKY;
        }
        running = true;
        Thread probe = new Thread(() -> runProbe(requestPath, startId), "axis-jli-runtime-probe");
        probe.setDaemon(false);
        probe.start();
        return START_NOT_STICKY;
    }

    private void runProbe(String requestPath, int startId) {
        File statusFile = null;
        try {
            File requestFile = new File(requestPath).getCanonicalFile();
            if (!AxisEmbeddedGameHost.isRequestPathAllowed(this, requestFile)) {
                throw new SecurityException("Lokasi request probe JLI tidak valid.");
            }
            JSONObject request = AxisEmbeddedGameHost.readRequest(requestFile);
            String sessionId = request.optString("sessionId", "");
            if (!"AXIS_EMBEDDED_GAME_V1".equals(request.optString("requestFormat", ""))
                    || !sessionId.matches("[a-f0-9]{32}")) {
                throw new SecurityException("Format atau ID sesi probe JLI tidak valid.");
            }
            statusFile = new File(requestFile.getParentFile(), "status.json").getCanonicalFile();
            if (!statusFile.getAbsolutePath().equals(request.optString("statusFile", ""))) {
                throw new SecurityException("Path status probe JLI tidak cocok dengan request.");
            }

            File runtimeRoot = new File(request.getString("runtimeRoot")).getCanonicalFile();
            File jliPath = new File(request.getString("jliPath")).getCanonicalFile();
            File runtimeParent = new File(getFilesDir(), "axis/runtimes").getCanonicalFile();
            File nativeDir = new File(getApplicationInfo().nativeLibraryDir).getCanonicalFile();
            File requestedNativeDir = new File(request.getString("nativeLibraryDir")).getCanonicalFile();
            File workDir = new File(request.getString("workDir")).getCanonicalFile();
            File probeRoot = new File(getCacheDir(), "axis/jvm-probes").getCanonicalFile();
            File logFile = new File(request.getString("logFile")).getCanonicalFile();
            String inputSocket = request.optString("inputSocket", "");
            String renderer = request.optString("renderer", "");
            File rendererLibrary = "mobileglues".equals(renderer)
                    ? new File(nativeDir, "libmobileglues.so")
                    : "gl4es".equals(renderer) ? new File(nativeDir, "libGL.so") : null;
            String[] arguments = AxisEmbeddedGameHost.readArguments(request);

            if (!isChild(runtimeRoot, runtimeParent) || !runtimeRoot.isDirectory()
                    || !isChild(jliPath, runtimeRoot) || !jliPath.isFile() || !jliPath.canRead()) {
                throw new SecurityException("Root JRE atau libjli.so tidak berada di paket runtime AXIS yang valid.");
            }
            if (!nativeDir.equals(requestedNativeDir) || !new File(nativeDir, "libaxisengine.so").isFile()) {
                throw new SecurityException("Native AXIS engine tidak cocok dengan direktori aplikasi.");
            }
            if (!isChild(workDir, probeRoot) || (!workDir.isDirectory() && !workDir.mkdirs())
                    || !isChild(logFile, probeRoot) || !isChild(logFile.getParentFile(), probeRoot)) {
                throw new SecurityException("Folder kerja atau log probe berada di luar cache AXIS.");
            }
            if (rendererLibrary == null || !rendererLibrary.isFile()) {
                throw new IllegalStateException("Renderer native AXIS tidak tersedia untuk proses probe JLI.");
            }
            if (inputSocket.isEmpty() || !new File(inputSocket).isAbsolute() || inputSocket.length() >= 4096) {
                throw new IllegalArgumentException("Path input probe JLI tidak valid.");
            }
            if (arguments.length != 1 || !"-version".equals(arguments[0])) {
                throw new SecurityException("Probe JLI hanya diizinkan menjalankan argumen -version.");
            }
            File logParent = logFile.getParentFile();
            if (logParent == null || (!logParent.isDirectory() && !logParent.mkdirs())) {
                throw new IllegalStateException("Folder log probe JVM tidak dapat dibuat.");
            }
            if (logFile.exists() && !logFile.delete()) {
                throw new IllegalStateException("Log probe JVM lama tidak dapat dibersihkan.");
            }
            if (!AxisNativeEngine.isLoaded()) throw new IllegalStateException("libaxisengine.so tidak termuat di proses probe.");

            int exitCode = AxisNativeEngine.launchEmbeddedJvm(jliPath.getAbsolutePath(), runtimeRoot.getAbsolutePath(),
                    workDir.getAbsolutePath(), nativeDir.getAbsolutePath(), logFile.getAbsolutePath(),
                    inputSocket, renderer, arguments);
            String output = readBounded(logFile);
            String lower = output.toLowerCase(java.util.Locale.ROOT);
            boolean verified = exitCode == 0
                    && (lower.contains("openjdk version") || lower.contains("java version"));
            AxisEmbeddedGameHost.writeStatus(statusFile, new JSONObject()
                    .put("ok", verified).put("stage", verified ? "finished" : "failed")
                    .put("pid", Process.myPid()).put("exitCode", exitCode)
                    .put("runtimeExecutionVerified", verified)
                    .put("message", verified
                            ? "Embedded JLI berhasil menjalankan java -version pada proses probe terpisah."
                            : "Embedded JLI gagal menjalankan java -version (exitCode " + exitCode + "). Periksa output log runtime."));
        } catch (Throwable error) {
            if (statusFile == null) {
                try {
                    File requestFile = new File(requestPath).getCanonicalFile();
                    if (AxisEmbeddedGameHost.isRequestPathAllowed(this, requestFile)) {
                        statusFile = new File(requestFile.getParentFile(), "status.json");
                    }
                } catch (Exception ignored) { }
            }
            writeFailureStatus(statusFile, error.getClass().getSimpleName() + ": "
                    + String.valueOf(error.getMessage()));
        } finally {
            stopSelf(startId);
            new Handler(Looper.getMainLooper()).postDelayed(
                    () -> Process.killProcess(Process.myPid()), 350L);
        }
    }

    private void writeDuplicateFailure(String requestPath) {
        if (requestPath == null || requestPath.trim().isEmpty()) return;
        try {
            File requestFile = new File(requestPath).getCanonicalFile();
            if (AxisEmbeddedGameHost.isRequestPathAllowed(this, requestFile)) {
                writeFailureStatus(new File(requestFile.getParentFile(), "status.json"),
                        "Tes JVM lain masih berjalan. Tunggu hasil tes sebelumnya.");
            }
        } catch (Exception ignored) { }
    }

    private void writeFailureStatus(File statusFile, String message) {
        if (statusFile == null) return;
        try {
            AxisEmbeddedGameHost.writeStatus(statusFile, new JSONObject()
                    .put("ok", false).put("stage", "failed").put("pid", Process.myPid())
                    .put("exitCode", -1).put("runtimeExecutionVerified", false)
                    .put("message", message));
        } catch (Exception ignored) { }
    }

    private static boolean isChild(File child, File parent) throws Exception {
        String childPath = child.getCanonicalPath();
        String parentPath = parent.getCanonicalPath();
        return childPath.startsWith(parentPath + File.separator);
    }

    private static String readBounded(File file) {
        if (file == null || !file.isFile()) return "";
        try (FileInputStream input = new FileInputStream(file);
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int remaining = MAX_LOG_BYTES;
            while (remaining > 0) {
                int read = input.read(buffer, 0, Math.min(buffer.length, remaining));
                if (read < 0) break;
                output.write(buffer, 0, read);
                remaining -= read;
            }
            return output.toString(StandardCharsets.UTF_8.name());
        } catch (Exception ignored) {
            return "";
        }
    }
}
