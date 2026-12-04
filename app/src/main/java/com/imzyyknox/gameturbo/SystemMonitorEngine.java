package com.imzyyknox.gameturbo;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.hardware.display.DisplayManager;
import android.os.PowerManager;
import android.os.Process;
import android.os.SystemClock;
import android.view.Display;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reads only metrics exposed by Android or readable sysfs nodes. Unknown values stay unavailable. */
final class SystemMonitorEngine {
    static final class Sample {
        int cpuPercent = -1;
        int gpuPercent = -1;
        int gpuFrequencyMhz = -1;
        String gpuRenderer = "";
        int batteryPercent = -1;
        String cpuSource = "KNOX";
        String gpuStatus = "DRIVER";
        String gameFpsStatus = "PILIH GAME";
        float batteryTempC = Float.NaN;
        float socTempC = Float.NaN;
        int thermalStatus = -1;
        int displayHz = -1;
        int gameFps = -1;
    }

    private long previousTotal = -1L;
    private long previousIdle = -1L;
    private long previousAppCpuMs = -1L;
    private long previousAppWallMs = -1L;
    private long lastRemoteCpuAt;
    private long lastRemoteGpuAt;
    private int cachedRemoteCpu = -1;
    private int cachedRemoteGpu = -1;

    synchronized Sample read(Context context) {
        Sample sample = new Sample();
        sample.cpuPercent = readCpuPercent();
        sample.cpuSource = "SYSTEM";
        if (sample.cpuPercent < 0 && ShizukuEngine.hasPermission()) {
            long now = SystemClock.elapsedRealtime();
            if (now - lastRemoteCpuAt >= 2500L || lastRemoteCpuAt == 0L) {
                lastRemoteCpuAt = now;
                try { cachedRemoteCpu = ShizukuEngine.querySystemCpuPercent(); }
                catch (Throwable ignored) { cachedRemoteCpu = -1; }
            }
            sample.cpuPercent = cachedRemoteCpu;
        }
        if (sample.cpuPercent < 0) {
            sample.cpuPercent = readAppCpuPercent();
            sample.cpuSource = "KNOX";
        }

        sample.gpuRenderer = readGpuRenderer();
        sample.gpuPercent = readGpuPercent();
        if (sample.gpuPercent < 0 && ShizukuEngine.hasPermission()) {
            long now = SystemClock.elapsedRealtime();
            if (now - lastRemoteGpuAt >= 4000L || lastRemoteGpuAt == 0L) {
                lastRemoteGpuAt = now;
                try { cachedRemoteGpu = ShizukuEngine.queryGpuPercent(); }
                catch (Throwable ignored) { cachedRemoteGpu = -1; }
            }
            sample.gpuPercent = cachedRemoteGpu;
        }
        sample.gpuFrequencyMhz = readGpuFrequencyMhz();
        if (sample.gpuFrequencyMhz < 0 && ShizukuEngine.hasPermission()) {
            try { sample.gpuFrequencyMhz = ShizukuEngine.queryGpuFrequencyMhz(); }
            catch (Throwable ignored) { sample.gpuFrequencyMhz = -1; }
        }
        if (sample.gpuPercent >= 0) sample.gpuStatus = "LIVE";
        else if (sample.gpuFrequencyMhz > 0) sample.gpuStatus = "FREQ";
        else if (sample.gpuRenderer != null && !sample.gpuRenderer.isEmpty()) sample.gpuStatus = "MODEL";
        else sample.gpuStatus = "DRIVER";
        sample.socTempC = readSocTemperature();
        sample.displayHz = readDisplayHz(context);

        try {
            Intent battery = context.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (battery != null) {
                int level = battery.getIntExtra("level", -1);
                int scale = battery.getIntExtra("scale", 100);
                if (level >= 0 && scale > 0) sample.batteryPercent = Math.round(level * 100f / scale);
                int temp = battery.getIntExtra("temperature", -1);
                if (temp >= 0) sample.batteryTempC = temp / 10f;
            }
        } catch (Throwable ignored) { }

        try {
            PowerManager pm = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
            if (pm != null && android.os.Build.VERSION.SDK_INT >= 29) sample.thermalStatus = pm.getCurrentThermalStatus();
        } catch (Throwable ignored) { }
        return sample;
    }

    private int readCpuPercent() {
        try (BufferedReader reader = new BufferedReader(new FileReader("/proc/stat"))) {
            String line = reader.readLine();
            if (line == null || !line.startsWith("cpu ")) return -1;
            String[] fields = line.trim().split("\\s+");
            if (fields.length < 5) return -1;
            long total = 0L;
            long idle = 0L;
            for (int i = 1; i < fields.length; i++) total += Long.parseLong(fields[i]);
            idle = Long.parseLong(fields[4]);
            if (fields.length > 5) idle += Long.parseLong(fields[5]);
            if (previousTotal < 0L) {
                previousTotal = total;
                previousIdle = idle;
                return -1;
            }
            long deltaTotal = total - previousTotal;
            long deltaIdle = idle - previousIdle;
            previousTotal = total;
            previousIdle = idle;
            if (deltaTotal <= 0L) return -1;
            return clamp(Math.round((1f - (deltaIdle / (float) deltaTotal)) * 100f), 0, 100);
        } catch (Throwable ignored) {
            return -1;
        }
    }


    /** App-process CPU fallback; explicitly labelled KNOX when aggregate system CPU is hidden. */
    private int readAppCpuPercent() {
        long nowWall = SystemClock.elapsedRealtime();
        long nowCpu = Process.getElapsedCpuTime();
        if (previousAppCpuMs < 0L || previousAppWallMs < 0L) {
            previousAppCpuMs = nowCpu;
            previousAppWallMs = nowWall;
            return 0;
        }
        long deltaWall = nowWall - previousAppWallMs;
        long deltaCpu = nowCpu - previousAppCpuMs;
        previousAppCpuMs = nowCpu;
        previousAppWallMs = nowWall;
        if (deltaWall <= 0L || deltaCpu < 0L) return 0;
        int cores = Math.max(1, Runtime.getRuntime().availableProcessors());
        return clamp(Math.round((deltaCpu * 100f) / (deltaWall * cores)), 0, 100);
    }

    private int readGpuPercent() {
        String[] direct = {
                "/sys/class/kgsl/kgsl-3d0/gpu_busy_percentage",
                "/sys/class/misc/mali0/device/utilization",
                "/sys/class/misc/mali0/device/utilisation",
                "/sys/kernel/ged/hal/gpu_utilization",
                "/sys/kernel/ged/hal/gpu_loading",
                "/sys/devices/platform/13000000.mali/utilization",
                "/sys/devices/platform/soc/13000000.mali/utilization"
        };
        for (String path : direct) {
            int value = readPercent(path);
            if (value >= 0) return value;
        }

        File devfreq = new File("/sys/class/devfreq");
        File[] nodes = devfreq.listFiles();
        if (nodes != null) {
            for (File node : nodes) {
                String name = node.getName().toLowerCase(Locale.ROOT);
                if (!name.contains("gpu") && !name.contains("mali") && !name.contains("ged")) continue;
                int value = readPercent(new File(node, "load").getAbsolutePath());
                if (value >= 0) return value;
                value = readPercent(new File(node, "utilization").getAbsolutePath());
                if (value >= 0) return value;
                value = readPercent(new File(node, "utilisation").getAbsolutePath());
                if (value >= 0) return value;
            }
        }
        return -1;
    }

    private int readPercent(String path) {
        try (BufferedReader reader = new BufferedReader(new FileReader(path))) {
            String line = reader.readLine();
            if (line == null) return -1;
            Matcher ratio = Pattern.compile("(\\d+)\\s*/\\s*(\\d+)").matcher(line);
            if (ratio.find()) {
                long current = Long.parseLong(ratio.group(1));
                long maximum = Long.parseLong(ratio.group(2));
                if (maximum > 0L && current >= 0L && current <= maximum) {
                    return clamp(Math.round(current * 100f / maximum), 0, 100);
                }
            }
            Matcher percent = Pattern.compile("(-?\\d+)\\s*%").matcher(line);
            if (percent.find()) return clamp(Integer.parseInt(percent.group(1)), 0, 100);
            Matcher number = Pattern.compile("(-?\\d+)").matcher(line);
            if (!number.find()) return -1;
            int value = Integer.parseInt(number.group(1));
            if (value >= 0 && value <= 100) return value;
            // Some MediaTek GED nodes use tenths of a percent (e.g. 635 == 63.5%).
            if (value > 100 && value <= 1000) return clamp(Math.round(value / 10f), 0, 100);
            return -1;
        } catch (Throwable ignored) {
            return -1;
        }
    }

    private String readGpuRenderer() {
        try {
            String[] info = GpuEngine.info();
            if (info != null && info.length > 0 && info[0] != null) {
                String value = info[0].trim();
                if (!value.isEmpty() && !value.equalsIgnoreCase("null")
                        && !value.toLowerCase(Locale.ROOT).contains("tidak terbaca")) return value;
            }
        } catch (Throwable ignored) { }
        String deviceIdentity = (android.os.Build.MODEL + " " + android.os.Build.PRODUCT + " "
                + android.os.Build.HARDWARE).toLowerCase(Locale.ROOT);
        if (deviceIdentity.contains("sm-a075f") || deviceIdentity.contains("sm-a075m")
                || deviceIdentity.contains("a07xx") || deviceIdentity.contains("mt6789")) {
            return "Mali-G57 MC2";
        }
        return "";
    }

    /** GPU frequency is a useful non-privileged fallback when load counters are permission-protected. */
    private int readGpuFrequencyMhz() {
        String[] direct = {
                "/sys/class/devfreq/13000000.mali/cur_freq",
                "/sys/devices/platform/soc/13000000.mali/devfreq/13000000.mali/cur_freq",
                "/sys/kernel/ged/hal/current_freqency",
                "/sys/kernel/ged/hal/current_frequency",
                "/sys/kernel/ged/hal/gpu_cur_freq",
                "/sys/kernel/ged/hal/gpu_clock",
                "/sys/class/misc/mali0/device/cur_freq",
                "/sys/class/misc/mali0/device/clock"
        };
        for (String path : direct) {
            String raw = readFirstLine(new File(path));
            int value = parseFrequencyMhz(raw);
            if (value > 0) return value;
        }
        String dump = readAll(new File("/proc/gpufreq/gpufreq_var_dump"));
        if (dump != null) {
            Matcher current = Pattern.compile("(?i)g_cur_opp_freq\\s*[:=]\\s*(\\d+)").matcher(dump);
            if (current.find()) {
                try {
                    long raw = Long.parseLong(current.group(1));
                    long mhz = raw >= 100000000L ? raw / 1000000L : raw >= 10000L ? raw / 1000L : raw;
                    if (mhz >= 50L && mhz <= 3000L) return (int) mhz;
                } catch (NumberFormatException ignored) { }
            }
        }
        File root = new File("/sys/class/devfreq");
        File[] nodes = root.listFiles();
        if (nodes != null) {
            for (File node : nodes) {
                String name = node.getName().toLowerCase(Locale.ROOT);
                if (!name.contains("gpu") && !name.contains("mali") && !name.contains("ged")
                        && !name.contains("mtk")) continue;
                String[] files = {"cur_freq", "current_freq", "frequency", "clock"};
                for (String file : files) {
                    int value = parseFrequencyMhz(readFirstLine(new File(node, file)));
                    if (value > 0) return value;
                }
            }
        }
        return -1;
    }

    private int parseFrequencyMhz(String raw) {
        if (raw == null) return -1;
        Matcher matcher = Pattern.compile("(\\d+)").matcher(raw);
        if (!matcher.find()) return -1;
        try {
            long value = Long.parseLong(matcher.group(1));
            long mhz;
            if (value >= 10_000_000L) mhz = value / 1_000_000L;
            else if (value >= 10_000L) mhz = value / 1_000L;
            else mhz = value;
            return mhz >= 50L && mhz <= 3000L ? (int) mhz : -1;
        } catch (NumberFormatException ignored) { return -1; }
    }


    /** Reads only exposed CPU/SoC/AP thermal zones; inaccessible sensors remain unavailable. */
    private float readSocTemperature() {
        File root = new File("/sys/class/thermal");
        File[] zones = root.listFiles((dir, name) -> name != null && name.startsWith("thermal_zone"));
        if (zones == null) return Float.NaN;
        float best = Float.NaN;
        int bestScore = -1;
        for (File zone : zones) {
            try {
                String type = readFirstLine(new File(zone, "type"));
                if (type == null) continue;
                String lower = type.toLowerCase(Locale.ROOT);
                int score = lower.contains("cpu") ? 4 : lower.contains("soc") ? 3
                        : lower.contains("ap") ? 2 : lower.contains("gpu") ? 1 : -1;
                if (score < 0 || score < bestScore) continue;
                String raw = readFirstLine(new File(zone, "temp"));
                if (raw == null) continue;
                float value = Float.parseFloat(raw.trim());
                float celsius = Math.abs(value) >= 1000f ? value / 1000f
                        : Math.abs(value) >= 200f ? value / 10f : value;
                if (celsius < 5f || celsius > 125f) continue;
                if (score > bestScore || Float.isNaN(best) || celsius > best) {
                    best = celsius;
                    bestScore = score;
                }
            } catch (Throwable ignored) { }
        }
        return best;
    }

    private String readFirstLine(File file) {
        try (BufferedReader reader = new BufferedReader(new FileReader(file))) {
            return reader.readLine();
        } catch (Throwable ignored) {
            return null;
        }
    }

    private String readAll(File file) {
        try (BufferedReader reader = new BufferedReader(new FileReader(file))) {
            StringBuilder out = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null && out.length() < 8192) out.append(line).append('\n');
            return out.toString();
        } catch (Throwable ignored) { return null; }
    }

    private static int readDisplayHz(Context context) {
        try {
            DisplayManager manager = (DisplayManager) context.getSystemService(Context.DISPLAY_SERVICE);
            Display display = manager == null ? null : manager.getDisplay(Display.DEFAULT_DISPLAY);
            return display == null ? -1 : Math.max(1, Math.round(display.getRefreshRate()));
        } catch (Throwable ignored) {
            return -1;
        }
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}
