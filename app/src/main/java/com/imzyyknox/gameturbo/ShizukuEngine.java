package com.imzyyknox.gameturbo;

import android.content.ComponentName;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.os.IBinder;
import android.os.RemoteException;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import rikka.shizuku.Shizuku;

/** Shizuku bridge for Android Game Mode. Commands are fixed and package names are validated. */
final class ShizukuEngine {
    static final int REQUEST_CODE = 8312;

    private static final String APP_ID = "com.imzyyknox.gameturbo";
    private static final Object USER_SERVICE_LOCK = new Object();
    private static volatile IKnoxRemoteShell remoteShell;
    private static volatile boolean userServiceBinding;
    private static volatile CountDownLatch userServiceReady;

    private static final Shizuku.UserServiceArgs USER_SERVICE_ARGS =
            new Shizuku.UserServiceArgs(new ComponentName(APP_ID, KnoxRemoteShellService.class.getName()))
                    .daemon(false)
                    .tag("imzyy-knox-remote-shell")
                    .processNameSuffix("knox-shell")
                    .version(3);

    private static final ServiceConnection USER_SERVICE_CONNECTION = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName name, IBinder binder) {
            synchronized (USER_SERVICE_LOCK) {
                remoteShell = IKnoxRemoteShell.Stub.asInterface(binder);
                userServiceBinding = false;
                if (userServiceReady != null) userServiceReady.countDown();
            }
        }

        @Override public void onServiceDisconnected(ComponentName name) {
            invalidateUserService();
        }

        @Override public void onBindingDied(ComponentName name) {
            invalidateUserService();
        }

        @Override public void onNullBinding(ComponentName name) {
            invalidateUserService();
        }
    };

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
        Result result = execute(new String[]{"dumpsys", "gfxinfo", pkg, "framestats"}, 2600);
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
        Result listed = execute(new String[]{"dumpsys", "SurfaceFlinger", "--list"}, 2600);
        if (!listed.isSuccess() || listed.stdout.isEmpty()) return -1;
        String chosen = null;
        String[] layers = listed.stdout.split("\\r?\\n");
        for (String layer : layers) {
            if (!layer.contains(packageName)) continue;
            if (chosen == null || layer.contains("SurfaceView") || layer.contains("BLAST")) chosen = layer.trim();
            if (chosen != null && (chosen.contains("SurfaceView") || chosen.contains("BLAST"))) break;
        }
        if (chosen == null || chosen.isEmpty()) return -1;
        Result latency = execute(new String[]{"dumpsys", "SurfaceFlinger", "--latency", chosen}, 2600);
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
        Result result = execute(new String[]{"dumpsys", "cpuinfo"}, 2800);
        if (!result.isSuccess() || result.stdout.isEmpty()) return -1;
        java.util.regex.Matcher total = java.util.regex.Pattern.compile(
                "(?im)^\\s*TOTAL:\\s*([0-9]+(?:\\.[0-9]+)?)%\\s*user\\s*\\+\\s*([0-9]+(?:\\.[0-9]+)?)%\\s*kernel").matcher(result.stdout);
        if (total.find()) {
            float value = Float.parseFloat(total.group(1)) + Float.parseFloat(total.group(2));
            return Math.max(0, Math.min(100, Math.round(value)));
        }
        return -1;
    }

    /** Hasil satu kali baca CPU (/proc/stat) dan GPU lewat shell. Nilai -1 berarti tidak tersedia. */
    static final class Stats {
        long cpuTotal = -1L, cpuIdle = -1L;
        int gpuLoad = -1;       // beban GPU sebenarnya (0-100)
        int gpuClockPct = -1;   // clock GPU saat ini dibanding clock maksimum (0-100), cadangan bila beban terkunci
    }

    private static final String STATS_SCRIPT =
            "head -n1 /proc/stat 2>/dev/null | sed 's/^/STAT:/'; "
            + "for f in /sys/class/kgsl/kgsl-3d0/gpu_busy_percentage /sys/kernel/gpu/gpu_busy /sys/kernel/gpu/gpu_load "
            + "/sys/class/misc/mali0/device/utilization /sys/class/misc/mali0/device/utilisation "
            + "/sys/kernel/ged/hal/gpu_utilization /sys/devices/platform/*mali*/utilization "
            + "/sys/devices/platform/*/*mali*/utilization /sys/devices/platform/*mali*/devfreq/*/utilisation; do "
            + "[ -r \"$f\" ] || continue; v=$(head -n1 \"$f\" 2>/dev/null); "
            + "case \"$v\" in *[0-9]*) echo \"GPUUTIL:$v\"; break;; esac; done; "
            + "[ -r /sys/class/kgsl/kgsl-3d0/gpubusy ] && echo \"GPUBUSY:$(head -n1 /sys/class/kgsl/kgsl-3d0/gpubusy 2>/dev/null)\"; "
            + "for d in /sys/class/kgsl/kgsl-3d0/devfreq /sys/class/devfreq/* /sys/devices/platform/*mali*/devfreq/* "
            + "/sys/devices/platform/*/*mali*/devfreq/*; do "
            + "case \"${d##*/}\" in *gpu*|*GPU*|*mali*|*Mali*|*kgsl*|*ged*|*mfg*|devfreq) ;; *) continue;; esac; "
            + "for f in \"$d/gpu_load\" \"$d/load\" \"$d/utilization\"; do [ -r \"$f\" ] || continue; "
            + "v=$(head -n1 \"$f\" 2>/dev/null); case \"$v\" in *[0-9]*) echo \"GPUUTIL:$v\"; break 2;; esac; done; done; "
            + "for d in /sys/class/kgsl/kgsl-3d0/devfreq /sys/class/devfreq/* /sys/devices/platform/*mali*/devfreq/* "
            + "/sys/devices/platform/*/*mali*/devfreq/*; do "
            + "case \"${d##*/}\" in *gpu*|*GPU*|*mali*|*Mali*|*kgsl*|*ged*|*mfg*|devfreq) ;; *) continue;; esac; "
            + "[ -r \"$d/cur_freq\" ] && [ -r \"$d/max_freq\" ] || continue; "
            + "echo \"GPUCLK:$(head -n1 \"$d/cur_freq\") $(head -n1 \"$d/max_freq\")\"; break; done; "
            + "echo \"GPUCLK:$(head -n1 /sys/class/kgsl/kgsl-3d0/gpuclk 2>/dev/null) $(head -n1 /sys/class/kgsl/kgsl-3d0/max_gpuclk 2>/dev/null)\"; "
            + "echo \"GPUCLK:$(head -n1 /sys/kernel/gpu/gpu_clock 2>/dev/null) $(head -n1 /sys/kernel/gpu/gpu_max_clock 2>/dev/null)\"; "
            + "exit 0";

    /** Satu proses shell untuk CPU dan GPU sekaligus (lebih hemat daripada dua perintah terpisah). */
    static Stats queryStats() throws Exception {
        Result result = execute(new String[]{"sh", "-c", STATS_SCRIPT}, 3200);
        return parseStats(result.stdout);
    }

    static Stats parseStats(String stdout) {
        Stats stats = new Stats();
        if (stdout == null || stdout.isEmpty()) return stats;
        for (String raw : stdout.split("\\r?\\n")) {
            String line = raw.trim();
            try {
                if (line.startsWith("STAT:")) {
                    String[] f = line.substring(5).trim().split("\\s+");
                    if (f.length >= 6 && f[0].equals("cpu")) {
                        long total = 0L;
                        for (int i = 1; i < f.length; i++) total += Long.parseLong(f[i]);
                        stats.cpuTotal = total;
                        stats.cpuIdle = Long.parseLong(f[4]) + Long.parseLong(f[5]);
                    }
                } else if (line.startsWith("GPUUTIL:") && stats.gpuLoad < 0) {
                    java.util.regex.Matcher m = java.util.regex.Pattern.compile("(-?\\d+)").matcher(line.substring(8));
                    if (m.find()) {
                        int v = Integer.parseInt(m.group(1));
                        if (v >= 0 && v <= 100) stats.gpuLoad = v;
                    }
                } else if (line.startsWith("GPUBUSY:") && stats.gpuLoad < 0) {
                    String[] f = line.substring(8).trim().split("\\s+");
                    if (f.length >= 2) {
                        long busy = Long.parseLong(f[0]);
                        long total = Long.parseLong(f[1]);
                        if (total > 0L && busy >= 0L) stats.gpuLoad = (int) Math.max(0L, Math.min(100L, busy * 100L / total));
                    }
                } else if (line.startsWith("GPUCLK:") && stats.gpuClockPct < 0) {
                    String[] f = line.substring(7).trim().split("\\s+");
                    if (f.length >= 2) {
                        long cur = Long.parseLong(f[0]);
                        long max = Long.parseLong(f[1]);
                        if (cur > 0L && max > 0L) stats.gpuClockPct = (int) Math.max(0L, Math.min(100L, cur * 100L / max));
                    }
                }
            } catch (NumberFormatException ignored) { }
        }
        return stats;
    }

    /**
     * Anti-mati: bebaskan KNOX dari pembatasan baterai/background supaya floating tidak dibunuh sistem.
     * Perintah tetap dan hanya menyentuh paket KNOX sendiri.
     */
    static Result hardenSelf(String packageName) throws Exception {
        String pkg = validatePackage(packageName);
        String script = "cmd deviceidle whitelist +" + pkg + " 2>&1; "
                + "cmd appops set " + pkg + " RUN_ANY_IN_BACKGROUND allow 2>&1; "
                + "cmd appops set " + pkg + " RUN_IN_BACKGROUND allow 2>&1; "
                + "am set-standby-bucket " + pkg + " active 2>&1; "
                + "echo HARDEN_DONE";
        Result r = execute(new String[]{"sh", "-c", script}, 15000);
        boolean done = r.stdout.contains("HARDEN_DONE");
        return new Result(done ? 0 : 1, r.stdout.replace("HARDEN_DONE", "").trim(), r.stderr);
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

    /** Read ANGLE's package/driver mapping. These commands run as the Shizuku shell user. */
    static Result readAngleGlobalSetting(String key) throws Exception {
        if (!("angle_gl_driver_selection_pkgs".equals(key)
                || "angle_gl_driver_selection_values".equals(key))) {
            throw new IllegalArgumentException("ANGLE setting tidak diizinkan");
        }
        return execute(new String[]{"settings", "get", "global", key}, 7000);
    }

    /** Write only the two documented per-package ANGLE selection settings. */
    static Result writeAngleGlobalSetting(String key, String value) throws Exception {
        if (!("angle_gl_driver_selection_pkgs".equals(key)
                || "angle_gl_driver_selection_values".equals(key))) {
            throw new IllegalArgumentException("ANGLE setting tidak diizinkan");
        }
        if (value == null || value.length() > 24000 || value.contains("\n") || value.contains("\r")) {
            throw new IllegalArgumentException("Nilai ANGLE setting tidak valid");
        }
        return execute(new String[]{"settings", "put", "global", key, value}, 9000);
    }

    /** Set ANGLE's Vulkan texture-sampling feature overrides. They are read when ANGLE initializes. */
    static Result setAngleTextureFeatureOverrides() throws Exception {
        return execute(new String[]{"setprop", "debug.angle.feature_overrides_enabled",
                "forceNearestFiltering:forceNearestMipFiltering:forceTextureLodOffset4"}, 7000);
    }

    static Result readAngleTextureFeatureOverrides() throws Exception {
        return execute(new String[]{"getprop", "debug.angle.feature_overrides_enabled"}, 7000);
    }

    static Result readAngleSupportProperty() throws Exception {
        return execute(new String[]{"getprop", "ro.gfx.angle.supported"}, 7000);
    }

    /**
     * Lazily connects to an app_process-backed Shizuku UserService. Using UserService
     * avoids reflection into Shizuku.newProcess, a private/deprecated API that is not a
     * stable execution contract on newer Android/Shizuku builds.
     */
    private static IKnoxRemoteShell requireRemoteShell() throws Exception {
        if (!isRunning()) throw new IllegalStateException("Shizuku belum berjalan");
        if (!hasPermission()) throw new SecurityException("Izin Shizuku belum diberikan");

        CountDownLatch ready;
        synchronized (USER_SERVICE_LOCK) {
            if (remoteShell != null && remoteShell.asBinder().isBinderAlive()) return remoteShell;
            if (!userServiceBinding) {
                userServiceBinding = true;
                userServiceReady = new CountDownLatch(1);
                try {
                    Shizuku.bindUserService(USER_SERVICE_ARGS, USER_SERVICE_CONNECTION);
                } catch (Throwable error) {
                    userServiceBinding = false;
                    userServiceReady.countDown();
                    throw new IllegalStateException("Tidak dapat memulai Shizuku UserService: " + describeError(error), error);
                }
            }
            ready = userServiceReady;
        }

        if (ready == null || !ready.await(15, TimeUnit.SECONDS)) {
            synchronized (USER_SERVICE_LOCK) {
                if (ready == userServiceReady) userServiceBinding = false;
            }
            throw new IllegalStateException("Shizuku UserService tidak merespons dalam 15 detik");
        }

        synchronized (USER_SERVICE_LOCK) {
            if (remoteShell != null && remoteShell.asBinder().isBinderAlive()) return remoteShell;
        }
        throw new IllegalStateException("Shizuku UserService gagal tersambung. Pastikan Shizuku aktif dan izin KNOX diizinkan.");
    }

    private static void invalidateUserService() {
        synchronized (USER_SERVICE_LOCK) {
            remoteShell = null;
            userServiceBinding = false;
            if (userServiceReady != null) userServiceReady.countDown();
        }
    }

    private static Result execute(String[] command, long timeoutMs) throws Exception {
        IKnoxRemoteShell bridge = requireRemoteShell();
        try {
            String[] response = bridge.execute(command, timeoutMs);
            if (response == null || response.length < 3) {
                throw new IllegalStateException("Respons Shizuku UserService tidak lengkap");
            }
            int code;
            try { code = Integer.parseInt(response[0]); }
            catch (NumberFormatException invalidCode) {
                throw new IllegalStateException("Kode hasil perintah Shizuku tidak valid");
            }
            return new Result(code, response[1] == null ? "" : response[1], response[2] == null ? "" : response[2]);
        } catch (RemoteException error) {
            invalidateUserService();
            throw new IllegalStateException("Koneksi Shizuku terputus saat menjalankan perintah", error);
        }
    }

    static String describeError(Throwable error) {
        if (error == null) return "Kesalahan tidak diketahui";
        Throwable root = error;
        while (root.getCause() != null && root.getCause() != root) root = root.getCause();
        String message = root.getMessage();
        if (message == null || message.trim().isEmpty()) return root.getClass().getSimpleName();
        String result = root.getClass().getSimpleName() + ": " + message.trim();
        return result.length() > 220 ? result.substring(0, 220) : result;
    }

    static final class Result {
        final int exitCode;
        final String stdout;
        final String stderr;
        Result(int code, String out, String err) { exitCode = code; stdout = out; stderr = err; }
        boolean isSuccess() { return exitCode == 0; }
        String message() {
            String value = isSuccess()
                    ? (!stdout.isEmpty() ? stdout : stderr)
                    : (!stderr.isEmpty() ? stderr : stdout);
            if (value.isEmpty()) value = isSuccess() ? "Perintah diterima sistem." : "Perintah tidak didukung oleh firmware atau GameManager.";
            return value.length() > 420 ? value.substring(0, 420) : value;
        }
    }
}
