package com.imzyyknox.gameturbo;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import java.util.Locale;

/** Per-package KNOX profile with ten explicit optimization entries. */
public class GameProfileActivity extends Activity {
    private static final int BG = 0xFF080809, CARD = 0xFF1B1B1F, TEXT = 0xFFF5F5F7, SUB = 0xFF96969F, ACCENT = 0xFFFF6258;
    private String packageName, appLabel;
    private android.content.SharedPreferences prefs;

    static String key(String pkg, String item) { return "game_profile." + pkg + "." + item; }

    static void applyForLaunch(Context context, String pkg) {
        if (GameModeEngine.hasSavedMode(context, pkg)) {
            GameModeEngine.applySaved(context, pkg);
            return;
        }
        android.content.SharedPreferences p = context.getSharedPreferences("turbo", Context.MODE_PRIVATE);
        boolean thermal = p.getBoolean(key(pkg, "thermal"), p.getBoolean("thermal_guard", false));
        boolean awake = p.getBoolean(key(pkg, "awake"), p.getBoolean("awake", false));
        p.edit().putBoolean("thermal_guard", thermal).putBoolean("awake", awake).putString("active_game_package", pkg).apply();
    }

    private int dp(float n) { return (int) (n * getResources().getDisplayMetrics().density + .5f); }
    private GradientDrawable shape(int color, int radius) { GradientDrawable d = new GradientDrawable(); d.setColor(color); d.setCornerRadius(dp(radius)); return d; }
    private TextView text(String s, int size, int color, boolean bold) {
        TextView t = new TextView(this); t.setText(s); t.setTextSize(size); t.setTextColor(color);
        t.setTypeface(Typeface.create(bold ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL)); return t;
    }
    private LinearLayout column() { LinearLayout l = new LinearLayout(this); l.setOrientation(LinearLayout.VERTICAL); return l; }
    private LinearLayout row() { LinearLayout l = new LinearLayout(this); l.setOrientation(LinearLayout.HORIZONTAL); l.setGravity(Gravity.CENTER_VERTICAL); return l; }
    private LinearLayout.LayoutParams top(int v) { LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2); p.topMargin = dp(v); return p; }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("turbo", MODE_PRIVATE);
        packageName = getIntent().getStringExtra("package");
        if (packageName == null || packageName.isEmpty()) { finish(); return; }
        appLabel = GameDetector.labelFor(this, packageName);
        getWindow().setStatusBarColor(BG); getWindow().setNavigationBarColor(BG);

        ScrollView scroll = new ScrollView(this); scroll.setFillViewport(true); scroll.setBackgroundColor(BG);
        LinearLayout root = column(); root.setPadding(dp(18), dp(30), dp(18), dp(28));
        TextView brand = text("IMZYY KNOX  /  GAME PROFILE", 10, ACCENT, true); brand.setLetterSpacing(.13f); root.addView(brand);
        TextView title = text(appLabel, 27, TEXT, true); root.addView(title, top(5));
        TextView pkg = text(packageName, 10, SUB, false); root.addView(pkg, top(3));
        TextView desc = text("Profil dan tindakan optimasi khusus untuk aplikasi ini.", 12, SUB, false); root.addView(desc, top(12));

        TextView localTitle = text("KNOX GAME MODES • TANPA SHIZUKU", 12, ACCENT, true); root.addView(localTitle, top(14));
        TextView localDesc = text("Preset lokal KNOX. Efek yang bergantung pada fitur perangkat akan menampilkan hasil aktualnya.", 10, SUB, false); root.addView(localDesc, top(4));
        addModeRow(root, "PERFORMANCE", GameModeEngine.PERFORMANCE, "LOW LATENCY", GameModeEngine.LOW_LATENCY);
        addModeRow(root, "BALANCED", GameModeEngine.BALANCED, "BATTERY", GameModeEngine.BATTERY);
        addModeRow(root, "TOUCH PRECISION", GameModeEngine.TOUCH, "COOL SESSION", GameModeEngine.COOL);

        addAction(root, "01  PERFORMANCE MODE", "Preset Performance lokal KNOX. Tidak membutuhkan Shizuku.", "AKTIFKAN", this::performanceMode);
        addAction(root, "02  DISPLAY REFRESH", "Memilih refresh rate layar tertinggi yang benar-benar didukung perangkat.", "TERAPKAN MAX", this::maxRefresh);
        addAction(root, "03  TOUCH RESPONSE", "Mencoba Touch Sensitivity Samsung dan sentuh-tahan. Beberapa firmware perlu izin Secure Settings.", "AKTIFKAN TOUCH", this::touchBoost);
        addAction(root, "04  WI-FI LOW LATENCY", "Menahan Wi-Fi dari mode hemat daya selama layanan KNOX berjalan. Tidak menambah kualitas sinyal.", "AKTIFKAN", this::wifiBoost);
        addToggle(root, "05  THERMAL GUARD", "Menahan sesi boost saat suhu baterai mencapai batas aman KNOX.", "thermal", false);
        addToggle(root, "06  KEEP SCREEN AWAKE", "Menjaga layar tidak tidur ketika panel booster aktif.", "awake", false);
        addAction(root, "07  DO NOT DISTURB", "Mengaktifkan mode prioritas/alarm setelah izin akses notifikasi disetujui.", "ATUR DND", this::toggleDnd);
        addAction(root, "08  SYSTEM CACHE RECLAIM", "Trim cache sistem saat ruang internal rendah. Dengan Shizuku; tidak menghapus data atau world game.", "BERSIHKAN", this::cleanCache);
        addAction(root, "09  QUICK RAM BOOST", "Baca RAM tersedia. Cache Game Turbo tidak dihapus; cache aplikasi lain dikelola melalui fitur PER APP.", "OPTIMALKAN", this::ramBoost);
        addAction(root, "10  FLOATING GAME HUB", "Menyalakan panel mengambang KNOX dan intro banner saat sesi dimulai.", "BUKA BOOSTER", this::openBooster);
        addAction(root, "ANDROID GAME MODE • OPSIONAL", "GameManager Android melalui Shizuku. Hanya bekerja bila game dan firmware mendukung mode tersebut.", "CEK / TERAPKAN", this::androidGameMode);

        TextView forceStop = text("STOP APLIKASI GAME (SHIZUKU)", 12, TEXT, true); forceStop.setGravity(Gravity.CENTER); forceStop.setPadding(dp(14), dp(13), dp(14), dp(13)); forceStop.setBackground(shape(0xFF332020, 16));
        forceStop.setOnClickListener(v -> confirmForceStop()); root.addView(forceStop, top(12));
        TextView launch = text("BUKA APLIKASI", 12, TEXT, true); launch.setGravity(Gravity.CENTER); launch.setPadding(dp(14), dp(13), dp(14), dp(13)); launch.setBackground(shape(0xFF242428, 16));
        launch.setOnClickListener(v -> launchApp()); root.addView(launch, top(8));
        TextView note = text("Catatan: mode performa, refresh, sentuhan, cache, dan proses dibatasi oleh versi Android serta firmware Samsung. Tidak ada overclock CPU/GPU atau pengubahan FPS internal game secara paksa.", 10, SUB, false);
        root.addView(note, top(14));
        scroll.addView(root); setContentView(scroll);
    }

    private void addAction(LinearLayout parent, String title, String desc, String button, Runnable action) {
        LinearLayout card = column(); card.setPadding(dp(13), dp(12), dp(13), dp(12)); card.setBackground(shape(CARD, 17));
        card.addView(text(title, 12, TEXT, true)); card.addView(text(desc, 10, SUB, false), top(4));
        TextView b = text(button, 10, TEXT, true); b.setGravity(Gravity.CENTER); b.setPadding(dp(12), dp(9), dp(12), dp(9)); b.setBackground(shape(0xFF343439, 12));
        b.setOnClickListener(v -> action.run()); card.addView(b, top(9)); parent.addView(card, top(8));
    }

    private void addToggle(LinearLayout parent, String title, String desc, String item, boolean def) {
        LinearLayout card = row(); card.setPadding(dp(13), dp(11), dp(10), dp(11)); card.setBackground(shape(CARD, 17));
        LinearLayout copy = column(); copy.addView(text(title, 12, TEXT, true)); copy.addView(text(desc, 10, SUB, false), top(3));
        card.addView(copy, new LinearLayout.LayoutParams(0, -2, 1));
        Switch sw = new Switch(this); sw.setChecked(prefs.getBoolean(key(packageName, item), def));
        sw.setOnCheckedChangeListener((button, enabled) -> {
            prefs.edit().putBoolean(key(packageName, item), enabled).apply();
            if (item.equals("awake")) {
                prefs.edit().putBoolean("awake", enabled).apply();
                if (FloatingService.running) startService(new Intent(this, FloatingService.class));
            }
            Toast.makeText(this, title + (enabled ? " aktif" : " nonaktif"), Toast.LENGTH_SHORT).show();
        });
        card.addView(sw); parent.addView(card, top(8));
    }

    private void performanceMode() {
        applyLocalMode(GameModeEngine.PERFORMANCE);
    }

    private void applyLocalMode(String mode) {
        runWorker("Menerapkan preset KNOX…", () -> GameModeEngine.applyLocal(this, packageName, mode));
    }

    private void androidGameMode() {
        if (!ShizukuEngine.hasPermission()) {
            Toast.makeText(this, ShizukuEngine.isRunning()
                    ? "Shizuku belum memberi izin. Preset lokal KNOX tetap tersedia di atas."
                    : "Shizuku sedang mati. Preset lokal KNOX tetap tersedia di atas.", Toast.LENGTH_LONG).show();
            return;
        }
        runWorker("Memeriksa dukungan Android GameManager…", () -> {
            try {
                ShizukuEngine.Result check = ShizukuEngine.checkGameModes(packageName);
                if (!check.isSuccess()) {
                    String local = GameModeEngine.applyLocal(this, packageName, GameModeEngine.PERFORMANCE);
                    return "GameManager tidak menyediakan mode untuk paket ini: " + check.message()
                            + "\nPreset Performance KNOX diterapkan: " + local;
                }
                ShizukuEngine.Result applied = ShizukuEngine.runGameMode("performance", packageName);
                if (applied.isSuccess()) return "Android Game Mode diterapkan: " + applied.message();
                String local = GameModeEngine.applyLocal(this, packageName, GameModeEngine.PERFORMANCE);
                return "Paket/firmware menolak mode Performance: " + applied.message()
                        + "\nPreset Performance KNOX diterapkan: " + local;
            } catch (Throwable e) {
                String local = GameModeEngine.applyLocal(this, packageName, GameModeEngine.PERFORMANCE);
                return "Android GameManager gagal: " + e.getMessage()
                        + "\nPreset Performance KNOX diterapkan: " + local;
            }
        });
    }

    private void addModeRow(LinearLayout root, String leftLabel, String leftMode, String rightLabel, String rightMode) {
        LinearLayout r = row();
        TextView left = modeChip(leftLabel, leftMode);
        TextView right = modeChip(rightLabel, rightMode);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(42), 1f);
        lp.rightMargin = dp(5);
        r.addView(left, lp);
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(0, dp(42), 1f);
        rp.leftMargin = dp(5);
        r.addView(right, rp);
        root.addView(r, top(6));
    }

    private TextView modeChip(String label, String mode) {
        TextView v = text(label, 10, TEXT, true);
        v.setGravity(Gravity.CENTER);
        v.setPadding(dp(7), dp(7), dp(7), dp(7));
        v.setBackground(shape(0xFF29292E, 13));
        v.setOnClickListener(view -> applyLocalMode(mode));
        return v;
    }

    private void maxRefresh() {
        if (!Settings.System.canWrite(this)) {
            try { startActivity(new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:" + getPackageName()))); }
            catch (Throwable ignored) { Toast.makeText(this, "Aktifkan izin Ubah setelan sistem", Toast.LENGTH_LONG).show(); }
            return;
        }
        int hz = FpsEngine.pick(this, 0);
        boolean ok = FpsEngine.apply(this, hz);
        Toast.makeText(this, ok ? "Refresh rate layar: " + hz + " Hz" : "Perangkat menolak pengaturan refresh", Toast.LENGTH_LONG).show();
    }

    private void touchBoost() {
        TouchEngine.Result r = TouchEngine.apply(this, true, 1);
        if (r.needWrite && !Settings.System.canWrite(this)) {
            try { startActivity(new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:" + getPackageName()))); } catch (Throwable ignored) { }
        }
        if (r.needSecure && ShizukuEngine.hasPermission()) {
            runWorker("Meminta izin sentuhan…", () -> {
                try { ShizukuEngine.grantSecureSettings(getPackageName()); }
                catch (Throwable ignored) { }
                TouchEngine.Result again = TouchEngine.apply(this, true, 1);
                return again.msg;
            });
        } else Toast.makeText(this, r.msg, Toast.LENGTH_LONG).show();
    }

    private void wifiBoost() {
        boolean ok = NetEngine.lockOn(this);
        if (ok) {
            prefs.edit().putBoolean("net_boost", true).apply();
            Intent service = new Intent(this, FloatingService.class);
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(service); else startService(service);
        }
        Toast.makeText(this, ok ? "Wi-Fi low-latency aktif selama booster berjalan" : "Wi-Fi lock tidak tersedia saat ini", Toast.LENGTH_LONG).show();
    }

    private void toggleDnd() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm == null) return;
        if (!nm.isNotificationPolicyAccessGranted()) {
            try { startActivity(new Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)); }
            catch (Throwable ignored) { Toast.makeText(this, "Akses DND belum tersedia", Toast.LENGTH_LONG).show(); }
            return;
        }
        boolean on = prefs.getBoolean(key(packageName, "dnd"), false);
        try {
            if (!on) {
                prefs.edit().putInt("dnd_prev_filter", nm.getCurrentInterruptionFilter()).putBoolean(key(packageName, "dnd"), true).apply();
                nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALARMS);
            } else {
                nm.setInterruptionFilter(prefs.getInt("dnd_prev_filter", NotificationManager.INTERRUPTION_FILTER_ALL));
                prefs.edit().putBoolean(key(packageName, "dnd"), false).apply();
            }
            Toast.makeText(this, !on ? "DND aktif" : "DND dipulihkan", Toast.LENGTH_SHORT).show();
        } catch (Throwable e) { Toast.makeText(this, "Firmware menolak perubahan DND", Toast.LENGTH_LONG).show(); }
    }

    private void cleanCache() {
        runWorker("Meminta Android membersihkan cache…", () -> {
            CacheEngine.Result r = CacheEngine.reclaim(this);
            return r.msg + (r.freed > 0 ? " • ruang tersedia +" + r.freed / (1024 * 1024) + " MB" : "");
        });
    }

    private void ramBoost() { runWorker("Optimasi RAM…", () -> Boost.run(this, 1)); }

    private void openBooster() {
        Intent i = new Intent(this, FloatingService.class).putExtra("open", true).putExtra("activation_label", appLabel);
        try { if (Build.VERSION.SDK_INT >= 26) startForegroundService(i); else startService(i); }
        catch (Throwable e) { Toast.makeText(this, "Izinkan tampil di atas aplikasi lain dahulu", Toast.LENGTH_LONG).show(); }
    }

    private void confirmForceStop() {
        new AlertDialog.Builder(this).setTitle("Stop " + appLabel + "?")
                .setMessage("Aplikasi game akan dihentikan. Sesi yang belum tersimpan bisa hilang.")
                .setNegativeButton("Batal", null).setPositiveButton("STOP", (d, w) -> forceStop()).show();
    }

    private void forceStop() {
        if (!ShizukuEngine.hasPermission()) { Toast.makeText(this, "Force stop memerlukan Shizuku aktif dan izin yang disetujui", Toast.LENGTH_LONG).show(); return; }
        runWorker("Menghentikan aplikasi…", () -> {
            try { return ShizukuEngine.forceStopPackage(packageName).message(); }
            catch (Throwable e) { return "Gagal: " + e.getMessage(); }
        });
    }

    private void launchApp() {
        Intent i = getPackageManager().getLaunchIntentForPackage(packageName);
        if (i == null) { Toast.makeText(this, "Aplikasi tidak memiliki launcher activity", Toast.LENGTH_LONG).show(); return; }
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); startActivity(i);
    }

    private interface Work { String run(); }
    private void runWorker(String initial, Work work) {
        Toast.makeText(this, initial, Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            String result;
            try { result = work.run(); } catch (Throwable e) { result = "Gagal: " + e.getClass().getSimpleName(); }
            final String message = result;
            runOnUiThread(() -> new AlertDialog.Builder(this).setTitle("IMZYY KNOX").setMessage(message).setPositiveButton("OK", null).show());
        }, "knox-profile-action").start();
    }
}
