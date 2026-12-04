package com.imzyyknox.gameturbo;

import android.content.SharedPreferences;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Potato Render: lowers Android's logical display resolution through the Shizuku shell.
 * The game is therefore rendered into a smaller logical surface and SurfaceFlinger scales
 * it to the physical panel. This is a display-resolution effect, not a texture-pack injector.
 * The original user override is saved and restored exactly when possible.
 */
final class PixelRenderEngine {
    private static final Pattern PHYSICAL = Pattern.compile("(?im)^\\s*Physical size:\\s*(\\d+)\\s*x\\s*(\\d+)\\s*$");
    private static final Pattern OVERRIDE = Pattern.compile("(?im)^\\s*Override size:\\s*(\\d+)\\s*x\\s*(\\d+)\\s*$");
    private static final Pattern ANY_SIZE = Pattern.compile("(?i)(\\d{3,4})\\s*x\\s*(\\d{3,4})");

    private PixelRenderEngine() { }

    static final class DisplayInfo {
        final int physicalWidth;
        final int physicalHeight;
        final String override;
        DisplayInfo(int w, int h, String o) { physicalWidth = w; physicalHeight = h; override = o; }
    }

    static DisplayInfo parseDisplayInfo(String text) {
        if (text == null) throw new IllegalArgumentException("Output wm size kosong");
        Matcher physical = PHYSICAL.matcher(text);
        Matcher override = OVERRIDE.matcher(text);
        int w = -1, h = -1;
        String oldOverride = "NONE";
        if (physical.find()) {
            w = Integer.parseInt(physical.group(1));
            h = Integer.parseInt(physical.group(2));
        }
        if (override.find()) oldOverride = override.group(1) + "x" + override.group(2);
        if (w < 0 || h < 0) {
            Matcher fallback = ANY_SIZE.matcher(text);
            if (!fallback.find()) throw new IllegalArgumentException("Ukuran display tidak terbaca: " + text);
            w = Integer.parseInt(fallback.group(1));
            h = Integer.parseInt(fallback.group(2));
        }
        if (w < 320 || h < 480 || w > 4320 || h > 7680) {
            throw new IllegalArgumentException("Ukuran display tidak masuk akal: " + w + "x" + h);
        }
        return new DisplayInfo(w, h, oldOverride);
    }

    static String apply(SharedPreferences prefs, int percent) throws Exception {
        requirePermission();
        if (!(percent == 90 || percent == 80 || percent == 67 || percent == 50)) {
            throw new IllegalArgumentException("Pilih skala 90%, 80%, 67%, atau 50%");
        }
        ShizukuEngine.Result read = ShizukuEngine.readDisplaySize();
        if (!read.isSuccess()) throw new IllegalStateException("Tidak bisa membaca ukuran layar: " + read.message());
        DisplayInfo live = parseDisplayInfo(read.stdout);

        boolean saved = prefs.getBoolean("pixel_render_original_saved", false);
        int baseW = saved ? prefs.getInt("pixel_render_native_width", live.physicalWidth) : live.physicalWidth;
        int baseH = saved ? prefs.getInt("pixel_render_native_height", live.physicalHeight) : live.physicalHeight;
        if (!saved) {
            prefs.edit()
                    .putBoolean("pixel_render_original_saved", true)
                    .putInt("pixel_render_native_width", live.physicalWidth)
                    .putInt("pixel_render_native_height", live.physicalHeight)
                    .putString("pixel_render_original_override", live.override)
                    .apply();
        }

        int targetW = even(Math.round(baseW * percent / 100f));
        int targetH = even(Math.round(baseH * percent / 100f));
        if (targetW < 320 || targetH < 480) {
            throw new IllegalArgumentException("Resolusi hasil terlalu kecil untuk perangkat ini");
        }
        ShizukuEngine.Result applied = ShizukuEngine.setDisplaySize(targetW, targetH);
        if (!applied.isSuccess()) {
            if (!saved) clearSaved(prefs);
            throw new IllegalStateException(applied.message());
        }
        ShizukuEngine.Result verify = ShizukuEngine.readDisplaySize();
        if (!verify.isSuccess()) throw new IllegalStateException("Perintah diterima, tetapi ukuran layar tidak dapat diverifikasi");
        DisplayInfo actual = parseDisplayInfo(verify.stdout);
        String expected = targetW + "x" + targetH;
        if (!expected.equals(actual.override)) {
            throw new IllegalStateException("Ukuran layar belum berubah sesuai target. Aktual: " + verify.stdout);
        }
        prefs.edit().putInt("pixel_render_active_percent", percent).apply();
        return "POTATO RENDER " + percent + "% • " + targetW + "x" + targetH
                + " • seluruh tampilan Android ikut berubah";
    }

    static String restore(SharedPreferences prefs) throws Exception {
        requirePermission();
        if (!prefs.getBoolean("pixel_render_original_saved", false)) {
            return "BELUM ADA RESOLUSI YANG DIUBAH OLEH KNOX";
        }
        String originalOverride = prefs.getString("pixel_render_original_override", "NONE");
        ShizukuEngine.Result restored;
        if (originalOverride == null || originalOverride.isEmpty() || "NONE".equals(originalOverride)) {
            restored = ShizukuEngine.resetDisplaySize();
        } else {
            Matcher m = ANY_SIZE.matcher(originalOverride);
            if (!m.matches()) throw new IllegalStateException("Override awal tidak valid; gunakan reset native");
            int w = Integer.parseInt(m.group(1));
            int h = Integer.parseInt(m.group(2));
            restored = ShizukuEngine.setDisplaySize(w, h);
        }
        if (!restored.isSuccess()) throw new IllegalStateException(restored.message());
        ShizukuEngine.Result verify = ShizukuEngine.readDisplaySize();
        if (!verify.isSuccess()) throw new IllegalStateException("Restore dikirim, tetapi hasilnya tidak bisa diverifikasi");
        DisplayInfo actual = parseDisplayInfo(verify.stdout);
        if ("NONE".equals(originalOverride) ? !"NONE".equals(actual.override) : !originalOverride.equals(actual.override)) {
            throw new IllegalStateException("Resolusi belum kembali ke override sebelumnya: " + verify.stdout);
        }
        clearSaved(prefs);
        return "RESOLUSI ASLI DIPULIHKAN";
    }

    static String currentState(SharedPreferences prefs) {
        if (prefs.getBoolean("pixel_render_original_saved", false)) {
            return "POTATO RENDER AKTIF • " + prefs.getInt("pixel_render_active_percent", 100) + "%";
        }
        return "RESOLUSI NATIVE • BELUM DIUBAH";
    }

    private static void requirePermission() {
        if (!ShizukuEngine.isRunning()) throw new IllegalStateException("Shizuku belum berjalan");
        if (!ShizukuEngine.hasPermission()) throw new SecurityException("Izinkan Shizuku untuk mengubah resolusi render");
    }

    private static int even(int value) { return Math.max(2, value - (value & 1)); }
    private static void clearSaved(SharedPreferences prefs) {
        prefs.edit().remove("pixel_render_original_saved")
                .remove("pixel_render_native_width")
                .remove("pixel_render_native_height")
                .remove("pixel_render_original_override")
                .remove("pixel_render_active_percent")
                .apply();
    }
}
