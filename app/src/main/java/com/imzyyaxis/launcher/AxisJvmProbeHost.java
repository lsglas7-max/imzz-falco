package com.imzyyaxis.launcher;

import android.content.Context;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.nio.charset.StandardCharsets;

/** Validates and tests an installed Android/Bionic JRE through AXIS embedded JLI. */
final class AxisJvmProbeHost {
    private static final int MAX_LOG_BYTES = 256 * 1024;
    private final Context context;

    AxisJvmProbeHost(Context context) {
        if (context == null) throw new IllegalArgumentException("AXIS context is required.");
        this.context = context.getApplicationContext();
    }

    JSONObject probeRuntime(File runtimeRoot, File nativeLibraryDir, File workDir, File logFile) {
        try {
            if (runtimeRoot == null || nativeLibraryDir == null || workDir == null || logFile == null) {
                return failure("jvm_probe_paths_missing", "Folder runtime, native library, kerja dan log wajib tersedia.");
            }
            File root = runtimeRoot.getCanonicalFile();
            File javaBinary = new File(root, "bin/java").getCanonicalFile();
            if (!javaBinary.isFile() || !javaBinary.canRead()
                    || !isCanonicalChild(javaBinary, root)) {
                return failure("runtime_java_missing", "bin/java tidak ditemukan atau tidak dapat dibaca di root runtime.");
            }
            File jliLibrary = findNamedFile(root, "libjli.so", 10);
            if (jliLibrary == null || !jliLibrary.isFile() || !jliLibrary.canRead()
                    || !isCanonicalChild(jliLibrary.getCanonicalFile(), root)) {
                return failure("runtime_jli_missing", "libjli.so tidak ditemukan atau tidak dapat dibaca di root runtime.");
            }
            File nativeDir = nativeLibraryDir.getCanonicalFile();
            if (!nativeDir.isDirectory() || !new File(nativeDir, "libaxisengine.so").isFile()) {
                return failure("native_engine_library_missing", "libaxisengine.so tidak ditemukan di nativeLibraryDir aplikasi.");
            }
            String renderer = new File(nativeDir, "libmobileglues.so").isFile() ? "mobileglues"
                    : new File(nativeDir, "libGL.so").isFile() ? "gl4es" : "";
            if (renderer.isEmpty()) {
                return failure("runtime_probe_renderer_missing", "Library renderer ARM64 AXIS tidak tersedia untuk proses probe JLI.");
            }
            if (!workDir.isDirectory() && !workDir.mkdirs()) {
                return failure("runtime_workdir_failed", "Folder kerja JVM tidak dapat dibuat.");
            }
            File logParent = logFile.getParentFile();
            if (logParent != null && !logParent.isDirectory() && !logParent.mkdirs()) {
                return failure("runtime_logdir_failed", "Folder log JVM tidak dapat dibuat.");
            }
            if (logFile.exists() && !logFile.delete()) {
                return failure("runtime_log_reset_failed", "Log JVM lama tidak dapat dibersihkan.");
            }

            File socketFile = new File(workDir, "axis-jvm-probe.sock").getCanonicalFile();
            JSONObject request = new JSONObject();
            request.put("runtimeRoot", root.getAbsolutePath());
            request.put("jliPath", jliLibrary.getCanonicalPath());
            request.put("workDir", workDir.getCanonicalPath());
            request.put("nativeLibraryDir", nativeDir.getAbsolutePath());
            request.put("logFile", logFile.getCanonicalPath());
            request.put("inputSocket", socketFile.getAbsolutePath());
            request.put("renderer", renderer);
            request.put("arguments", new org.json.JSONArray().put("-version"));

            AxisEmbeddedGameHost.SessionFiles session = AxisEmbeddedGameHost.writeRequest(context, request);
            AxisJvmProbeService.start(context, session.request);
            long deadline = System.currentTimeMillis() + 45_000L;
            JSONObject status = new JSONObject();
            while (System.currentTimeMillis() < deadline) {
                status = AxisEmbeddedGameHost.readStatus(session.status);
                String stage = status.optString("stage", "");
                if ("finished".equals(stage) || "failed".equals(stage)) break;
                Thread.sleep(150L);
            }
            String stage = status.optString("stage", "");
            if (!"finished".equals(stage) && !"failed".equals(stage)) {
                return failure("jvm_probe_timeout", "Probe embedded JLI melewati batas 45 detik. Periksa log runtime.");
            }
            String output = readBounded(logFile);
            int exitCode = status.optInt("exitCode", -1);
            String normalizedOutput = output.toLowerCase(java.util.Locale.ROOT);
            boolean verified = status.optBoolean("ok", false) && exitCode == 0
                    && (normalizedOutput.contains("openjdk version") || normalizedOutput.contains("java version"));
            JSONObject result = new JSONObject();
            result.put("ok", verified);
            result.put("runtimeExecutionVerified", verified);
            result.put("processId", status.optInt("pid", -1));
            result.put("exitCode", exitCode);
            result.put("output", output);
            result.put("executionMode", "ANDROID_JLI_EMBEDDED_PROBE_PROCESS");
            result.put("message", verified
                    ? "JVM Android/Bionic berhasil menjalankan java -version melalui embedded JLI pada proses probe terpisah."
                    : status.optString("message", "Embedded JLI tidak menghasilkan banner versi Java. Periksa log runtime."));
            return result;
        } catch (Exception exception) {
            return failure("jvm_probe_exception", exception.getClass().getSimpleName() + ": " + exception.getMessage());
        }
    }

    private static File findNamedFile(File root, String name, int maxDepth) {
        if (root == null || maxDepth < 0) return null;
        File[] entries = root.listFiles();
        if (entries == null) return null;
        for (File entry : entries) {
            if (entry.isFile() && name.equals(entry.getName())) return entry;
        }
        for (File entry : entries) {
            if (entry.isDirectory() && !java.nio.file.Files.isSymbolicLink(entry.toPath())) {
                File found = findNamedFile(entry, name, maxDepth - 1);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static boolean isCanonicalChild(File child, File parent) throws java.io.IOException {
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
            return "Tidak dapat membaca log proses JVM.";
        }
    }

    private static JSONObject failure(String code, String message) {
        try {
            return new JSONObject().put("ok", false).put("runtimeExecutionVerified", false)
                    .put("error", code).put("message", message);
        } catch (JSONException ignored) {
            return new JSONObject();
        }
    }
}
