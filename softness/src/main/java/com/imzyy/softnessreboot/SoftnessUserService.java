package com.imzyy.softnessreboot;

import androidx.annotation.Keep;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

/** Softness-owned Shizuku UserService launched in Shizuku's delegated shell process. */
@Keep
public final class SoftnessUserService extends ISoftnessShellService.Stub {
    private static final int MAX_OUTPUT_BYTES = 64 * 1024;
    private static final long TIMEOUT_SECONDS = 60L;

    public SoftnessUserService() { }

    @Override
    public String execute(String command) {
        if (!allowed(command)) return "EXIT_CODE=126\nRejected: command is not a Softness action.";

        java.lang.Process process = null;
        try {
            process = new ProcessBuilder("sh", "-c", command).redirectErrorStream(true).start();
            final java.lang.Process running = process;
            final ByteArrayOutputStream output = new ByteArrayOutputStream();

            Thread reader = new Thread(() -> {
                try (InputStream in = running.getInputStream()) {
                    byte[] buffer = new byte[4096];
                    int count;
                    while ((count = in.read(buffer)) != -1) {
                        synchronized (output) {
                            int room = MAX_OUTPUT_BYTES - output.size();
                            if (room > 0) output.write(buffer, 0, Math.min(count, room));
                        }
                    }
                } catch (Exception ignored) { }
            }, "Softness-Output-Reader");
            reader.start();

            boolean finished = process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            if (!finished) {
                process.destroyForcibly();
                reader.join(1500L);
                return "EXIT_CODE=124\nCommand timed out.";
            }
            reader.join(1500L);

            String text;
            synchronized (output) {
                text = new String(output.toByteArray(), StandardCharsets.UTF_8);
            }
            return "EXIT_CODE=" + process.exitValue() + "\n" + text;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            if (process != null) process.destroyForcibly();
            return "EXIT_CODE=130\nCommand interrupted.";
        } catch (Throwable e) {
            if (process != null) process.destroyForcibly();
            return "EXIT_CODE=1\n" + e.getClass().getSimpleName() + ": " + e.getMessage();
        }
    }

    private boolean allowed(String c) {
        if (c == null || c.length() > 12000) return false;
        if ("reboot".equals(c)) return true;
        if ("cmd power set-fixed-performance-mode-enabled true".equals(c)
                || "cmd power set-fixed-performance-mode-enabled false".equals(c)) return true;
        if (c.matches("cmd game mode (performance|standard) [A-Za-z0-9._]+")) return true;
        if (c.matches("device_config put game_overlay [A-Za-z0-9._]+ mode=2,fps=(30|40|45|60|90|120)")) return true;
        if (c.matches("device_config get game_overlay [A-Za-z0-9._]+")) return true;
        if (c.matches("device_config delete game_overlay [A-Za-z0-9._]+")) return true;
        if (c.startsWith("echo '=== SOFTNESS GLOBAL OPTIMIZER ==='")
                && c.contains("am kill-all") && c.contains("pm trim-caches 2G")
                && c.contains("/proc/meminfo")) return true;
        return c.startsWith("echo 'DEVICE'; getprop ro.product.manufacturer;")
                && c.contains("getprop ro.product.model")
                && c.contains("/sys/devices/system/cpu/cpu0/cpufreq/scaling_cur_freq")
                && c.contains("/sys/class/devfreq/");
    }

    @Override
    public void destroy() {
        System.exit(0);
    }
}
