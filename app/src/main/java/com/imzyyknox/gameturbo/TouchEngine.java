package com.imzyyknox.gameturbo;

import android.content.ContentResolver;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.provider.Settings;
import java.util.ArrayList;
import java.util.Locale;

/**
 * Touch Sensitivity Boost langsung dari floating window, tanpa membuka Setelan / aplikasi Samsung.
 *
 * Cara kerja (semua lewat ContentResolver, sama seperti yang dilakukan menu Setelan Samsung saat kamu mengetuk switch):
 * 1. Mencari sendiri key "Touch sensitivity" milik One UI di tabel Settings System/Secure/Global ponsel ini.
 *    Nama key tidak didokumentasikan Samsung dan bisa beda antar firmware, jadi dicari saat runtime, bukan ditebak.
 * 2. Menyalakan key itu (nilai asli disimpan dan dipulihkan saat dimatikan).
 * 3. Opsional: mempercepat "sentuh &amp; tahan" (long_press_timeout).
 *
 * Izin: key System butuh "Ubah setelan sistem" (sudah dipakai refresh rate). Key Secure/Global dan sentuh-tahan
 * butuh WRITE_SECURE_SETTINGS (sekali lewat adb, sama dengan izin animasi sistem).
 */
final class TouchEngine {
    private TouchEngine() { }

    static final int SYSTEM = 0, SECURE = 1, GLOBAL = 2;
    private static final String[] SCOPE_NAME = {"System", "Secure", "Global"};
    /** Sentuh &amp; tahan (ms): NORMAL, CEPAT, MAX. */
    private static final int[] HOLD_MS = {400, 250, 150};
    /** Key Settings.Secure "Touch &amp; hold delay" (konstanta publik tidak tersedia di SDK). */
    private static final String LONG_PRESS = "long_press_timeout";
    static final String[] HOLD_LABEL = {"NORMAL", "CEPAT", "MAX"};

    static final class Result {
        boolean ok;          // minimal satu perubahan benar-benar tertulis
        boolean needWrite;   // butuh izin "Ubah setelan sistem"
        boolean needSecure;  // butuh izin adb WRITE_SECURE_SETTINGS
        String msg = "";
    }

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("turbo", Context.MODE_PRIVATE); }

    private static Uri uri(int scope) {
        return scope == SYSTEM ? Settings.System.CONTENT_URI : scope == SECURE ? Settings.Secure.CONTENT_URI : Settings.Global.CONTENT_URI;
    }

    static boolean canWrite(Context c, int scope) {
        return scope == SYSTEM ? Settings.System.canWrite(c) : GpuEngine.canSecure(c);
    }

    /** Apakah ada yang bisa ditulis sekarang tanpa membuka layar izin apa pun. */
    static boolean canApply(Context c) { return Settings.System.canWrite(c) || GpuEngine.canSecure(c); }

    // ------------------------------------------------------------------ scan key

    private static boolean looksLikeTouchKey(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        boolean hit = (n.contains("touch") && n.contains("sensitiv")) || n.contains("glove");
        if (!hit) return false;
        String[] skip = {"sound", "vibrat", "explor", "hold", "press", "feedback", "keyboard", "hover", "stylus", "_pen", "pen_", "palm", "accessib"};
        for (String s : skip) if (n.contains(s)) return false;
        return true;
    }

    /** Semua key bernuansa "touch sensitivity" / "glove" di ponsel ini: {scope, name, value}. */
    static ArrayList<String[]> scan(Context c) {
        ArrayList<String[]> out = new ArrayList<>();
        ContentResolver cr = c.getContentResolver();
        for (int s = SYSTEM; s <= GLOBAL; s++) {
            Cursor cur = null;
            try {
                cur = cr.query(uri(s), new String[]{"name", "value"}, null, null, null);
                if (cur == null) continue;
                while (cur.moveToNext()) {
                    String name = cur.getString(0);
                    if (name != null && looksLikeTouchKey(name)) out.add(new String[]{String.valueOf(s), name, String.valueOf(cur.getString(1))});
                }
            } catch (Throwable ignored) {
            } finally {
                if (cur != null) try { cur.close(); } catch (Throwable ignored) { }
            }
        }
        return out;
    }

    /** Key terbaik: {scope, name, value} atau null. Prioritas: scope System, nama "touch sensitivity" sebelum "glove", dan yang bernilai 0/1. */
    static String[] bestKey(Context c) {
        String[] best = null; int bestScore = -1;
        for (String[] k : scan(c)) {
            String n = k[1].toLowerCase(Locale.ROOT);
            int score = 0;
            if (n.contains("touch") && n.contains("sensitiv")) score += 4;
            if (n.contains("enable")) score += 2;
            if ("0".equals(k[2]) || "1".equals(k[2])) score += 3;
            if (Integer.parseInt(k[0]) == SYSTEM) score += 1;
            if (score > bestScore) { bestScore = score; best = k; }
        }
        return best;
    }

    static String describe(String[] k) { return SCOPE_NAME[Integer.parseInt(k[0])] + "/" + k[1] + "=" + k[2]; }

    // ------------------------------------------------------------------ read / write

    private static int getInt(Context c, int scope, String key, int def) {
        ContentResolver cr = c.getContentResolver();
        try {
            return scope == SYSTEM ? Settings.System.getInt(cr, key, def) : scope == SECURE ? Settings.Secure.getInt(cr, key, def) : Settings.Global.getInt(cr, key, def);
        } catch (Throwable e) { return def; }
    }

    private static boolean putInt(Context c, int scope, String key, int v) {
        ContentResolver cr = c.getContentResolver();
        try {
            if (scope == SYSTEM) return Settings.System.canWrite(c) && Settings.System.putInt(cr, key, v);
            if (!GpuEngine.canSecure(c)) return false;
            return scope == SECURE ? Settings.Secure.putInt(cr, key, v) : Settings.Global.putInt(cr, key, v);
        } catch (Throwable e) { return false; }
    }

    /** Status singkat untuk ditampilkan di floating window. */
    static String status(Context c) {
        String[] k = bestKey(c);
        if (k == null) return "Key sentuhan Samsung tidak ditemukan";
        return "Key " + describe(k);
    }

    /**
     * Nyalakan / matikan boost. Aman dipanggil dari UI thread (hanya baca/tulis Settings).
     * @param holdLevel 0 NORMAL, 1 CEPAT, 2 MAX untuk sentuh-tahan
     */
    static Result apply(Context c, boolean on, int holdLevel) {
        Result r = new Result();
        SharedPreferences p = prefs(c);
        StringBuilder sb = new StringBuilder();
        boolean changed = false, failed = false;

        // 1) Key Touch sensitivity Samsung
        String[] k = on ? bestKey(c) : savedKey(p, c);
        if (k == null) {
            sb.append(on ? "Key Touch sensitivity Samsung tidak ada di HP ini" : "Touch sensitivity sudah normal");
        } else {
            int scope = Integer.parseInt(k[0]); String name = k[1];
            if (!canWrite(c, scope)) {
                if (scope == SYSTEM) r.needWrite = true; else r.needSecure = true;
                sb.append("Butuh izin ").append(scope == SYSTEM ? "Ubah setelan sistem" : "adb WRITE_SECURE_SETTINGS");
            } else if (on) {
                if (!p.contains("touch_orig")) p.edit().putInt("touch_orig", getInt(c, scope, name, 0)).putInt("touch_scope", scope).putString("touch_key", name).apply();
                boolean wrote = putInt(c, scope, name, 1);
                int back = getInt(c, scope, name, -1);
                if (wrote && back == 1) { changed = true; sb.append("Touch sensitivity ON (").append(name).append(")"); }
                else { failed = true; sb.append("Gagal menulis ").append(name).append(" (terbaca ").append(back).append(")"); }
            } else {
                int orig = p.getInt("touch_orig", 0);
                boolean wrote = putInt(c, scope, name, orig);
                p.edit().remove("touch_orig").remove("touch_scope").remove("touch_key").apply();
                if (wrote) { changed = true; sb.append("Touch sensitivity dikembalikan"); } else { failed = true; sb.append("Gagal mengembalikan ").append(name); }
            }
        }

        // 2) Sentuh & tahan lebih cepat (Secure)
        if (GpuEngine.canSecure(c)) {
            ContentResolver cr = c.getContentResolver();
            try {
                if (on) {
                    if (!p.contains("touch_orig_hold")) p.edit().putInt("touch_orig_hold", Settings.Secure.getInt(cr, LONG_PRESS, 400)).apply();
                    int ms = HOLD_MS[Math.max(0, Math.min(holdLevel, HOLD_MS.length - 1))];
                    if (Settings.Secure.putInt(cr, LONG_PRESS, ms)) { changed = true; sb.append(" • tahan ").append(ms).append(" ms"); }
                } else if (p.contains("touch_orig_hold")) {
                    Settings.Secure.putInt(cr, LONG_PRESS, p.getInt("touch_orig_hold", 400));
                    p.edit().remove("touch_orig_hold").apply();
                    changed = true; sb.append(" • tahan normal");
                }
            } catch (Throwable ignored) { sb.append(" • sentuh-tahan gagal"); }
        } else if (on) {
            r.needSecure = r.needSecure || k == null;
            sb.append(" • sentuh-tahan cepat butuh izin adb sekali");
        }

        r.ok = on ? changed : !failed && !r.needWrite && !r.needSecure;
        r.msg = sb.toString();
        return r;
    }

    /** Re-apply tingkat sentuh-tahan saat pilihan diganti sementara boost aktif. */
    static void setHold(Context c, int level) {
        if (!GpuEngine.canSecure(c)) return;
        try {
            Settings.Secure.putInt(c.getContentResolver(), LONG_PRESS, HOLD_MS[Math.max(0, Math.min(level, HOLD_MS.length - 1))]);
        } catch (Throwable ignored) { }
    }

    private static String[] savedKey(SharedPreferences p, Context c) {
        String name = p.getString("touch_key", null);
        if (name == null) return null;
        int scope = p.getInt("touch_scope", SYSTEM);
        return new String[]{String.valueOf(scope), name, String.valueOf(getInt(c, scope, name, 0))};
    }
}
