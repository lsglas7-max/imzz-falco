package com.imzyyknox.gameturbo;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.AppOpsManager;
import android.app.NotificationManager;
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
import android.os.PowerManager;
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
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED && !sp.getBoolean("notification_prompted", false)) {
            sp.edit().putBoolean("notification_prompted", true).apply();
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1);
        }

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

        TextView foot = txt("IMZYY KNOX  •  v9.1  •  " + AndroidDeviceInfo.label().toUpperCase(Locale.ROOT), 10, 0xFF6E6E75, false);
        foot.setGravity(Gravity.CENTER);
        foot.setPadding(0, dp(26), 0, 0);
        root.addView(foot);

        sv.addView(root, new ScrollView.LayoutParams(-1, -2));
        screen.addView(sv, new android.widget.FrameLayout.LayoutParams(-1, -1));
        setContentView(screen);
        galaxyBackground.post(() -> spinGalaxy(galaxyBackground));
        ArrayList<GameDetector.Game> detected = GameDetector.detect(this);
        GameDetector.mergeIntoGameList(this, detected);
        renderGames(); renderDetectedGames(); renderPerms();
    }

    private void renderDetectedGames() {
        if (detectedBox == null) return;
        detectedBox.removeAllViews();
        ArrayList<GameDetector.Game> found = GameDetector.detect(this);
        LinearLayout header = row();
        TextView count = txt(found.size() + " game / launcher terdeteksi", 12, SUB, true);
        header.addView(count, new LinearLayout.LayoutParams(0, -2, 1));
        TextView scan = txt("SCAN ULANG", 9, TXT, true);
        scan.setPadding(dp(10), dp(8), dp(10), dp(8)); scan.setBackground(bg(CARD2, 12, 0));
        scan.setOnClickListener(v -> {
            ArrayList<GameDetector.Game> fresh = GameDetector.detect(this);
            GameDetector.mergeIntoGameList(this, fresh);
            renderGames(); renderDetectedGames();
            Toast.makeText(this, fresh.size() + " aplikasi Minecraft / launcher ditemukan", Toast.LENGTH_SHORT).show();
        });
        header.addView(scan); detectedBox.addView(header);
        if (found.isEmpty()) {
            LinearLayout empty = card();
            empty.addView(txt("Belum ada Minecraft atau launcher yang cocok. Instal aplikasi lalu tekan SCAN ULANG.", 11, SUB, false));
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

    private void saveGames(List<String> l) { sp.edit().putString("game_pkgs", android.text.TextUtils.join(",", l)).putString("saved_game_package", l.isEmpty() ? "" : l.get(0)).apply(); }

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
        final PackageManager pm = getPackageManager();
        List<ResolveInfo> apps = pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0);
        Collections.sort(apps, (a, b) -> String.CASE_INSENSITIVE_ORDER.compare(a.loadLabel(pm).toString(), b.loadLabel(pm).toString()));
        final ArrayList<String> labels = new ArrayList<>(), pkgs = new ArrayList<>();
        HashSet<String> have = new HashSet<>(gamePkgs());
        for (ResolveInfo ri : apps) {
            String p = ri.activityInfo.packageName;
            if (p.equals(getPackageName()) || pkgs.contains(p) || have.contains(p)) continue;
            labels.add(ri.loadLabel(pm).toString()); pkgs.add(p);
        }
        if (labels.isEmpty()) { Toast.makeText(this, "Tidak ada aplikasi lain untuk ditambahkan", Toast.LENGTH_SHORT).show(); return; }
        new AlertDialog.Builder(this).setTitle("Tambah game").setItems(labels.toArray(new String[0]), (d, which) -> {
            ArrayList<String> g = gamePkgs(); g.add(pkgs.get(which)); saveGames(g); renderGames();
        }).setNegativeButton("Batal", null).show();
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
            Toast.makeText(this, "Game Booster tidak dapat dimulai. Periksa izin notifikasi dan baterai.", Toast.LENGTH_LONG).show();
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
        optTitle.setText("Mengoptimalkan…"); optSub.setText("RAM dan cache dibersihkan langsung");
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

    // ---------------------------------------------------------------- wizard izin: sekali jalan, masing-masing sekali
    private static final String[] WIZ = {"overlay", "write", "usage", "allfiles", "cleaner", "dnd", "battery", "mic", "notif"};

    private boolean wizGranted(String k) {
        switch (k) {
            case "overlay": return Settings.canDrawOverlays(this);
            case "write": return Settings.System.canWrite(this);
            case "usage": return hasUsage();
            case "allfiles": return Build.VERSION.SDK_INT < 30 || Environment.isExternalStorageManager();
            case "cleaner": return CleanerService.enabled();
            case "dnd": return ((NotificationManager) getSystemService(NOTIFICATION_SERVICE)).isNotificationPolicyAccessGranted();
            case "battery": return ((PowerManager) getSystemService(POWER_SERVICE)).isIgnoringBatteryOptimizations(getPackageName());
            case "mic": return checkSelfPermission("android.permission.RECORD_AUDIO") == PackageManager.PERMISSION_GRANTED;
            case "notif": return Build.VERSION.SDK_INT < 33 || checkSelfPermission("android.permission.POST_NOTIFICATIONS") == PackageManager.PERMISSION_GRANTED;
            default: return true;
        }
    }

    private void wizLaunch(String k) {
        Uri pkg = Uri.parse("package:" + getPackageName());
        switch (k) {
            case "overlay": go(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, pkg)); break;
            case "write": go(new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, pkg)); break;
            case "usage": go(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)); break;
            case "allfiles": go(new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, pkg)); break;
            case "cleaner":
                if (CleanerService.enableViaSecure(this)) ui.postDelayed(this::wizardNext, 900);
                else go(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
                break;
            case "dnd": go(new Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)); break;
            case "battery": go(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkg)); break;
            case "mic": requestPermissions(new String[]{"android.permission.RECORD_AUDIO"}, 2); break;
            case "notif": requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1); break;
            default: break;
        }
    }

    private void wizardStart() {
        sp.edit().putBoolean("wiz_active", true).apply();
        wizardNext();
    }

    /** REFRESH: lupakan catatan "sudah diminta" lalu cek ulang status. */
    private void wizardRefresh() {
        Perm.resetAll(this);
        sp.edit().putBoolean("wiz_active", false).apply();
        renderPerms();
        Toast.makeText(this, "Izin dicek ulang", Toast.LENGTH_SHORT).show();
    }

    /** Minta izin berikutnya yang belum aktif dan belum pernah diminta. Dipanggil lagi tiap kembali dari Pengaturan. */
    private void wizardNext() {
        if (!sp.getBoolean("wiz_active", false)) return;
        for (String k : WIZ) {
            if (wizGranted(k) || sp.getBoolean("wiz_" + k, false)) continue;
            sp.edit().putBoolean("wiz_" + k, true).apply();
            wizLaunch(k);
            return;
        }
        sp.edit().putBoolean("wiz_active", false).apply();
        renderPerms();
        Toast.makeText(this, "Semua izin sudah diminta sekali. Tidak akan diminta lagi.", Toast.LENGTH_LONG).show();
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        renderPerms();
        ui.postDelayed(this::wizardNext, 300);
    }

    private void renderPerms() {
        if (permBox == null) return;
        permBox.removeAllViews();
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        boolean all = true;
        for (String k : WIZ) if (!wizGranted(k)) { all = false; break; }
        perm("Aktifkan semua izin sekaligus", "Diminta berurutan, masing-masing hanya SEKALI", all, this::wizardStart);
        perm("Refresh izin", "Cek ulang status, izin yang kurang bisa diminta sekali lagi", false, this::wizardRefresh);
        perm("Tampil di atas aplikasi lain", "Panel mengambang", Settings.canDrawOverlays(this), () -> go(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName()))));
        perm("Ubah setelan sistem", "Kunci refresh rate layar", Settings.System.canWrite(this), () -> go(new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:" + getPackageName()))));
        perm("Akses penggunaan (pemindaian)", "Daftar aplikasi aktif dan ukuran cache", hasUsage(), () -> go(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)));
        perm("IMZYY Cleaner (Aksesibilitas)", "Clear cache dan force stop per aplikasi", CleanerService.enabled(), () -> go(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        perm("Jangan ganggu", "DND saat bermain", nm.isNotificationPolicyAccessGranted(), () -> go(new Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)));
        perm("Akses semua file", "Bersihkan cache tuntas (dialog sistem)", wizGranted("allfiles"), () -> wizLaunch("allfiles"));
        perm("Mikrofon", "Voice changer", checkSelfPermission("android.permission.RECORD_AUDIO") == PackageManager.PERMISSION_GRANTED, () -> requestPermissions(new String[]{"android.permission.RECORD_AUDIO"}, 2));
        perm("Shizuku Advanced Mode", "Android Game Mode dan kontrol yang diizinkan shell", ShizukuEngine.hasPermission(), () -> { sp.edit().putInt("tab", 9).apply(); startHub(true); });
        perm("Tanpa batasan baterai", "Panel tidak mudah dimatikan sistem", pm.isIgnoringBatteryOptimizations(getPackageName()), () -> go(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + getPackageName()))));
    }

    private void perm(String title, String sub, boolean granted, Runnable a) {
        LinearLayout r = row();
        r.setPadding(dp(12), dp(12), dp(12), dp(12));
        LinearLayout t = col();
        t.addView(txt(title, 14, TXT, true)); t.addView(txt(sub, 11, SUB, false));
        r.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        TextView st = txt(granted ? "Aktif" : "Aktifkan", 12, granted ? OK : BLUE, true);
        r.addView(st);
        if (!granted) r.setOnClickListener(v -> a.run());
        permBox.addView(r);
    }

    // ---------------------------------------------------------------- lifecycle / refresh
    @Override protected void onResume() {
        super.onResume();
        meter.start(liveHz);
        if (sp != null && detectedBox != null) {
            ArrayList<GameDetector.Game> detected = GameDetector.detect(this);
            GameDetector.mergeIntoGameList(this, detected);
            renderDetectedGames();
        }
        renderPerms(); renderGames(); renderHubSwitch(); paintFps();
        ui.postDelayed(this::wizardNext, 500);
        ui.post(tick);
    }

    @Override protected void onPause() { super.onPause(); meter.stop(); ui.removeCallbacks(tick); }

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
        if (CleanerService.pending() > 0 || optimizing) return;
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
