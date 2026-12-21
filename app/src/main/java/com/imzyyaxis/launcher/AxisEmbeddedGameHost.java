package com.imzyyaxis.launcher;

import android.content.Context;
import android.content.Intent;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/** Cross-process request/status channel for the Android Activity which owns the game Surface and JLI VM. */
final class AxisEmbeddedGameHost {
    private static final long POLL_INTERVAL_MS = 350L;

    static final class SessionFiles {
        final String id;
        final File request;
        final File status;
        final File directory;

        SessionFiles(String id, File directory) {
            this.id = id;
            this.directory = directory;
            this.request = new File(directory, "launch.json");
            this.status = new File(directory, "status.json");
        }
    }

    private AxisEmbeddedGameHost() { }

    static SessionFiles createSession(Context context) throws Exception {
        if (context == null) throw new IllegalArgumentException("Android context is required for a game session.");
        File root = new File(context.getFilesDir(), "axis-embedded-game").getCanonicalFile();
        if (!root.isDirectory() && !root.mkdirs()) throw new IllegalStateException("AXIS embedded game folder cannot be created.");
        String id = UUID.randomUUID().toString().replace("-", "");
        File directory = new File(root, id).getCanonicalFile();
        if (!directory.getParentFile().equals(root) || !directory.mkdirs()) {
            throw new IllegalStateException("AXIS embedded game session directory cannot be created.");
        }
        return new SessionFiles(id, directory);
    }

    static SessionFiles writeRequest(Context context, JSONObject request) throws Exception {
        return writeRequest(createSession(context), request);
    }

    static SessionFiles writeRequest(SessionFiles files, JSONObject request) throws Exception {
        if (files == null || request == null) throw new IllegalArgumentException("Embedded game session/request is missing.");
        File root = files.directory.getParentFile().getCanonicalFile();
        File directory = files.directory.getCanonicalFile();
        if (!directory.getParentFile().equals(root) || !directory.isDirectory()
                || !files.request.getCanonicalFile().getParentFile().equals(directory)
                || !files.status.getCanonicalFile().getParentFile().equals(directory)) {
            throw new SecurityException("AXIS embedded game session escaped its private directory.");
        }
        request.put("sessionId", files.id);
        request.put("requestFormat", "AXIS_EMBEDDED_GAME_V1");
        request.put("statusFile", files.status.getAbsolutePath());
        String requestJson = request.toString();
        if (requestJson.length() > 1024 * 1024) throw new IllegalArgumentException("Launch request AXIS melebihi batas 1 MiB.");
        writeAtomic(files.request, requestJson);
        return files;
    }

    static void start(Context context, SessionFiles files) {
        Intent intent = new Intent(context, AxisGameSurfaceActivity.class)
                .putExtra(AxisGameSurfaceActivity.EXTRA_GAME_MODE, true)
                .putExtra(AxisGameSurfaceActivity.EXTRA_LAUNCH_REQUEST, files.request.getAbsolutePath())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        context.startActivity(intent);
    }

    static JSONObject awaitStage(File statusFile, long timeoutMs) throws Exception {
        final long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            JSONObject status = readStatus(statusFile);
            String stage = status.optString("stage", "");
            if ("minecraft-main-invoked".equals(stage) || "failed".equals(stage) || "finished".equals(stage)) return status;
            Thread.sleep(POLL_INTERVAL_MS);
        }
        throw new IllegalStateException("AXIS Game Surface tidak siap dalam batas waktu. Periksa izin/native GLFW dan log game.");
    }

    static JSONObject awaitExit(File statusFile, int processId, long timeoutMs) throws Exception {
        final long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            JSONObject status = readStatus(statusFile);
            String stage = status.optString("stage", "");
            if ("finished".equals(stage) || "failed".equals(stage)) return status;
            if (processId > 0 && !new File("/proc/" + processId).exists()) {
                return new JSONObject().put("ok", false).put("stage", "failed")
                        .put("exitCode", -90).put("message", "Proses game Android berhenti sebelum menulis hasil JLI.");
            }
            Thread.sleep(POLL_INTERVAL_MS);
        }
        return new JSONObject().put("ok", false).put("stage", "failed")
                .put("exitCode", -91).put("message", "Batas waktu sesi game AXIS tercapai.");
    }

    static JSONObject readStatus(File statusFile) {
        return readJson(statusFile, 64 * 1024);
    }

    static JSONObject readRequest(File requestFile) {
        return readJson(requestFile, 1024 * 1024);
    }

    private static JSONObject readJson(File file, int maximumBytes) {
        if (file == null || !file.isFile() || file.length() > maximumBytes) return new JSONObject();
        try {
            byte[] bytes = new byte[(int) file.length()];
            try (java.io.FileInputStream input = new java.io.FileInputStream(file)) {
                int offset = 0;
                while (offset < bytes.length) {
                    int read = input.read(bytes, offset, bytes.length - offset);
                    if (read < 0) break;
                    offset += read;
                }
            }
            return new JSONObject(new String(bytes, StandardCharsets.UTF_8));
        } catch (Exception ignored) {
            return new JSONObject();
        }
    }

    static JSONObject arguments(String[] values) throws Exception {
        JSONArray array = new JSONArray();
        if (values == null || values.length > 1024) throw new IllegalArgumentException("Embedded JVM argument list is invalid.");
        for (String value : values) {
            if (value == null || value.length() > 32768 || value.indexOf('\0') >= 0) {
                throw new IllegalArgumentException("Embedded JVM argument is invalid or too long.");
            }
            array.put(value);
        }
        return new JSONObject().put("arguments", array);
    }

    static String[] readArguments(JSONObject request) throws Exception {
        JSONArray values = request.getJSONArray("arguments");
        if (values.length() > 1024) throw new IllegalArgumentException("Embedded JVM argument list is too large.");
        String[] result = new String[values.length()];
        for (int i = 0; i < values.length(); i++) result[i] = values.getString(i);
        return result;
    }

    static void writeStatus(File statusFile, JSONObject status) {
        if (statusFile == null || status == null) return;
        try {
            status.put("updatedAt", System.currentTimeMillis());
            writeAtomic(statusFile, status.toString());
        } catch (Exception ignored) { }
    }

    static boolean isRequestPathAllowed(Context context, File requestFile) {
        try {
            File root = new File(context.getFilesDir(), "axis-embedded-game").getCanonicalFile();
            File request = requestFile.getCanonicalFile();
            return request.getPath().startsWith(root.getPath() + File.separator)
                    && request.isFile() && request.length() > 0 && request.length() <= 1024 * 1024;
        } catch (Exception ignored) {
            return false;
        }
    }

    private static void writeAtomic(File destination, String value) throws Exception {
        File parent = destination.getParentFile();
        if (parent == null || (!parent.isDirectory() && !parent.mkdirs())) {
            throw new IllegalStateException("AXIS launch metadata folder cannot be created.");
        }
        File temporary = new File(parent, destination.getName() + ".part");
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        try (FileOutputStream output = new FileOutputStream(temporary)) {
            output.write(bytes);
            output.getFD().sync();
        }
        if (destination.exists() && !destination.delete()) throw new IllegalStateException("Previous AXIS game status cannot be replaced.");
        if (!temporary.renameTo(destination)) throw new IllegalStateException("AXIS game status cannot be committed atomically.");
    }
}
