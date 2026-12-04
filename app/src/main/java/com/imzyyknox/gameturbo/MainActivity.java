package com.imzyyknox.gameturbo;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.AppOpsManager;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.ColorStateList;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.StatFs;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Game Turbo v8.0 - tampilan ala Game Launcher / Gaming Hub Samsung:
 * latar hitam AMOLED, kartu abu gelap membulat besar, aksen biru One UI, daftar game dengan ikon asli.
 */
public class MainActivity extends Activity {
    private static final int BG = 0xFF000000, CARD = 0xFF1C1C1F, CARD2 = 0xFF28282C, BLUE = 0xFFFFFFFF, TXT = 0xFFFFFFFF,
            SUB = 0xFFA6A6AD, OK = 0xFFEAEAF0, WARN = 0xFFBFC0C7, BAD = 0xFFDADAE0;
    private static final int[] TARGETS = {30, 60, 90, 0, -1};
    private static final String[] TARGET_NAMES = {"30", "60", "90", "MAX", "AUTO"};

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final FpsEngine.Meter meter = new FpsEngine.Meter();
    private final ArrayList<TextView> fpsChips = new ArrayList<>();
    private SharedPreferences sp;
    private TextView tRam, tSto, tTemp, tBat, optTitle, optSub, liveHz;
    private IconView optIcon;
    private LinearLayout gameBox, detectedBox, permBox, hubSwitchHolder;
    private final ExecutorService packageScanExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "knox-package-scan"); t.setDaemon(true); return t;
    });
    private final ArrayList<GameDetector.Game> detectedGames = new ArrayList<>();
    private volatile boolean packageScanRunning;
    private volatile long lastPackageScanAt;
    private int packageScanGeneration;
    private boolean activityDestroyed;
    private final Runnable tick = new Runnable() { @Override public void run() { refresh(); ui.postDelayed(this, 2000); } };

    // ---------------------------------------------------------------- helpers
    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density + .5f); }

    private GradientDrawable bg(int color, int radius, int stroke) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color); g.setCornerRadius(dp(radius));
        if (stroke != 0) g.setStroke(dp(1), stroke);
        return g;
    }

    private TextView txt(String s, int sz, int c, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextSize(sz); t.setTextColor(c);
        t.setTypeface(Typeface.create(bold ? "sans-serif-black" : "sans-serif", bold ? Typeface.BOLD : Typeface.NORMAL));
        return t;
    }

    private LinearLayout row() { LinearLayout r = new LinearLayout(this); r.setOrientation(LinearLayout.HORIZONTAL); r.setGravity(Gravity.CENTER_VERTICAL); return r; }
    private LinearLayout col() { LinearLayout r = new LinearLayout(this); r.setOrientation(LinearLayout.VERTICAL); return r; }
    private LinearLayout.LayoutParams mt(int top) { LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2); p.topMargin = dp(top); return p; }
    private LinearLayout.LayoutParams w1(boolean first) { LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1); if (!first) p.leftMargin = dp(8); return p; }

    private LinearLayout card() {
        LinearLayout c = col();
        c.setPadding(dp(18), dp(16), dp(18), dp(16));
        c.setBackground(bg(CARD, 26, 0));
        return c;
    }

    private TextView section(String s) {
        TextView t = txt(s, 13, SUB, true);
        t.setPadding(dp(8), dp(22), 0, dp(8));
        return t;
    }

    private IconView icon(int type, int size, int color) {
        IconView v = new IconView(this).set(type, color, false);
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(size), dp(size)));
        return v;
    }

    /** Re-check the system special-access grant and open its exact per-app page when missing. */
    private void askWrite() {
        if (Settings.System.canWrite(this)) return;
        Toast.makeText(this, "IZIN SISTEM", Toast.LENGTH_SHORT).show();
        go(new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:" + getPackageName())));
    }

    private void go(Intent i) {
        try { startActivity(i); } catch (Exception e) { Toast.makeText(this, "Tidak tersedia di perangkat ini", Toast.LENGTH_SHORT).show(); }
    }

    // ---------------------------------------------------------------- build
    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        sp = getSharedPreferences("turbo", MODE_PRIVATE);
        if (!sp.contains("auto_start")) sp.edit().putBoolean("auto_start", true).apply();
        if (Build.VERSION.SDK_INT >= 30) getWindow().setDecorFitsSystemWindows(false);
        getWindow().setStatusBarColor(BG); getWindow().setNavigationBarColor(BG);
        android.widget.FrameLayout screen = new android.widget.FrameLayout(this);
        screen.setBackgroundColor(BG);
        ImageView galaxyBackground = new ImageView(this);
        galaxyBackground.setImageResource(R.drawable.knox_galaxy);
        galaxyBackground.setScaleType(ImageView.ScaleType.CENTER_CROP);
        galaxyBackground.setAlpha(0.43f);
        galaxyBackground.setScaleX(1.32f);
        galaxyBackground.setScaleY(1.32f);
        screen.addView(galaxyBackground, new android.widget.FrameLayout.LayoutParams(-1, -1));
        View galaxyShade = new View(this);
        galaxyShade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xA9000000, 0x55000000, 0xD9000000}));
        screen.addView(galaxyShade, new android.widget.FrameLayout.LayoutParams(-1, -1));

        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(0x00000000); sv.setFillViewport(true); sv.setVerticalScrollBarEnabled(false);
        sv.setOnApplyWindowInsetsListener((v, ins) -> { v.setPadding(0, ins.getSystemWindowInsetTop(), 0, ins.getSystemWindowInsetBottom()); return ins; });
        LinearLayout root = col();
        root.setPadding(dp(16), dp(8), dp(16), dp(28));

        // header ala One UI: judul besar rata kiri
        LinearLayout head = row();
        head.setPadding(dp(8), dp(34), dp(8), dp(6));
        LinearLayout titles = col();
        TextView h1 = txt("IMZYY KNOX", 30, TXT, true);
        TextView h2 = txt("GALAXY BOOSTED  •  GAME TURBO", 13, SUB, true);
        titles.addView(h1); titles.addView(h2);
        head.addView(titles, new LinearLayout.LayoutParams(0, -2, 1));
        IconView logo = new IconView(this).set(IconView.LOGO, 0xFFFFFFFF, true);
        head.addView(logo, new LinearLayout.LayoutParams(dp(40), dp(40)));
        root.addView(head);

        buildOptimizeCard(root);
        buildStats(root);

        root.addView(section("Game"));
        gameBox = col();
        root.addView(gameBox);

        root.addView(section("AUTO DETEKSI GAMES"));
        detectedBox = col();
        root.addView(detectedBox);

        root.addView(section("Game Booster"));
        buildBooster(root);

        root.addView(section("Pusat izin"));
        permBox = col();
        permBox.setBackground(bg(CARD, 26, 0));
        permBox.setPadding(dp(6), dp(6), dp(6), dp(6));
        root.addView(permBox);

        TextView foot = txt("IMZYY KNOX  •  v9.2.3  •  " + AndroidDeviceInfo.label().toUpperCase(Locale.ROOT), 10, 0xFF6E6E75, false);
        foot.setGravity(Gravity.CENTER);
        foot.setPadding(0, dp(26), 0, 0);
        root.addView(foot);

        sv.addView(root, new ScrollView.LayoutParams(-1, -2));
        screen.addView(sv, new android.widget.FrameLayout.LayoutParams(-1, -1));
        setContentView(screen);
        galaxyBackground.post(() -> spinGalaxy(galaxyBackground));
        renderGames();
        renderDetectedGames(new ArrayList<>(detectedGames));
        renderPerms();
        scanDetectedGamesAsync(true, false);
        AngleEngine.scheduleAutoApply(this);
    }

    /** PackageManager enumeration is deliberately kept off Android's main/UI thread. */
    private void scanDetectedGamesAsync(boolean force, boolean showToast) {
        long now = android.os.SystemClock.elapsedRealtime();
        if (packageScanRunning || (!force && lastPackageScanAt > 0L && now - lastPackageScanAt < 30000L)) return;
        packageScanRunning = true;
        final int generation = ++packageScanGeneration;
        if (detectedBox != null && detectedGames.isEmpty()) {
            detectedBox.removeAllViews();
            detectedBox.addView(txt("Memindai game di latar belakang…", 11, SUB, false), mt(6));
        }
        try {
            packageScanExecutor.execute(() -> {
                ArrayList<GameDetector.Game> found = new ArrayList<>();
                try {
                    found = GameDetector.detect(getApplicationContext());
                    GameDetector.mergeIntoGameList(getApplicationContext(), found);
                } catch (Throwable ignored) { }
                lastPackageScanAt = android.os.SystemClock.elapsedRealtime();
                final ArrayList<GameDetector.Game> result = found;
                ui.post(() -> {
                packageScanRunning = false;
                if (activityDestroyed || isFinishing() || generation != packageScanGeneration) return;
                detectedGames.clear();
                detectedGames.addAll(result);
                renderGames();
                renderDetectedGames(result);
                if (showToast) Toast.makeText(MainActivity.this,
                        result.size() + " aplikasi Minecraft / launcher ditemukan", Toast.LENGTH_SHORT).show();
                });
            });
        } catch (java.util.concurrent.RejectedExecutionException ignored) {
            packageScanRunning = false;
        }
    }

    private void renderDetectedGames(ArrayList<GameDetector.Game> found) {
        if (detectedBox == null) return;
        detectedBox.removeAllViews();
        LinearLayout header = row();
        TextView count = txt(found.size() + " game / launcher terdeteksi", 12, SUB, true);
        header.addView(count, new LinearLayout.LayoutParams(0, -2, 1));
        TextView scan = txt("SCAN ULANG", 9, TXT, true);
        scan.setPadding(dp(10), dp(8), dp(10), dp(8)); scan.setBackground(bg(CARD2, 12, 0));
        scan.setOnClickListener(v -> scanDetectedGamesAsync(true, true));
        header.addView(scan); detectedBox.addView(header);
        if (found.isEmpty()) {
            LinearLayout empty = card();
            empty.addView(txt(packageScanRunning ? "Sedang memindai aplikasi di latar belakang…" : "Belum ada Minecraft atau launcher yang cocok. Instal aplikasi lalu tekan SCAN ULANG.", 11, SUB, false));
            detectedBox.addView(empty, mt(7));
            return;
        }
        for (GameDetector.Game game : found) {
            final String pkg = game.packageName;
            LinearLayout item = row(); item.setPadding(dp(12), dp(10), dp(10), dp(10)); item.setBackground(bg(CARD, 16, 0));
            ImageView appIcon = new ImageView(this);
            try { appIcon.setImageDrawable(getPackageManager().getApplicationIcon(pkg)); } catch (Exception ignored) { }
            item.addView(appIcon, new LinearLayout.LayoutParams(dp(38), dp(38)));
            LinearLayout names = col(); names.setPadding(dp(10), 0, dp(6), 0);
            names.addView(txt(game.label, 12, TXT, true));
            names.addView(txt(game.kind + "  •  " + pkg, 8, SUB, false), mt(2));
            item.addView(names, new LinearLayout.LayoutParams(0, -2, 1));
            TextView open = txt("PROFILE", 9, TXT, true); open.setPadding(dp(9), dp(8), dp(9), dp(8)); open.setBackground(bg(CARD2, 11, 0));
            open.setOnClickListener(v -> openGameProfile(pkg)); item.addView(open);
            item.setOnClickListener(v -> openGameProfile(pkg));
            item.setOnLongClickListener(v -> { playGame(pkg, game.label); return true; });
            detectedBox.addView(item, mt(6));
        }
    }

    private void openGameProfile(String pkg) {
        Intent i = new Intent(this, GameProfileActivity.class).putExtra("package", pkg);
        startActivity(i);
    }

    private void spinGalaxy(ImageView view) {
        view.animate().cancel();
        view.animate().rotationBy(360f).setDuration(90000L)
                .setInterpolator(new android.view.animation.LinearInterpolator())
                .withEndAction(() -> { if (view.isAttachedToWindow()) spinGalaxy(view); }).start();
    }

    private void buildOptimizeCard(LinearLayout root) {
        LinearLayout c = card();
        c.setGravity(Gravity.CENTER_HORIZONTAL);
        c.setPadding(dp(18), dp(24), dp(18), dp(20));
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{0xFF242428, 0xFF101013});
        g.setCornerRadius(dp(30));
        c.setBackground(g);
        android.widget.FrameLayout ring = new android.widget.FrameLayout(this);
        GradientDrawable rg = new GradientDrawable(); rg.setShape(GradientDrawable.OVAL); rg.setColor(0xFF151518); rg.setStroke(dp(4), BLUE);
        ring.setBackground(rg);
        optIcon = new IconView(this).set(IconView.CHECK, BLUE, false);
        ring.addView(optIcon, new android.widget.FrameLayout.LayoutParams(dp(46), dp(46), Gravity.CENTER));
        c.addView(ring, new LinearLayout.LayoutParams(dp(112), dp(112)));
        optTitle = txt("", 20, TXT, true); optTitle.setGravity(Gravity.CENTER);
        c.addView(optTitle, mt(16));
        optSub = txt("", 12, SUB, true); optSub.setGravity(Gravity.CENTER);
        c.addView(optSub, mt(4));
        TextView btn = txt("OPTIMALKAN SEKARANG", 15, 0xFF09090B, true);
        btn.setGravity(Gravity.CENTER); btn.setPadding(dp(30), dp(14), dp(30), dp(14));
        btn.setBackground(bg(BLUE, 28, 0));
        btn.setOnClickListener(v -> optimize());
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-1, -2); bp.topMargin = dp(18);
        c.addView(btn, bp);
        root.addView(c, mt(8));
    }

    private void buildStats(LinearLayout root) {
        LinearLayout r = row();
        tRam = stat(r, "RAM", true); tSto = stat(r, "Penyimpanan", false);
        root.addView(r, mt(12));
        LinearLayout r2 = row();
        tTemp = stat(r2, "Suhu", true); tBat = stat(r2, "Baterai", false);
        root.addView(r2, mt(8));
    }

    private TextView stat(LinearLayout r, String label, boolean first) {
        LinearLayout c = col();
        c.setPadding(dp(16), dp(14), dp(16), dp(14));
        c.setBackground(bg(CARD, 22, 0));
        c.addView(txt(label, 12, SUB, false));
        TextView v = txt("--", 22, TXT, true);
        c.addView(v, mt(2));
        r.addView(c, w1(first));
        return v;
    }

    // ---------------------------------------------------------------- games (Gaming Hub style)
    private ArrayList<String> gamePkgs() {
        ArrayList<String> out = new ArrayList<>();
        PackageManager pm = getPackageManager();
        String legacy = sp.getString("saved_game_package", "");
        String raw = sp.getString("game_pkgs", "");
        if (!legacy.isEmpty() && !raw.contains(legacy)) raw = legacy + (raw.isEmpty() ? "" : "," + raw);
        for (String x : raw.split(",")) if (!x.isEmpty() && !out.contains(x) && pm.getLaunchIntentForPackage(x) != null) out.add(x);
        return out;
    }

    private void saveGames(List<String> l) {
        sp.edit().putString("game_pkgs", android.text.TextUtils.join(",", l))
                .putString("saved_game_package", l.isEmpty() ? "" : l.get(0)).apply();
        AngleEngine.scheduleAutoApply(this);
    }

    private void renderGames() {
        if (gameBox == null) return;
        gameBox.removeAllViews();
        final ArrayList<String> games = gamePkgs();
        ArrayList<String> cells = new ArrayList<>(games);
        cells.add("+");
        LinearLayout card = card();
        card.setPadding(dp(10), dp(14), dp(10), dp(10));
        for (int i = 0; i < cells.size(); i += 4) {
            LinearLayout r = row();
            for (int j = 0; j < 4; j++) {
                int idx = i + j;
                if (idx < cells.size()) r.addView(gameCell(cells.get(idx)), new LinearLayout.LayoutParams(0, -2, 1));
                else r.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
            }
            card.addView(r, mt(i == 0 ? 0 : 10));
        }
        if (games.isEmpty()) {
            TextView t = txt("Tambahkan game dengan tombol + lalu tap untuk bermain dengan Game Booster.", 12, SUB, false);
            t.setPadding(dp(8), dp(10), dp(8), dp(2));
            card.addView(t);
        }
        gameBox.addView(card);
    }

    private View gameCell(final String pkg) {
        LinearLayout c = col();
        c.setGravity(Gravity.CENTER_HORIZONTAL);
        c.setPadding(dp(2), dp(4), dp(2), dp(4));
        if (pkg.equals("+")) {
            android.widget.FrameLayout f = new android.widget.FrameLayout(this);
            f.setBackground(bg(CARD2, 16, 0));
            f.addView(new IconView(this).set(IconView.PLUS, BLUE, false), new android.widget.FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER));
            c.addView(f, new LinearLayout.LayoutParams(dp(56), dp(56)));
            TextView l = txt("Tambah", 11, SUB, false); l.setGravity(Gravity.CENTER); l.setPadding(0, dp(6), 0, 0);
            c.addView(l);
            c.setOnClickListener(v -> chooseGame());
            return c;
        }
        PackageManager pm = getPackageManager();
        ImageView iv = new ImageView(this);
        try { iv.setImageDrawable(pm.getApplicationIcon(pkg)); } catch (Exception ignored) { }
        iv.setClipToOutline(true);
        iv.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View v, Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), dp(15)); }
        });
        c.addView(iv, new LinearLayout.LayoutParams(dp(56), dp(56)));
        String label = pkg;
        try { label = String.valueOf(pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0))); } catch (Exception ignored) { }
        TextView l = txt(label, 11, TXT, false); l.setGravity(Gravity.CENTER); l.setSingleLine(true); l.setEllipsize(android.text.TextUtils.TruncateAt.END);
        l.setPadding(dp(2), dp(6), dp(2), 0);
        c.addView(l);
        final String fl = label;
        c.setOnClickListener(v -> playGame(pkg, fl));
        c.setOnLongClickListener(v -> {
            new AlertDialog.Builder(this).setTitle(fl).setItems(new String[]{"Buka profil optimasi", "Buka di jendela mengambang", "Hapus dari Game"}, (d, w) -> {
                if (w == 0) openGameProfile(pkg);
                else if (w == 1) { ArrayList<String> f = new ArrayList<>(); String raw = sp.getString("float_pkgs", ""); for (String x : raw.split(",")) if (!x.isEmpty()) f.add(x); if (!f.contains(pkg)) f.add(pkg); sp.edit().putString("float_pkgs", android.text.TextUtils.join(",", f)).apply(); Toast.makeText(this, "Ditambahkan ke tab JENDELA panel mengambang", Toast.LENGTH_SHORT).show(); }
                else { ArrayList<String> g = gamePkgs(); g.remove(pkg); saveGames(g); renderGames(); }
            }).show();
            return true;
        });
        return c;
    }

    private void chooseGame() {
        Toast.makeText(this, "Memuat daftar aplikasi di latar belakang…", Toast.LENGTH_SHORT).show();
        try {
            packageScanExecutor.execute(() -> {
                ArrayList<String> labels = new ArrayList<>(), pkgs = new ArrayList<>();
                try {
                    final PackageManager pm = getPackageManager();
                    List<ResolveInfo> candidates = pm.queryIntentActivities(
                            new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0);
                    Collections.sort(candidates, (a, b) -> String.CASE_INSENSITIVE_ORDER.compare(
                            a.loadLabel(pm).toString(), b.loadLabel(pm).toString()));
                    HashSet<String> have = new HashSet<>(gamePkgs());
                    for (ResolveInfo ri : candidates) {
                        String pkg = ri.activityInfo.packageName;
                        if (pkg.equals(getPackageName()) || pkgs.contains(pkg) || have.contains(pkg)) continue;
                        labels.add(ri.loadLabel(pm).toString());
                        pkgs.add(pkg);
                    }
                } catch (Throwable ignored) { }
                ui.post(() -> {
                    if (activityDestroyed || isFinishing()) return;
                    if (labels.isEmpty()) {
                        Toast.makeText(this, "Tidak ada aplikasi lain untuk ditambahkan", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    new AlertDialog.Builder(this).setTitle("Tambah game")
                            .setItems(labels.toArray(new String[0]), (d, which) -> {
                                ArrayList<String> games = gamePkgs();
                                if (!games.contains(pkgs.get(which))) games.add(pkgs.get(which));
                                saveGames(games);
                                renderGames();
                            }).setNegativeButton("Batal", null).show();
                });
            });
        } catch (java.util.concurrent.RejectedExecutionException ignored) {
            Toast.makeText(this, "Pemindaian aplikasi sedang dihentikan", Toast.LENGTH_SHORT).show();
        }
    }

    /** Tap game: boost RAM, kunci refresh rate sesuai pilihan, nyalakan panel mengambang, lalu buka game. */
    private void playGame(final String pkg, final String label) {
        if (sp.getBoolean("thermal_guard", false)) {
            Intent battery = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            float temp = battery == null ? 0 : battery.getIntExtra("temperature", 0) / 10f;
            if (temp >= 44f) { Toast.makeText(this, "Ditahan Penjaga suhu: " + temp + "°C", Toast.LENGTH_LONG).show(); return; }
        }
        sp.edit().putString("saved_game_package", pkg).putString("saved_game_name", label).apply();
        Toast.makeText(this, "Menyiapkan " + label + "…", Toast.LENGTH_SHORT).show();
        int t = sp.getInt("fps", -1);
        if (t >= 0) FpsEngine.apply(this, FpsEngine.pick(this, t));
        if (Settings.canDrawOverlays(this)) {
            sp.edit().putBoolean("service_enabled", true).apply();
            Intent hub = new Intent(this, FloatingService.class).putExtra("activation_label", label);
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(hub); else startService(hub);
        }
        new Thread(() -> {
            GameProfileActivity.applyForLaunch(getApplicationContext(), pkg);
            Boost.run(this, 0);
            ui.postDelayed(() -> {
                Intent li = getPackageManager().getLaunchIntentForPackage(pkg);
                if (li == null) { Toast.makeText(this, "Game tidak ditemukan", Toast.LENGTH_SHORT).show(); return; }
                startActivity(li);
            }, 300);
        }).start();
    }

    // ---------------------------------------------------------------- booster
    private void buildBooster(LinearLayout root) {
        LinearLayout c = card();
        c.setPadding(dp(18), dp(8), dp(18), dp(14));
        hubSwitchHolder = col();
        c.addView(hubSwitchHolder);
        renderHubSwitch();
        c.addView(switchRow("Penjaga suhu", "Menahan boost saat ponsel terlalu panas", "thermal_guard"));
        c.addView(switchRow("Layar tetap menyala", "Panel mengambang menjaga layar saat bermain", "awake"));
        c.addView(switchRow("Pulihkan panel setelah reboot", "Bubble aktif lagi tanpa menunggu Shizuku", "auto_start"));
        c.addView(touchRow());

        c.addView(txt("Frame rate", 15, TXT, true), mt(16));
        LinearLayout hz = row();
        liveHz = txt("-- Hz", 12, BLUE, true);
        hz.addView(txt("Terkunci saat ini  ", 12, SUB, false)); hz.addView(liveHz);
        c.addView(hz, mt(2));
        LinearLayout chips = row();
        fpsChips.clear();
        for (int i = 0; i < TARGETS.length; i++) {
            final int tgt = TARGETS[i];
            TextView t = txt(TARGET_NAMES[i], 13, TXT, true);
            t.setGravity(Gravity.CENTER); t.setPadding(0, dp(11), 0, dp(11));
            t.setOnClickListener(v -> setFps(tgt));
            fpsChips.add(t); chips.addView(t, w1(i == 0));
        }
        c.addView(chips, mt(10));
        paintFps();

        LinearLayout r = row();
        r.addView(shortcut("Voice changer", IconView.MIC, () -> { sp.edit().putInt("tab", 6).apply(); startHub(true); }), w1(true));
        r.addView(shortcut("GPU", IconView.GPU, () -> { sp.edit().putInt("tab", 7).apply(); startHub(true); }), w1(false));
        c.addView(r, mt(16));
        LinearLayout r2 = row();
        r2.addView(shortcut("Advanced System / Shizuku", IconView.SHIELD, () -> { sp.edit().putInt("tab", 9).apply(); startHub(true); }), new LinearLayout.LayoutParams(-1, -2));
        c.addView(r2, mt(8));
        root.addView(c);
    }

    private View shortcut(String label, int ic, Runnable a) {
        LinearLayout b = row(); b.setGravity(Gravity.CENTER);
        b.setPadding(dp(8), dp(13), dp(8), dp(13));
        b.setBackground(bg(CARD2, 18, 0));
        b.addView(icon(ic, 18, TXT));
        TextView t = txt(label, 13, TXT, true); t.setPadding(dp(8), 0, 0, 0);
        b.addView(t);
        b.setOnClickListener(v -> a.run());
        return b;
    }

    private void tint(Switch s) {
        int[][] st = {{android.R.attr.state_checked}, {}};
        s.setThumbTintList(new ColorStateList(st, new int[]{0xFF08080A, 0xFFB5B5BC}));
        s.setTrackTintList(new ColorStateList(st, new int[]{0xFFECECF0, 0xFF3A3A40}));
    }

    /** Touch Sensitivity Boost: ditulis langsung (tanpa buka Setelan Samsung). */
    private View touchRow() {
        LinearLayout r = row();
        r.setPadding(0, dp(12), 0, dp(4));
        LinearLayout t = col();
        t.addView(txt("Touch sensitivity boost", 15, TXT, true)); t.addView(txt("Menyalakan sensitivitas sentuh Samsung langsung dari sini", 12, SUB, false));
        r.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        final Switch s = new Switch(this); tint(s);
        s.setChecked(sp.getBoolean("touch_profile", false));
        final boolean[] guard = new boolean[1];
        s.setOnCheckedChangeListener((v, on) -> {
            if (guard[0]) return;
            TouchEngine.Result res = TouchEngine.apply(this, on, sp.getInt("touch_hold", 1));
            if (res.needWrite && !Settings.System.canWrite(this)) askWrite();
            sp.edit().putBoolean("touch_profile", on ? res.ok : !res.ok).apply();
            Toast.makeText(this, res.msg, Toast.LENGTH_LONG).show();
            if (!res.ok) { guard[0] = true; s.setChecked(!on); guard[0] = false; }
        });
        r.addView(s);
        return r;
    }

    private View switchRow(String title, String sub, final String key) {
        LinearLayout r = row();
        r.setPadding(0, dp(12), 0, dp(4));
        LinearLayout t = col();
        t.addView(txt(title, 15, TXT, true)); t.addView(txt(sub, 12, SUB, false));
        r.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        Switch s = new Switch(this); tint(s);
        s.setChecked(sp.getBoolean(key, "auto_start".equals(key)));
        s.setOnCheckedChangeListener((v, on) -> sp.edit().putBoolean(key, on).apply());
        r.addView(s);
        return r;
    }

    private void renderHubSwitch() {
        if (hubSwitchHolder == null) return;
        hubSwitchHolder.removeAllViews();
        LinearLayout r = row();
        r.setPadding(0, dp(8), 0, dp(4));
        LinearLayout t = col();
        t.addView(txt("Panel Game Booster", 15, TXT, true));
        t.addView(txt("Jendela mengambang dengan RAM, GPU, cache, voice", 12, SUB, false));
        r.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        Switch s = new Switch(this); tint(s);
        s.setChecked(FloatingService.running);
        s.setOnCheckedChangeListener((v, on) -> {
            if (on) startHub(false); else {
                sp.edit().putBoolean("service_enabled", false).apply();
                ServiceRecovery.cancelAll(this);
                stopService(new Intent(this, FloatingService.class));
            }
        });
        r.addView(s);
        hubSwitchHolder.addView(r);
    }

    private void startHub(boolean openPanel) {
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Izinkan 'Tampil di atas aplikasi lain', lalu coba lagi", Toast.LENGTH_LONG).show();
            go(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName())));
            renderHubSwitch();
            return;
        }
        sp.edit().putBoolean("service_enabled", true).apply();
        try {
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(new Intent(this, FloatingService.class).putExtra("open", openPanel));
            else startService(new Intent(this, FloatingService.class).putExtra("open", openPanel));
        } catch (RuntimeException e) {
            Toast.makeText(this, "Game Booster tidak dapat dimulai. Periksa izin panel mengambang dan pembatasan baterai.", Toast.LENGTH_LONG).show();
        }
        Toast.makeText(this, openPanel ? "Membuka panel…" : "Panel aktif. Tap bubble logo", Toast.LENGTH_LONG).show();
        moveTaskToBack(true);
    }

    // ---------------------------------------------------------------- fps
    private void paintFps() {
        int sel = sp.getInt("fps", -1);
        for (int i = 0; i < fpsChips.size(); i++) {
            boolean on = TARGETS[i] == sel || (TARGETS[i] == -1 && sel < 0);
            TextView t = fpsChips.get(i);
            t.setTextColor(on ? 0xFF08080A : SUB);
            t.setBackground(bg(on ? BLUE : CARD2, 16, 0));
        }
    }

    private void setFps(int target) {
        if (target == -1) { FpsEngine.reset(this); sp.edit().remove("fps").apply(); paintFps(); Toast.makeText(this, "Refresh rate otomatis", Toast.LENGTH_SHORT).show(); return; }
        int hz = FpsEngine.pick(this, target);
        if (!FpsEngine.apply(this, hz)) {
            askWrite();
            return;
        }
        sp.edit().putInt("fps", target).apply();
        paintFps();
        Toast.makeText(this, "Menerapkan " + hz + " Hz", Toast.LENGTH_SHORT).show();
    }

    // ---------------------------------------------------------------- optimize (langsung di dalam IMZYY)
    private volatile boolean optimizing;

    private void optimize() {
        if (optimizing) { Toast.makeText(this, "Sedang mengoptimalkan…", Toast.LENGTH_SHORT).show(); return; }
        optimizing = true;
        optTitle.setText("Mengoptimalkan…"); optSub.setText("RAM diperiksa • cache Game Turbo tetap aman");
        new Thread(() -> {
            final OptimizeEngine.Report rep = OptimizeEngine.run(this, line -> ui.post(() -> optSub.setText(line)));
            ui.post(() -> { optimizing = false; Toast.makeText(this, rep.summary, Toast.LENGTH_LONG).show(); refresh(); });
        }).start();
    }

    // ---------------------------------------------------------------- permission center
    private boolean hasUsage() {
        try {
            AppOpsManager ops = (AppOpsManager) getSystemService(APP_OPS_SERVICE);
            return ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, android.os.Process.myUid(), getPackageName()) == AppOpsManager.MODE_ALLOWED;
        } catch (Exception e) { return false; }
    }

    /**
     * Permission requests are feature-scoped. No bulk wizard and no permission prompts at launch.
     * Microphone, DND, storage-management and display-write access are requested only when the
     * user explicitly opens the feature that needs them.
     */
    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        renderPerms();
    }

    private void renderPerms() {
        if (permBox == null) return;
        permBox.removeAllViews();
        TextView note = txt("IZIN FITUR • DIMINTA SAAT DIPAKAI, BUKAN SEKALIGUS", 9, SUB, true);
        note.setPadding(dp(10), dp(10), dp(10), dp(10));
        permBox.addView(note);
        perm("Panel mengambang", "Hanya untuk menampilkan bubble dan jendela Game Turbo", Settings.canDrawOverlays(this),
                () -> go(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName()))));
        perm("Pemindaian aplikasi / cache", "Usage Access untuk membaca daftar dan ukuran cache", hasUsage(),
                () -> go(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)));
        perm("Shizuku Advanced Mode", "Opsional: Game Mode, cache per aplikasi, dan perintah sistem", ShizukuEngine.hasPermission(), () -> {
            sp.edit().putInt("tab", 9).apply();
            startHub(true);
        });
        TextView footer = txt("Mikrofon, DND, dan ubah setelan layar hanya diminta saat fitur terkait dipakai. Cache aplikasi lain memakai Usage Access + Shizuku per paket; cache Game Turbo selalu dikecualikan.", 9, SUB, false);
        footer.setPadding(dp(10), dp(10), dp(10), dp(10));
        permBox.addView(footer);
    }

    private void perm(String title, String sub, boolean granted, Runnable action) {
        LinearLayout r = row();
        r.setPadding(dp(12), dp(12), dp(12), dp(12));
        LinearLayout t = col();
        t.addView(txt(title, 14, TXT, true));
        t.addView(txt(sub, 11, SUB, false));
        r.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        TextView st = txt(granted ? "Aktif" : "Buka", 12, granted ? OK : BLUE, true);
        r.addView(st);
        if (!granted) r.setOnClickListener(v -> action.run());
        permBox.addView(r);
    }

    // ---------------------------------------------------------------- lifecycle / refresh
    @Override protected void onResume() {
        super.onResume();
        meter.start(liveHz);
        if (sp != null && detectedBox != null) {
            renderDetectedGames(new ArrayList<>(detectedGames));
            scanDetectedGamesAsync(false, false);
        }
        renderPerms(); renderGames(); renderHubSwitch(); paintFps();
        ui.post(tick);
    }

    @Override protected void onPause() { super.onPause(); meter.stop(); ui.removeCallbacks(tick); }

    @Override protected void onDestroy() {
        activityDestroyed = true;
        packageScanGeneration++;
        packageScanExecutor.shutdownNow();
        super.onDestroy();
    }

    private void refresh() {
        android.app.ActivityManager.MemoryInfo mi = Boost.mem(this);
        int used = (int) (100 - mi.availMem * 100 / Math.max(1, mi.totalMem));
        tRam.setText(used + "%"); tRam.setTextColor(used > 85 ? BAD : used > 70 ? WARN : TXT);
        StatFs sf = new StatFs(Environment.getDataDirectory().getPath());
        tSto.setText(String.format(Locale.US, "%d GB bebas", sf.getAvailableBytes() >> 30));
        Intent b = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (b != null) {
            float t = b.getIntExtra("temperature", 0) / 10f;
            tBat.setText(b.getIntExtra("level", 0) * 100 / Math.max(1, b.getIntExtra("scale", 100)) + "%");
            tTemp.setText(t + "°C"); tTemp.setTextColor(t >= 42 ? BAD : t >= 38 ? WARN : TXT);
        }
        liveHz.setText(Math.round(FpsEngine.current(this)) + " Hz");
        long last = sp.getLong("last_opt", 0);
        if (optimizing) return;
        if (last == 0) {
            optTitle.setText("Ponsel belum di-boost"); optSub.setText("KNOX SIAP DIAKTIFKAN");
            optIcon.setColor(WARN, false);
        } else {
            long m = Math.max(0, (System.currentTimeMillis() - last) / 60000);
            optTitle.setText("KNOX BOOSTED");
            String info = sp.getString("last_opt_info", "");
            optSub.setText((m < 1 ? "Baru saja" : m + " menit yang lalu") + (info.isEmpty() ? "" : " • " + info));
            optIcon.setColor(BLUE, false);
        }
    }
}
