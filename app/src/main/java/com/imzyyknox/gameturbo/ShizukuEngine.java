package com.imzyyknox.gameturbo;

import android.content.pm.PackageManager;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

import rikka.shizuku.Shizuku;

/** Shizuku bridge for Android Game Mode. Commands are fixed and package names are validated. */
final class ShizukuEngine {
    static final int REQUEST_CODE = 8312;

    private ShizukuEngine() { }

    static boolean isRunning() {
        try { return Shizuku.pingBinder() && !Shizuku.isPreV11(); }
        catch (Throwable ignored) { return false; }
    }

    static boolean hasPermission() {
        try { return isRunning() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED; }
        catch (Throwable ignored) { return false; }
    }

    static int uid() {
        try { return hasPermission() ? Shizuku.getUid() : -1; }
        catch (Throwable ignored) { return -1; }
    }

    static String validatePackage(String packageName) {
        if (packageName == null || !packageName.matches("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+")) {
            throw new IllegalArgumentException("Paket game tidak valid");
        }
        return packageName;
    }

    static Result runGameMode(String mode, String packageName) throws Exception {
        if (!("performance".equals(mode) || "battery".equals(mode) || "standard".equals(mode))) {
            throw new IllegalArgumentException("Mode tidak dikenal");
        }
        String pkg = validatePackage(packageName);
        return execute(new String[]{"cmd", "game", "mode", mode, pkg}, 9000);
    }

    static Result checkGameModes(String packageName) throws Exception {
        String pkg = validatePackage(packageName);
        return execute(new String[]{"cmd", "game", "list-modes", pkg}, 9000);
    }

    /** Set GameManager custom rendering intervention. Values are constrained to AOSP-supported options. */
    static Result setGameRendering(String packageName, String downscale, int fps) throws Exception {
        String pkg = validatePackage(packageName);
        if (!("disable".equals(downscale) || "0.9".equals(downscale) || "0.85".equals(downscale)
                || "0.8".equals(downscale) || "0.75".equals(downscale) || "0.7".equals(downscale)
                || "0.65".equals(downscale) || "0.6".equals(downscale) || "0.5".equals(downscale))) {
            throw new IllegalArgumentException("Resolusi render tidak valid");
        }
        if (!(fps == 0 || fps == 30 || fps == 45 || fps == 60 || fps == 90 || fps == 120)) {
            throw new IllegalArgumentException("FPS override tidak valid");
        }
        // Current GameManagerShellCommand accepts `set [intervention configs] PACKAGE`.
        // `--mode 4` is not part of the current custom-intervention syntax.
        return execute(new String[]{"cmd", "game", "set", "--downscale", downscale,
                "--fps", String.valueOf(fps), pkg}, 10000);
    }

    static Result resetGameRendering(String packageName) throws Exception {
        String pkg = validatePackage(packageName);
        return execute(new String[]{"cmd", "game", "reset", pkg}, 10000);
    }

    /**
     * FPS is read from the selected app's HWUI frame stats first, then from its
     * SurfaceFlinger layer. Display refresh rate is never substituted for game FPS.
     */
    static int queryGameFps(String packageName) throws Exception {
        String pkg = validatePackage(packageName);
        Result result = execute(new String[]{"dumpsys", "gfxinfo", pkg, "framestats"}, 7000);
        int fps = parseGfxInfoFps(result);
        if (fps > 0) return fps;
        return querySurfaceFlingerFps(pkg);
    }

    private static int parseGfxInfoFps(Result result) {
        if (result == null || !result.isSuccess() || result.stdout.isEmpty()) return -1;
        String[] lines = result.stdout.split("\\r?\\n");
        int completedColumn = -1;
        java.util.ArrayList<Long> completed = new java.util.ArrayList<>();
        for (String line : lines) {
            if (line.startsWith("Flags,") || line.contains("FrameCompleted")) {
                String[] headers = line.split(",");
                for (int i = 0; i < headers.length; i++) {
                    if ("FrameCompleted".equals(headers[i].trim())) { completedColumn = i; break; }
                }
                continue;
            }
            if (completedColumn < 0 || line.isEmpty() || !Character.isDigit(line.charAt(0))) continue;
            String[] values = line.split(",");
            if (completedColumn >= values.length) continue;
            try {
                long timestamp = Long.parseLong(values[completedColumn].trim());
                if (timestamp > 0L) completed.add(timestamp);
            } catch (NumberFormatException ignored) { }
        }
        return calculateFps(completed);
    }

    private static int querySurfaceFlingerFps(String packageName) throws Exception {
        Result listed = execute(new String[]{"dumpsys", "SurfaceFlinger", "--list"}, 8000);
        if (!listed.isSuccess() || listed.stdout.isEmpty()) return -1;
        String chosen = null;
        String[] layers = listed.stdout.split("\\r?\\n");
        for (String layer : layers) {
            if (!layer.contains(packageName)) continue;
            if (chosen == null || layer.contains("SurfaceView") || layer.contains("BLAST")) chosen = layer.trim();
            if (chosen != null && (chosen.contains("SurfaceView") || chosen.contains("BLAST"))) break;
        }
        if (chosen == null || chosen.isEmpty()) return -1;
        Result latency = execute(new String[]{"dumpsys", "SurfaceFlinger", "--latency", chosen}, 8000);
        if (!latency.isSuccess() || latency.stdout.isEmpty()) return -1;
        java.util.ArrayList<Long> timestamps = new java.util.ArrayList<>();
        String[] rows = latency.stdout.split("\\r?\\n");
        for (int i = 1; i < rows.length; i++) {
            String row = rows[i].trim();
            if (row.isEmpty()) continue;
            String[] values = row.split("\\s+");
            if (values.length < 2) continue;
            // SurfaceFlinger latency columns: desired, actual-present, frame-ready (ns).
            try {
                long actualPresent = Long.parseLong(values[1]);
                if (actualPresent > 0L && actualPresent != Long.MAX_VALUE
                        && (timestamps.isEmpty() || actualPresent > timestamps.get(timestamps.size() - 1))) {
                    timestamps.add(actualPresent);
                }
            } catch (NumberFormatException ignored) { }
        }
        return calculateFps(timestamps);
    }

    private static int calculateFps(java.util.ArrayList<Long> timestamps) {
        if (timestamps == null || timestamps.size() < 5) return -1;
        int startIndex = Math.max(0, timestamps.size() - 61);
        long first = timestamps.get(startIndex);
        long last = timestamps.get(timestamps.size() - 1);
        long elapsed = last - first;
        if (elapsed <= 0L) return -1;
        int frames = timestamps.size() - startIndex - 1;
        int fps = Math.round(frames * 1_000_000_000f / elapsed);
        return fps >= 1 && fps <= 240 ? fps : -1;
    }

    /** Aggregate CPU usage fallback for builds that restrict app reads of /proc/stat. */
    static int querySystemCpuPercent() throws Exception {
        Result result = execute(new String[]{"dumpsys", "cpuinfo"}, 7000);
        if (!result.isSuccess() || result.stdout.isEmpty()) return -1;
        java.util.regex.Matcher total = java.util.regex.Pattern.compile(
                "(?im)^\\s*TOTAL:\\s*([0-9]+(?:\\.[0-9]+)?)%\\s*user\\s*\\+\\s*([0-9]+(?:\\.[0-9]+)?)%\\s*kernel").matcher(result.stdout);
        if (total.find()) {
            float value = Float.parseFloat(total.group(1)) + Float.parseFloat(total.group(2));
            return Math.max(0, Math.min(100, Math.round(value)));
        }
        return -1;
    }

    /** Read known GPU utilization nodes through Shizuku shell UID. */
    static int queryGpuPercent() throws Exception {
        String script = "for f in "
                + "/sys/class/kgsl/kgsl-3d0/gpu_busy_percentage "
                + "/sys/class/misc/mali0/device/utilization "
                + "/sys/class/misc/mali0/device/utilisation "
                + "/sys/kernel/ged/hal/gpu_utilization "
                + "/sys/kernel/ged/hal/gpu_loading "
                + "/sys/devices/platform/13000000.mali/utilization "
                + "/sys/devices/platform/soc/13000000.mali/utilization "
                + "/sys/devices/platform/soc/13000000.mali/devfreq/13000000.mali/utilisation; do "
                + "[ -r \"$f\" ] || continue; v=$(cat \"$f\" 2>/dev/null); "
                + "case \"$v\" in *[0-9]*) echo \"GPUUTIL:$v\"; exit 0;; esac; done; "
                + "for d in /sys/class/devfreq/* /sys/devices/platform/soc/*mali*/devfreq/* /sys/devices/platform/*mali*/devfreq/*; do n=${d##*/}; "
                + "case \"$n\" in *gpu*|*GPU*|*mali*|*Mali*|*ged*|*mfg*) ;; *) continue;; esac; "
                + "for f in \"$d/gpu_busy_percentage\" \"$d/load\" \"$d/utilization\" \"$d/utilisation\"; do [ -r \"$f\" ] || continue; "
                + "v=$(cat \"$f\" 2>/dev/null); case \"$v\" in *[0-9]*) echo \"GPUUTIL:$v\"; exit 0;; esac; done; "
                + "done; exit 1";
        Result result = execute(new String[]{"sh", "-c", script}, 6000);
        if (!result.isSuccess()) return -1;
        java.util.regex.Matcher matcher = java.util.regex.Pattern.compile("GPUUTIL:\\s*(-?[0-9]+)").matcher(result.stdout);
        if (!matcher.find()) return -1;
        try {
            int value = Integer.parseInt(matcher.group(1));
            if (value > 100 && value <= 1000) value = Math.round(value / 10f); // MTK GED may report tenths.
            return value >= 0 && value <= 100 ? value : -1;
        } catch (NumberFormatException ignored) { return -1; }
    }

    /** Read Mali/MediaTek GPU clock. This is a real clock metric, not a fabricated load percentage. */
    static int queryGpuFrequencyMhz() throws Exception {
        String script = "for f in "
                + "/sys/kernel/ged/hal/current_freqency "
                + "/sys/kernel/ged/hal/current_frequency "
                + "/sys/kernel/ged/hal/gpu_cur_freq "
                + "/sys/class/devfreq/13000000.mali/cur_freq "
                + "/sys/class/misc/mali0/device/cur_freq "
                + "/proc/gpufreq/gpufreq_var_dump; do "
                + "[ -r \"$f\" ] || continue; v=$(cat \"$f\" 2>/dev/null); "
                + "case \"$f\" in *gpufreq_var_dump) echo \"GPUFREQDUMP:$v\"; exit 0;; esac; "
                + "case \"$v\" in *[0-9]*) echo \"GPUFREQ:$v\"; exit 0;; esac; done; "
                + "for d in /sys/class/devfreq/* /sys/devices/platform/soc/*mali*/devfreq/*; do n=${d##*/}; "
                + "case \"$n\" in *gpu*|*GPU*|*mali*|*Mali*|*ged*|*mfg*) ;; *) continue;; esac; "
                + "for f in \"$d/cur_freq\" \"$d/current_freq\" \"$d/frequency\"; do [ -r \"$f\" ] || continue; v=$(cat \"$f\" 2>/dev/null); "
                + "case \"$v\" in *[0-9]*) echo \"GPUFREQ:$v\"; exit 0;; esac; done; done; exit 1";
        Result result = execute(new String[]{"sh", "-c", script}, 6000);
        if (!result.isSuccess()) return -1;
        java.util.regex.Matcher opp = java.util.regex.Pattern.compile(
                "(?im)g_cur_opp_freq\\s*[:=]\\s*([0-9]+)").matcher(result.stdout);
        if (opp.find()) return frequencyToMhz(opp.group(1));
        java.util.regex.Matcher matcher = java.util.regex.Pattern.compile("GPUFREQ:\\s*([0-9]+)").matcher(result.stdout);
        if (!matcher.find()) return -1;
        return frequencyToMhz(matcher.group(1));
    }

    private static int frequencyToMhz(String raw) {
        try {
            long value = Long.parseLong(raw);
            long mhz = value >= 100000000L ? value / 1000000L : value >= 10000L ? value / 1000L : value;
            return mhz >= 50L && mhz <= 3000L ? (int) mhz : -1;
        } catch (NumberFormatException ignored) { return -1; }
    }

    /** Add or remove one selected game from Android's persistent Doze allowlist. */
    static Result setDeviceIdleWhitelist(String packageName, boolean enabled) throws Exception {
        String pkg = validatePackage(packageName);
        return execute(new String[]{"cmd", "deviceidle", "whitelist", (enabled ? "+" : "-") + pkg}, 10000);
    }

    static Result checkDeviceIdleWhitelist(String packageName) throws Exception {
        String pkg = validatePackage(packageName);
        return execute(new String[]{"cmd", "deviceidle", "whitelist", "=" + pkg}, 9000);
    }

    /** Ask PackageManager to trim cache only when internal storage is low. */
    static Result trimCaches(int desiredFreeMb) throws Exception {
        if (desiredFreeMb < 256 || desiredFreeMb > 2048) {
            throw new IllegalArgumentException("Target ruang bebas di luar batas aman");
        }
        return execute(new String[]{"pm", "trim-caches", desiredFreeMb + "M", "internal"}, 45000);
    }

    /** Clear only the selected package cache; package data and game worlds are preserved. */
    static Result clearPackageCache(String packageName) throws Exception {
        String pkg = validatePackage(packageName);
        return execute(new String[]{"pm", "clear", "--cache-only", pkg}, 30000);
    }

    static Result forceStopPackage(String packageName) throws Exception {
        String pkg = validatePackage(packageName);
        return execute(new String[]{"am", "force-stop", pkg}, 9000);
    }

    static Result grantSecureSettings(String packageName) throws Exception {
        String pkg = validatePackage(packageName);
        return execute(new String[]{"pm", "grant", pkg, "android.permission.WRITE_SECURE_SETTINGS"}, 9000);
    }

    private static Process newRemoteProcess(String[] command) throws Exception {
        if (!isRunning()) throw new IllegalStateException("Shizuku belum berjalan");
        if (!hasPermission()) throw new SecurityException("Izin Shizuku belum diberikan");
        // API 13.1.5 keeps newProcess private while transitioning toward UserService.
        // Reflection is isolated here and the API version is pinned in Gradle.
        Method method = Shizuku.class.getDeclaredMethod("newProcess", String[].class, String[].class, String.class);
        method.setAccessible(true);
        Object value = method.invoke(null, command, null, null);
        if (!(value instanceof Process)) throw new IllegalStateException("Shizuku process API tidak kompatibel");
        return (Process) value;
    }

    private static Result execute(String[] command, long timeoutMs) throws Exception {
        Process process = newRemoteProcess(command);
        ByteArrayOutputStream stdout = new ByteArrayOutputStream();
        ByteArrayOutputStream stderr = new ByteArrayOutputStream();
        Thread outThread = copyAsync(process.getInputStream(), stdout, "imzyy-shizuku-out");
        Thread errThread = copyAsync(process.getErrorStream(), stderr, "imzyy-shizuku-err");
        boolean done = process.waitFor(timeoutMs, TimeUnit.MILLISECONDS);
        if (!done) {
            process.destroy();
            throw new IllegalStateException("Perintah melewati batas waktu");
        }
        outThread.join(500);
        errThread.join(500);
        int code = process.exitValue();
        String out = stdout.toString(StandardCharsets.UTF_8.name()).trim();
        String err = stderr.toString(StandardCharsets.UTF_8.name()).trim();
        return new Result(code, out, err);
    }

    private static Thread copyAsync(InputStream input, ByteArrayOutputStream output, String name) {
        Thread t = new Thread(() -> {
            byte[] buffer = new byte[1024];
            try (InputStream in = input) {
                int n;
                while ((n = in.read(buffer)) != -1) {
                    if (output.size() > 8192) break;
                    output.write(buffer, 0, n);
                }
            } catch (Exception ignored) { }
        }, name);
        t.setDaemon(true);
        t.start();
        return t;
    }

    static final class Result {
        final int exitCode;
        final String stdout;
        final String stderr;
        Result(int code, String out, String err) { exitCode = code; stdout = out; stderr = err; }
        boolean isSuccess() { return exitCode == 0; }
        String message() {
            String value = !stdout.isEmpty() ? stdout : stderr;
            if (value.isEmpty()) value = isSuccess() ? "Perintah diterima sistem." : "Perintah tidak didukung oleh firmware atau GameManager.";
            return value.length() > 420 ? value.substring(0, 420) : value;
        }
    }
}
