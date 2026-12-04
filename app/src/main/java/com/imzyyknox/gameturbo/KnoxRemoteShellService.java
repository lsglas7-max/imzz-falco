package com.imzyyknox.gameturbo;

import android.os.RemoteException;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

/**
 * Shizuku UserService command runner. This replaces reflection into the deprecated,
 * private Shizuku.newProcess API. The caller passes an argv array, not a shell string.
 */
public final class KnoxRemoteShellService extends IKnoxRemoteShell.Stub {
    private static final int MAX_OUTPUT_BYTES = 16 * 1024;

    @Override
    public String[] execute(String[] command, long timeoutMs) throws RemoteException {
        if (command == null || command.length == 0 || command[0] == null || command[0].trim().isEmpty()) {
            return response(64, "", "Perintah kosong atau tidak valid");
        }
        if (timeoutMs < 1L || timeoutMs > 120_000L) {
            return response(64, "", "Batas waktu perintah di luar rentang aman");
        }
        for (String arg : command) {
            if (arg == null) return response(64, "", "Argumen perintah tidak boleh null");
        }

        Process process = null;
        try {
            ProcessBuilder builder = new ProcessBuilder(command);
            // app_process inherits a shell environment, but set a known Android binary path
            // so command lookup is deterministic across OEM builds.
            String oldPath = builder.environment().get("PATH");
            builder.environment().put("PATH", "/system/bin:/system/xbin:/vendor/bin:/product/bin" +
                    (oldPath == null || oldPath.isEmpty() ? "" : ":" + oldPath));
            process = builder.start();
            ByteArrayOutputStream stdout = new ByteArrayOutputStream();
            ByteArrayOutputStream stderr = new ByteArrayOutputStream();
            Thread outThread = copyAsync(process.getInputStream(), stdout, "knox-userservice-out");
            Thread errThread = copyAsync(process.getErrorStream(), stderr, "knox-userservice-err");
            boolean completed = process.waitFor(timeoutMs, TimeUnit.MILLISECONDS);
            if (!completed) {
                process.destroy();
                if (process.isAlive()) process.destroyForcibly();
            }
            outThread.join(1200L);
            errThread.join(1200L);

            String out = stdout.toString(StandardCharsets.UTF_8.name()).trim();
            String err = stderr.toString(StandardCharsets.UTF_8.name()).trim();
            if (!completed) {
                return response(124, out, append(err, "Perintah melewati batas waktu"));
            }
            return response(process.exitValue(), out, err);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            if (process != null) process.destroy();
            return response(130, "", "Perintah dihentikan");
        } catch (Throwable error) {
            if (process != null) process.destroy();
            String detail = error.getClass().getSimpleName();
            if (error.getMessage() != null && !error.getMessage().trim().isEmpty()) {
                detail += ": " + error.getMessage().trim();
            }
            return response(125, "", detail);
        }
    }

    /** Called by Shizuku when the UserService is explicitly removed. */
    @Override public void destroy() {
        System.exit(0);
    }

    private static String[] response(int code, String stdout, String stderr) {
        return new String[]{String.valueOf(code), limit(stdout), limit(stderr)};
    }

    private static String append(String first, String second) {
        if (first == null || first.isEmpty()) return second;
        return first + "\n" + second;
    }

    private static String limit(String value) {
        if (value == null) return "";
        return value.length() > MAX_OUTPUT_BYTES ? value.substring(0, MAX_OUTPUT_BYTES) : value;
    }

    private static Thread copyAsync(InputStream input, ByteArrayOutputStream output, String name) {
        Thread thread = new Thread(() -> {
            byte[] buffer = new byte[2048];
            try (InputStream stream = input) {
                int count;
                while ((count = stream.read(buffer)) != -1) {
                    synchronized (output) {
                        int remaining = MAX_OUTPUT_BYTES - output.size();
                        if (remaining > 0) output.write(buffer, 0, Math.min(remaining, count));
                    }
                }
            } catch (Exception ignored) { }
        }, name);
        thread.setDaemon(true);
        thread.start();
        return thread;
    }
}
