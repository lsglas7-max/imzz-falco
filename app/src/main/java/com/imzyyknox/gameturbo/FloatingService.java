package com.imzyyknox.gameturbo;

import android.animation.ValueAnimator;
import android.animation.ObjectAnimator;
import android.view.animation.LinearInterpolator;
import android.app.ActivityManager;
import android.app.ActivityOptions;
import android.app.AlarmManager;
import android.app.AppOpsManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.app.usage.StorageStats;
import android.app.usage.StorageStatsManager;
import android.app.usage.UsageStats;
import android.app.usage.UsageStatsManager;
import android.app.usage.UsageEvents;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.content.res.ColorStateList;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;

import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.PowerManager;
import android.os.SystemClock;
import android.os.storage.StorageManager;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.CheckBox;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import java.io.File;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Map;
import rikka.shizuku.Shizuku;

/**
 * IMZYY KNOX Game Turbo v9.1.4 - floating performance hub monokrom dengan navigasi vertikal. Semua fitur jalan langsung dari sini.
 * Posisi bubble dan panel selalu sinkron dan tersimpan (tidak balik ke posisi lama),
 * dan hub dibuat hemat RAM supaya tidak di-kill / reload.
 */
public class FloatingService extends Service {
    static boolean running;
    private static FloatingService inst;
    private static final ArrayList<String> LOG = new ArrayList<>();

    // Palet monokrom: hitam, putih, abu-abu.
    private static final int CY = 0xFFF4F4F6, BL = 0xFFC8C8CE, PU = 0xFF86868E, OK = 0xFFFFFFFF, WARN = 0xFFBDBDC4, BAD = 0xFFE5E5E8, MUTE = 0xFF8B8B93;
    private static final int TXT = 0xFFF4F4F6, DARK = 0xFF050505, ACC = 0xFFFFFFFF;
    private static final int[] TARGETS = {10, 30, 60, 90, 0};
    private static final int[] TAB_ICON = {IconView.BOLT, IconView.FPS, IconView.STYLE, IconView.TOOLS, IconView.FLOAT, IconView.CACHE, IconView.MIC, IconView.GPU, IconView.PING, IconView.SHIELD, IconView.INFO};
    private static final String[] TAB_NAME = {"HOME", "FPS", "PIXEL", "TOOLS", "JENDELA", "CACHE", "VOICE", "GPU", "NET", "SYSTEM"};
    private static final int TAB_APPS = 4, TAB_CACHE = 5, TAB_NET = 8, TAB_SYSTEM = 9, TAB_INFO = 10;
    private static final long MIN_CACHE_BYTES = 64L * 1024;
    private static final String[] GPU_NAMES = {"AUTO", "PERFORMA", "SEIMBANG", "HEMAT"};

    private WindowManager wm;
    private SharedPreferences sp;
    /** Handler penjaga: error di dalam tugas yang dijadwalkan dicatat, bukan mematikan proses floating. */
    private final Handler ui = new Handler(Looper.getMainLooper()) {
        @Override public void dispatchMessage(Message msg) {
            try { super.dispatchMessage(msg); }
            catch (Throwable error) { CrashGuard.record(FloatingService.this, "ui-task", error); }
        }
    };
    private final FpsEngine.Meter meter = new FpsEngine.Meter();
    private WindowManager.LayoutParams bp, pp;
    private View bubble;
    private View pixelOverlay;
    private View activationBanner;
    private View arcadeFxBubble, arcadeFxMenu, arcadeFxBurst, arcadeFxWhip;
    private WindowManager.LayoutParams fxParams, fxWhipParams;
    private ObjectAnimator galaxyBubbleRotation;
    private ImageView galaxyBubbleImage;
    private ArcadeSoundEngine arcadeSounds;
    private TextView status;
    private LinearLayout panel;
    private FrameLayout content;
    private final ArrayList<LinearLayout> navItems = new ArrayList<>();
    private final ArrayList<TextView> fpsBtns = new ArrayList<>();
    private final ArrayList<TextView> toggles = new ArrayList<>();
    private TextView tRam, tBat, tTemp, tTherm, tHz, tCpu, tGpu, tGameFps;
    private HomeSparklineView sparkCpu, sparkGpu;
    private PerformanceMonitorView performanceMonitor;
    private WindowManager.LayoutParams performanceMonitorParams;
    private View monitorSetupOverlay;
    private final SystemMonitorEngine systemMonitor = new SystemMonitorEngine();
    private volatile boolean monitorSampleBusy;
    private volatile String lastDetectedGamePackage = "";
    private volatile String lastFpsPackage = "";
    private volatile int lastGameFps = -1;
    private volatile boolean lowMemoryMode;
    private volatile long lastGameFpsQueryAt;
    private SystemMonitorEngine.Sample lastMonitorSample;
    private View barFill, barRest;
    private LinearLayout appList, logBox;
    private TextView gpuName, gpuSub, optLine;
    private final VoiceEngine voice = new VoiceEngine();
    private float customPitch = 1.0f;
    private final ArrayList<TextView> fxChips = new ArrayList<>();
    private int micFor; // 0 = izin saja, 1 = rekam, 2 = LIVE
    private TextView netLine, netSub;
    private volatile boolean netBusy, sysCleaning;
    private volatile long sysBefore = -1;
    private TextView appSummary, shizukuState, gameModeResult, localModeResult, renderModeResult;
    private int curTab = 0, tickCount = 0, scanGen = 0;
    private boolean loadingApps = false;
    private boolean foregroundReady;
    private final ArrayList<AppRow> lastRows = new ArrayList<>();
    private final Shizuku.OnBinderReceivedListener shizukuBinderReceived = () -> ui.post(() -> { refreshShizukuState(); hardenSelfAsync(false); });
    private final Shizuku.OnBinderDeadListener shizukuBinderDead = () -> ui.post(this::refreshShizukuState);
    private final Shizuku.OnRequestPermissionResultListener shizukuPermissionListener = (requestCode, grantResult) -> ui.post(() -> {
        if (requestCode == ShizukuEngine.REQUEST_CODE) {
            refreshShizukuState();
            status(grantResult == PackageManager.PERMISSION_GRANTED ? "Shizuku diizinkan" : "Izin Shizuku ditolak", grantResult == PackageManager.PERMISSION_GRANTED ? OK : WARN);
            if (grantResult == PackageManager.PERMISSION_GRANTED) hardenSelfAsync(false);
        }
    });

    private static class AppRow {
        String label, pkg; long cache; long last;
        AppRow(String l, String p, long c, long t) { label = l; pkg = p; cache = c; last = t; }
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            try {
                tickCount++;
                refresh();
                refreshWritePermissionBanner();
                if ((curTab == TAB_APPS || curTab == TAB_CACHE) && tickCount % 10 == 0 && !cacheJobRunning) reloadApps();
            } catch (Throwable error) { CrashGuard.record(FloatingService.this, "tick", error); }
            ui.postDelayed(this, 2000);
        }
    };
    private final Runnable overlayWatchdog = new Runnable() {
        @Override public void run() {
            if (!running) return;
            if (!Settings.canDrawOverlays(FloatingService.this)) {
                ui.postDelayed(this, 8000);
                return;
            }
            try {
            if (sp.getBoolean("pixel_overlay", false) && (pixelOverlay == null || !pixelOverlay.isAttachedToWindow())) showPixelOverlay();
            // FX is restored only after an explicit user action. Never create FX views
            // simply because the floating service was started or recovered.
            boolean fxUserEnabled = sp.getBoolean("fx_manual_opt_in", false)
                    && sp.getBoolean("fx_enabled", false)
                    && !sp.getBoolean("fx_hidden", true);
            if (fxUserEnabled && (arcadeFxBubble == null || !arcadeFxBubble.isAttachedToWindow())) showArcadeFxBubble();
            if (fxUserEnabled && sp.getBoolean("fx_whip_visible", false)
                    && !sp.getBoolean("fx_whip_user_hidden", true)
                    && (arcadeFxWhip == null || !arcadeFxWhip.isAttachedToWindow()))
                showArcadeFxWhip(sp.getInt("fx_skin", 0), false);
            if (sp.getBoolean("monitor_overlay_enabled", false)
                    && (performanceMonitor == null || !performanceMonitor.isAttachedToWindow())) showPerformanceMonitorOverlay();
            if (panel != null && !panel.isAttachedToWindow()) {
                panel = null; pp = null; content = null; status = null;
                navItems.clear();
                showBubble();
                if (sp.getBoolean("panel_open", false)) ui.postDelayed(FloatingService.this::openPanel, 350);
            } else if (panel == null && (bubble == null || !bubble.isAttachedToWindow())) {
                showBubble();
            }
            } catch (Throwable error) { CrashGuard.record(FloatingService.this, "overlay-watchdog", error); }
            ui.postDelayed(this, 4500);
        }
    };
    private final Runnable foregroundGameMonitor = new Runnable() {
        @Override public void run() {
            if (!running) return;
            boolean awake = screenOn();
            try { if (awake) detectForegroundGame(); }
            catch (Throwable error) { CrashGuard.record(FloatingService.this, "game-monitor", error); }
            ui.postDelayed(this, awake ? 2800L : 8000L);
        }
    };

    private final Runnable performanceSampler = new Runnable() {
        @Override public void run() {
            if (!running) return;
            final boolean wanted = (performanceMonitor != null && performanceMonitor.isAttachedToWindow())
                    || (panel != null && curTab == 0);
            if (wanted && screenOn() && !monitorSampleBusy) {
                monitorSampleBusy = true;
                new Thread(() -> {
                    SystemMonitorEngine.Sample sample;
                    try {
                        sample = systemMonitor.read(FloatingService.this);
                        ActivityManager.MemoryInfo memory = new ActivityManager.MemoryInfo();
                        ActivityManager am = (ActivityManager) getSystemService(ACTIVITY_SERVICE);
                        if (am != null) am.getMemoryInfo(memory);
                        lowMemoryMode = memory.lowMemory || memory.availMem < Math.max(96L * 1024L * 1024L, memory.threshold);

                        String pkg = lastDetectedGamePackage;
                        boolean gameInForeground = pkg != null && !pkg.isEmpty();
                        if (!gameInForeground) pkg = sp.getString("saved_game_package", "");
                        if (pkg == null) pkg = "";
                        if (!pkg.equals(lastFpsPackage)) {
                            lastFpsPackage = pkg;
                            lastGameFps = -1;
                            lastGameFpsQueryAt = 0L;
                        }
                        long now = SystemClock.elapsedRealtime();
                        // Sample only the recognized foreground game. A saved profile while HOME
                        // is visible must not be mistaken for a live game frame stream.
                        if (pkg.isEmpty()) {
                            lastGameFps = -1;
                            sample.gameFpsStatus = "PILIH GAME";
                        } else if (!gameInForeground) {
                            lastGameFps = -1;
                            sample.gameFpsStatus = "BUKA GAME";
                        } else if (!ShizukuEngine.hasPermission()) {
                            lastGameFps = -1;
                            sample.gameFpsStatus = "IZIN SHIZUKU";
                        } else if (lowMemoryMode) {
                            sample.gameFpsStatus = "RAM GUARD";
                        } else {
                            if (now - lastGameFpsQueryAt >= 5000L) {
                                lastGameFpsQueryAt = now;
                                try { lastGameFps = ShizukuEngine.queryGameFps(pkg); }
                                catch (Throwable ignored) { lastGameFps = -1; }
                            }
                            sample.gameFpsStatus = lastGameFps >= 0 ? "LIVE" : "RENDERER";
                        }
                        sample.gameFps = lastGameFps;
                    } catch (Throwable error) {
                        sample = new SystemMonitorEngine.Sample();
                        sample.gameFps = -1;
                        sample.gameFpsStatus = "ERROR";
                    }
                    final SystemMonitorEngine.Sample result = sample;
                    ui.post(() -> {
                        monitorSampleBusy = false;
                        if (arcadeFxWhip instanceof EnergyRibbonView) {
                            ((EnergyRibbonView) arcadeFxWhip).setLowMemoryMode(lowMemoryMode);
                        }
                        applyPerformanceSample(result);
                    });
                }, "knox-live-monitor").start();
            }
            ui.postDelayed(this, !wanted ? 4000L : lowMemoryMode ? 2800L : 1100L);
        }
    };

    private final BroadcastReceiver orientationReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) { ui.postDelayed(FloatingService.this::reflow, 150); }
    };

    private boolean screenOn() {
        try {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            return pm == null || pm.isInteractive();
        } catch (Throwable ignored) { return true; }
    }

    private volatile boolean hardening;

    /** Anti-mati lewat Shizuku: bebas dari pembatasan baterai/background. Otomatis tiap 6 jam, atau paksa dari tombol. */
    private void hardenSelfAsync(final boolean force) {
        if (!ShizukuEngine.hasPermission()) {
            if (force) { status("Anti-mati butuh Shizuku • izinkan dulu", WARN); requestShizukuPermission(); }
            return;
        }
        long last = sp.getLong("harden_at", 0L);
        if (!force && System.currentTimeMillis() - last < 6L * 3600L * 1000L) return;
        if (hardening) return;
        hardening = true;
        new Thread(() -> {
            boolean ok;
            String detail;
            try {
                ShizukuEngine.Result result = ShizukuEngine.hardenSelf(getPackageName());
                ok = result.isSuccess();
                detail = result.message();
            } catch (Throwable error) {
                ok = false;
                detail = error.getClass().getSimpleName();
            }
            final boolean success = ok;
            final String message = detail;
            if (success) sp.edit().putLong("harden_at", System.currentTimeMillis()).apply();
            hardening = false;
            ui.post(() -> {
                addLog(success ? "Anti-mati aktif: Doze allowlist, background bebas, bucket aktif" : "Anti-mati gagal: " + message);
                if (force) status(success ? "Anti-mati aktif • KNOX bebas dari pembatasan baterai" : "Anti-mati gagal: " + message, success ? OK : WARN);
            });
        }, "knox-harden").start();
    }

    /** One-time upgrade migration: legacy builds defaulted FX to enabled, which made
     * the whip appear whenever the floating service started. New builds require opt-in. */
    private void migrateFxToExplicitOptIn() {
        if (sp == null || sp.getBoolean("fx_startup_opt_in_migrated_v1", false)) return;
        sp.edit()
                .putBoolean("fx_manual_opt_in", false)
                .putBoolean("fx_enabled", false)
                .putBoolean("fx_hidden", true)
                .putBoolean("fx_whip_visible", false)
                .putBoolean("fx_whip_user_hidden", true)
                .putBoolean("fx_startup_opt_in_migrated_v1", true)
                .apply();
    }

    // ------------------------------------------------------------ lifecycle
    @Override public void onCreate() {
        super.onCreate();
        running = true; inst = this;
        sp = getSharedPreferences("turbo", MODE_PRIVATE);
        ServiceRecovery.cancel(this);
        curTab = sp.getInt("tab", 0);
        // Service overlay tidak meminta tipe microphone sampai pengguna menekan LIVE/REC.
        // Ini membuat pemulihan setelah boot tidak melanggar aturan microphone foreground-service.
        if (!foreground(false)) {
            Log.e("KnoxTurbo", "Unable to enter foreground state; overlay startup aborted");
            ServiceRecovery.scheduleRetryAfterFailure(this);
            stopSelf();
            return;
        }
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        Shizuku.addRequestPermissionResultListener(shizukuPermissionListener);
        Shizuku.addBinderReceivedListener(shizukuBinderReceived);
        Shizuku.addBinderDeadListener(shizukuBinderDead);
        try { arcadeSounds = new ArcadeSoundEngine(this); } catch (Throwable ignored) { arcadeSounds = null; }
        IntentFilter cfg = new IntentFilter(Intent.ACTION_CONFIGURATION_CHANGED);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(orientationReceiver, cfg, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(orientationReceiver, cfg);
        if (sp.getBoolean("battery_profile", false)) ProfileEngine.batteryBalance(this, true);
        else if (sp.getBoolean("net_boost", false)) NetEngine.lockOn(this);
        if (!Settings.canDrawOverlays(this)) { stopSelf(); return; }
        migrateFxToExplicitOptIn();
        if (sp.getBoolean("pixel_overlay", false)) showPixelOverlay();
        showBubble();
        // FX is intentionally not started here. The user must tap TAMPILKAN FX.
        // The watchdog only restores FX after that explicit opt-in has been saved.
        if (sp.getBoolean("monitor_overlay_enabled", false)) showPerformanceMonitorOverlay();
        ServiceRecovery.scheduleWatchdog(this);
        ui.postDelayed(overlayWatchdog, 4500);
        ui.postDelayed(() -> hardenSelfAsync(false), 3500);
        ui.postDelayed(foregroundGameMonitor, 2800);
        ui.post(performanceSampler);
        if (sp.getBoolean("panel_open", false) && Settings.canDrawOverlays(this)) ui.postDelayed(this::openPanel, 300);
    }

    @Override public int onStartCommand(Intent i, int flags, int id) {
        if (i != null && "STOP".equals(i.getAction())) {
            sp.edit().putBoolean("panel_open", false).putBoolean("service_enabled", false).apply();
            ServiceRecovery.cancelAll(this);
            stopSelf();
            return START_NOT_STICKY;
        }
        if (!Settings.canDrawOverlays(this)) { stopSelf(); return START_NOT_STICKY; }
        sp.edit().putBoolean("service_enabled", true).apply();
        ServiceRecovery.scheduleWatchdog(this);
        if (!foregroundReady && !foreground(false)) {
            ServiceRecovery.scheduleRetryAfterFailure(this);
            return START_NOT_STICKY;
        }
        // Reset a prior recovery failure only after the service has stayed healthy for a while.
        ui.removeCallbacks(recoveryHealthy);
        ui.postDelayed(recoveryHealthy, 60000L);
        if (bubble == null || !bubble.isAttachedToWindow()) ui.post(this::showBubble);
        // Apply the selected game's local profile even when this service already existed.
        ui.post(this::applyAwake);
        if (sp.getBoolean("net_boost", false)) NetEngine.lockOn(this); else NetEngine.lockOff();
        if (i != null) {
            String activatedFor = i.getStringExtra("activation_label");
            if (activatedFor != null && !activatedFor.trim().isEmpty()) ui.postDelayed(() -> showBottomBanner(activatedFor), 350);
        }
        if (i != null && (i.getBooleanExtra("open", false) || "OPEN_PANEL".equals(i.getAction()))) {
            curTab = sp.getInt("tab", 0);
            ui.post(() -> { if (panel == null) openPanel(); else showTab(curTab); });
        }
        return START_STICKY;
    }

    private final Runnable recoveryHealthy = () -> ServiceRecovery.resetFailures(FloatingService.this);

    @Override public void onTaskRemoved(Intent rootIntent) {
        // A foreground service should outlive the launcher task. This alarm is a fallback
        // for OEMs that tear the service down when the task is swiped away.
        ServiceRecovery.schedule(this, 6000L);
        super.onTaskRemoved(rootIntent);
    }

    @Override public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        lowMemoryMode = level >= TRIM_MEMORY_RUNNING_LOW;
        if (arcadeFxWhip instanceof EnergyRibbonView) {
            ((EnergyRibbonView) arcadeFxWhip).setLowMemoryMode(lowMemoryMode);
        }
        // Reduce transient UI work first; do not kill games or clear app data to chase RAM.
        if (level >= TRIM_MEMORY_RUNNING_CRITICAL) {
            View burst = arcadeFxBurst;
            arcadeFxBurst = null;
            if (burst != null) try { if (burst.isAttachedToWindow()) wm.removeView(burst); } catch (Throwable ignored) { }
        }
        if (level >= TRIM_MEMORY_BACKGROUND || level == TRIM_MEMORY_RUNNING_CRITICAL) {
            lastRows.clear(); lastRows.trimToSize();
            scanGen++; loadingApps = false;
            if (panel == null) meter.stop();
        }
    }

    @Override public void onLowMemory() {
        super.onLowMemory();
        lowMemoryMode = true;
        if (arcadeFxWhip instanceof EnergyRibbonView) {
            ((EnergyRibbonView) arcadeFxWhip).setLowMemoryMode(true);
        }
        lastRows.clear();
        scanGen++;
        loadingApps = false;
        View burst = arcadeFxBurst;
        arcadeFxBurst = null;
        if (burst != null) try { if (burst.isAttachedToWindow()) wm.removeView(burst); } catch (Throwable ignored) { }
    }

    @Override public void onDestroy() {
        if (foregroundReady && ServiceRecovery.shouldRun(this)) ServiceRecovery.scheduleRetryAfterFailure(this);
        running = false; inst = null;
        ui.removeCallbacks(recoveryHealthy);
        ui.removeCallbacks(foregroundGameMonitor);
        ui.removeCallbacks(performanceSampler);
        removePerformanceMonitorOverlay(false);
        removePixelOverlay();
        removeActivationBanner();
        removeArcadeFxViews();
        if (galaxyBubbleRotation != null) { galaxyBubbleRotation.cancel(); galaxyBubbleRotation = null; }
        voice.release();
        NetEngine.lockOff();
        Shizuku.removeRequestPermissionResultListener(shizukuPermissionListener);
        Shizuku.removeBinderReceivedListener(shizukuBinderReceived);
        Shizuku.removeBinderDeadListener(shizukuBinderDead);
        try { unregisterReceiver(orientationReceiver); } catch (Exception ignored) { }
        ui.removeCallbacksAndMessages(null);
        meter.stop();
        try { if (bubble != null) wm.removeView(bubble); } catch (Exception ignored) { }
        try { if (panel != null) wm.removeView(panel); } catch (Exception ignored) { }
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent i) { return null; }

    private boolean hasMic() { return checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED; }

    /** Tipe foreground menyesuaikan izin mikrofon supaya rekaman jalan walau game di depan. */
    private boolean foreground(boolean mic) {
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                int t = ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                        | (mic ? ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE : 0);
                startForeground(7, notification(), t);
            } else if (Build.VERSION.SDK_INT >= 30) {
                startForeground(7, notification(), mic ? ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE : 0);
            } else {
                startForeground(7, notification());
            }
            foregroundReady = true;
            return true;
        } catch (Throwable e) {
            Log.e("KnoxTurbo", "Foreground service start/update failed (mic=" + mic + ")", e);
            // If enabling microphone capture is rejected by Android's background rules,
            // keep the normal overlay service alive without microphone access.
            if (mic && Build.VERSION.SDK_INT >= 34) {
                try {
                    startForeground(7, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
                    foregroundReady = true;
                    return false;
                } catch (Throwable fallback) {
                    Log.e("KnoxTurbo", "Special-use foreground fallback failed", fallback);
                }
            }
            foregroundReady = false;
            stopSelf();
            return false;
        }
    }

    /** Dipanggil MicPermissionActivity setelah dialog izin mikrofon. */
    static void micResult(boolean ok) {
        final FloatingService f = inst;
        if (f == null) return;
        f.ui.post(() -> {
            int purpose = f.micFor; f.micFor = 0;
            if (!ok) { f.status("Izin mikrofon ditolak • aktifkan di TOOLS > IZIN", BAD); return; }
            if (purpose == 2) f.startLive(); else if (purpose == 1) f.startRec(); else f.status("Izin mikrofon aktif", OK);
        });
    }

    /** Dipanggil CacheClearActivity setelah dialog bersihkan cache sistem selesai. -2 = firmware tidak punya dialog itu. */
    static void cacheDialogResult(final int code) {
        final FloatingService f = inst;
        if (f == null) return;
        f.ui.post(() -> f.onSystemCleanDone(code));
    }

    private Notification notification() {
        String ch = "imzyy_turbo";
        ((NotificationManager) getSystemService(NOTIFICATION_SERVICE)).createNotificationChannel(
                new NotificationChannel(ch, "Game Turbo Panel", NotificationManager.IMPORTANCE_LOW));
        PendingIntent stop = PendingIntent.getService(this, 1, new Intent(this, FloatingService.class).setAction("STOP"), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent openPanel = PendingIntent.getService(this, 2, new Intent(this, FloatingService.class).setAction("OPEN_PANEL"), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        return new Notification.Builder(this, ch).setContentTitle("IMZYY KNOX Game Turbo")
                .setContentText("Performance hub aktif • tap untuk membuka panel")
                .setSmallIcon(android.R.drawable.ic_menu_manage)
                .setContentIntent(openPanel).setOngoing(true)
                .addAction(new Notification.Action.Builder(android.R.drawable.ic_menu_close_clear_cancel, "STOP", stop).build()).build();
    }

    // ------------------------------------------------------------ ui helpers
    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density + .5f); }

    private GradientDrawable bg(int c1, int c2, int r, int stroke) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{c1, c2});
        g.setCornerRadius(dp(r));
        if (stroke != 0) g.setStroke(dp(1), stroke);
        return g;
    }

    private TextView txt(String s, int sz, int c, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextSize(sz); t.setTextColor(c);
        t.setTypeface(Typeface.create(bold ? "sans-serif-black" : "sans-serif", bold ? Typeface.BOLD : Typeface.NORMAL));
        return t;
    }

    private IconView icon(int type, int sizeDp, int color) {
        IconView v = new IconView(this).set(type, color, false);
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp)));
        return v;
    }

    private LinearLayout row() {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        return r;
    }

    private LinearLayout.LayoutParams mt(int top) { LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2); p.topMargin = dp(top); return p; }
    private LinearLayout.LayoutParams w1(boolean first) { LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1); if (!first) p.leftMargin = dp(5); return p; }

    private WindowManager.LayoutParams lp(int w, int h) {
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(w, h, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.TOP | Gravity.START;
        if (Build.VERSION.SDK_INT >= 28) p.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        return p;
    }

    private void status(String s, int c) {
        if (status == null) return;
        status.setText(s);
        status.setTextColor(c == BAD ? BAD : c == MUTE ? MUTE : TXT);
        status.setBackground(bg(0xFF1D1D20, 0xFF111113, 10, c == WARN ? 0x66FFFFFF : c == OK ? 0x44FFFFFF : 0x22FFFFFF));
    }

    private void open(Intent i) {
        try { i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); startActivity(i); }
        catch (Exception e) { status("Tidak tersedia di perangkat ini", WARN); }
    }

    private void openWriteSettings() { open(new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:" + getPackageName()))); }

    /** Permintaan otomatis izin "Ubah setelan sistem": hanya SEKALI. Setelah itu cukup pemberitahuan. */
    private void askWrite() {
        // Re-check the live special AppOp every time. If it is still off, reopen the exact
        // per-app access screen instead of leaving the user stuck behind a one-shot prompt flag.
        if (Settings.System.canWrite(this)) {
            if (status != null) status("SIAP", OK);
            return;
        }
        status("IZIN SISTEM", WARN);
        openWriteSettings();
    }

    private void refreshWritePermissionBanner() {
        if (status == null || !Settings.System.canWrite(this)) return;
        CharSequence current = status.getText();
        if (current != null && current.toString().toLowerCase(Locale.ROOT).contains("izin")) status("SIAP", OK);
    }

    private boolean hasAllFiles() { return Build.VERSION.SDK_INT < 30 || android.os.Environment.isExternalStorageManager(); }

    private LinearLayout newPage() {
        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(0, dp(2), 0, dp(6));
        sv.addView(col, new ScrollView.LayoutParams(-1, -2));
        content.addView(sv, new FrameLayout.LayoutParams(-1, -1));
        return col;
    }

    private TextView title(String s) {
        TextView t = txt(s, 8, MUTE, true);
        t.setLetterSpacing(.16f);
        t.setPadding(dp(2), dp(10), 0, dp(2));
        return t;
    }

    private TextView note(String s) {
        TextView t = txt(s, 8, MUTE, false);
        t.setVisibility(View.GONE);
        t.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return t;
    }

    private View sheen() {
        View v = new View(this);
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{0x00FF594D, 0xAAFFFFFF, 0x00FF594D});
        v.setBackground(g);
        v.setLayoutParams(new LinearLayout.LayoutParams(-1, Math.max(1, dp(1))));
        return v;
    }

    private TextView tile(LinearLayout r, int ic, String label, boolean first) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL); c.setGravity(Gravity.CENTER); c.setPadding(0, dp(8), 0, dp(8));
        c.setBackground(bg(0xFF1A1A1D, 0xFF0C0C0D, 12, 0x22FFFFFF));
        LinearLayout lr = row(); lr.setGravity(Gravity.CENTER);
        lr.addView(icon(ic, 11, MUTE));
        TextView l = txt(label, 7, MUTE, false); l.setLetterSpacing(.12f); l.setPadding(dp(4), 0, 0, 0);
        lr.addView(l);
        TextView v = txt("--", 15, 0xFFFFFFFF, true);
        v.setGravity(Gravity.CENTER);
        c.addView(lr); c.addView(v);
        r.addView(c, w1(first));
        return v;
    }

    private HomeSparklineView attachHomeSparkline(TextView value, int color) {
        if (value == null || !(value.getParent() instanceof LinearLayout)) return null;
        HomeSparklineView graph = new HomeSparklineView(this, color);
        LinearLayout card = (LinearLayout) value.getParent();
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, dp(13));
        params.leftMargin = dp(9);
        params.rightMargin = dp(9);
        params.topMargin = dp(3);
        card.addView(graph, params);
        return graph;
    }

    private TextView btn(LinearLayout r, String s, boolean first, Runnable a) {
        TextView t = txt(s, 9, TXT, true);
        t.setGravity(Gravity.CENTER); t.setPadding(dp(3), dp(10), dp(3), dp(10));
        t.setMaxLines(1); t.setEllipsize(TextUtils.TruncateAt.END);
        t.setBackground(bg(0xFF262629, 0xFF161618, 11, 0x33FFFFFF));
        t.setOnClickListener(v -> a.run());
        r.addView(t, w1(first));
        return t;
    }

    /** Tombol dengan ikon buatan sendiri di depan label. */
    private LinearLayout ibtn(LinearLayout r, int ic, String s, boolean first, Runnable a) {
        LinearLayout b = row(); b.setGravity(Gravity.CENTER); b.setPadding(dp(4), dp(9), dp(4), dp(9));
        b.setBackground(bg(0xFF262629, 0xFF161618, 11, 0x33FFFFFF));
        b.addView(icon(ic, 13, TXT));
        TextView t = txt(s, 8, TXT, true); t.setSingleLine(true); t.setEllipsize(TextUtils.TruncateAt.END); t.setPadding(dp(4), 0, 0, 0);
        b.addView(t);
        b.setOnClickListener(v -> a.run());
        r.addView(b, w1(first));
        return b;
    }

    private void bigButton(LinearLayout parent, int ic, String s, Runnable a, boolean primary) {
        LinearLayout b = row(); b.setGravity(Gravity.CENTER); b.setPadding(0, dp(12), 0, dp(12));
        int fg = primary ? 0xFF08080A : TXT;
        b.setBackground(primary ? bg(ACC, 0xFFE1E1E6, 14, 0) : bg(0xFF232326, 0xFF121214, 14, 0x44FFFFFF));
        b.addView(icon(ic, 15, fg));
        TextView t = txt(s, 11, fg, true); t.setLetterSpacing(.1f); t.setPadding(dp(7), 0, 0, 0);
        b.addView(t);
        b.setOnClickListener(v -> a.run());
        parent.addView(b, mt(8));
    }

    private void paintChips(List<TextView> chips, int sel) {
        for (int i = 0; i < chips.size(); i++) {
            TextView t = chips.get(i); boolean on = i == sel;
            t.setTextColor(on ? 0xFF08080A : TXT);
            t.setBackground(on ? bg(ACC, 0xFFE1E1E6, 10, 0) : bg(0xFF262629, 0xFF161618, 10, 0x2AFFFFFF));
        }
    }

    /** Segmented selector (replaces Spinner, which does not work well inside an overlay). */
    private void chips(LinearLayout parent, final String key, String[] labels) { chips(parent, key, labels, null); }

    private void chips(LinearLayout parent, final String key, String[] labels, final Runnable onChange) {
        LinearLayout line = row();
        final ArrayList<TextView> cs = new ArrayList<>();
        for (int i = 0; i < labels.length; i++) {
            final int idx = i;
            TextView t = txt(labels[i], 8, TXT, true);
            t.setGravity(Gravity.CENTER); t.setPadding(0, dp(9), 0, dp(9)); t.setMaxLines(1);
            t.setOnClickListener(v -> { sp.edit().putInt(key, idx).apply(); paintChips(cs, idx); if (onChange != null) onChange.run(); });
            cs.add(t); line.addView(t, w1(i == 0));
        }
        paintChips(cs, sp.getInt(key, 0));
        parent.addView(line, mt(6));
    }

    private void toggle(LinearLayout r, final String key, final String label, boolean first) {
        TextView t = txt(label, 9, 0xFFBFC0C7, true);
        t.setGravity(Gravity.CENTER); t.setPadding(dp(3), dp(10), dp(3), dp(10)); t.setMaxLines(1);
        t.setTag(new String[]{key, label});
        t.setOnClickListener(v -> {
            boolean n = !sp.getBoolean(key, false);
            if (key.equals("dnd")) dnd(n); else if (key.equals("bright")) bright(n); else if (key.equals("touch_profile")) touchBoost(n, true); else awake(n);
            paintAll();
        });
        toggles.add(t); paintToggle(t);
        r.addView(t, w1(first));
    }

    private void paintToggle(TextView t) {
        String[] k = (String[]) t.getTag();
        boolean on = sp.getBoolean(k[0], false);
        t.setText(k[1]);
        t.setTextColor(on ? 0xFF08080A : 0xFFBFC0C7);
        t.setBackground(on ? bg(ACC, 0xFFE1E1E6, 11, 0) : bg(0xFF161618, 0xFF0C0C0D, 11, 0x2AFFFFFF));
    }

    private void paintAll() { for (TextView t : toggles) paintToggle(t); }

    private void tintSwitch(Switch sw) {
        int[][] st = {{android.R.attr.state_checked}, {}};
        sw.setThumbTintList(new ColorStateList(st, new int[]{0xFF08080A, 0xFFBFC0C7}));
        sw.setTrackTintList(new ColorStateList(st, new int[]{0xFFECECF0, 0xFF2C2C30}));
    }

    private void smartSwitch(LinearLayout parent, final String key, int ic, String name, String detail) {
        LinearLayout item = row();
        item.setPadding(dp(9), dp(7), dp(7), dp(7));
        item.setBackground(bg(0xFF141416, 0xFF0A0A0B, 11, 0x1FFFFFFF));
        IconView iv = icon(ic, 15, TXT);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(15), dp(15)); ilp.rightMargin = dp(8);
        item.addView(iv, ilp);
        LinearLayout col = new LinearLayout(this); col.setOrientation(LinearLayout.VERTICAL);
        col.addView(txt(name, 10, 0xFFF5F5F7, true));
        final Switch sw = new Switch(this);
        tintSwitch(sw);
        sw.setChecked(sp.getBoolean(key, false));
        final boolean[] guard = new boolean[1];
        sw.setOnCheckedChangeListener((btnView, on) -> {
            if (guard[0]) return;
            if ("frame_opt".equals(key)) {
                sp.edit().putBoolean(key, on).apply();
                if (on) setFps(0); else { FpsEngine.reset(this); status("Frame optimization off • refresh otomatis", WARN); }
            } else if ("battery_profile".equals(key)) {
                ProfileEngine.batteryBalance(this, on);
                sp.edit().putBoolean(key, on).apply();
                boolean displayApplied = sp.getBoolean("battery_display_applied", false);
                status(!on ? "Battery Balance nonaktif • profil sebelumnya dipulihkan"
                        : displayApplied ? "Battery Balance aktif • refresh rate hemat diterapkan"
                        : "Battery Balance lokal aktif • refresh rate mengikuti izin sistem", OK);
            } else if ("touch_profile".equals(key)) {
                if (!touchBoost(on, true)) { guard[0] = true; sw.setChecked(!on); guard[0] = false; }
            } else if ("net_boost".equals(key)) {
                sp.edit().putBoolean(key, on).apply();
                if (on) {
                    boolean held = NetEngine.lockOn(this);
                    if (!held) { guard[0] = true; sw.setChecked(false); guard[0] = false; sp.edit().putBoolean(key, false).apply(); }
                    status(held ? "Wi-Fi low-latency aktif • Wi-Fi tidak masuk hemat daya" : "Wi-Fi lock gagal • tidak ada Wi-Fi?", held ? OK : WARN);
                } else { NetEngine.lockOff(); status("Wi-Fi low-latency dilepas", MUTE); }
            } else sp.edit().putBoolean(key, on).apply();
        });
        item.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
        item.addView(sw);
        parent.addView(item, mt(6));
    }

    // ------------------------------------------------------------ position memory
    private int sw() { return getResources().getDisplayMetrics().widthPixels; }
    private int sh() { return getResources().getDisplayMetrics().heightPixels; }
    private int bsz() { return dp(50); }
    private static int clamp(int v, int lo, int hi) { return Math.max(lo, Math.min(v, Math.max(lo, hi))); }

    private void clampBubble() {
        bp.x = clamp(bp.x, 0, sw() - bsz());
        bp.y = clamp(bp.y, 0, sh() - bsz());
    }

    private void savePos() {
        sp.edit().putFloat("bxr", bp.x / (float) sw()).putFloat("byr", bp.y / (float) sh()).apply();
    }

    private void pushBubble() {
        try { if (bubble != null && bubble.isAttachedToWindow()) wm.updateViewLayout(bubble, bp); } catch (Exception ignored) { }
    }

    // ------------------------------------------------------------ bubble
    private void showBubble() {
        if (wm == null || !Settings.canDrawOverlays(this)) return;
        if (bubble != null && bubble.isAttachedToWindow()) return;
        int s = bsz();
        FrameLayout b = new FrameLayout(this);
        b.setBackgroundColor(android.graphics.Color.TRANSPARENT);
        b.setElevation(0f);
        if (galaxyBubbleRotation != null) { galaxyBubbleRotation.cancel(); galaxyBubbleRotation = null; }
        ImageView ic = new ImageView(this);
        ic.setImageResource(R.drawable.knox_galaxy);
        ic.setScaleType(ImageView.ScaleType.FIT_CENTER);
        ic.setContentDescription("IMZYY KNOX Galaxy");
        ic.setAlpha(0.98f);
        b.addView(ic, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        galaxyBubbleImage = ic;
        galaxyBubbleRotation = ObjectAnimator.ofFloat(ic, "rotation", 0f, 360f);
        galaxyBubbleRotation.setDuration(90000L);
        galaxyBubbleRotation.setRepeatCount(ValueAnimator.INFINITE);
        galaxyBubbleRotation.setInterpolator(new LinearInterpolator());
        galaxyBubbleRotation.start();
        bubble = b;
        bp = lp(s, s);
        bp.x = sp.contains("bxr") ? Math.round(sp.getFloat("bxr", 0f) * sw()) : dp(4);
        bp.y = sp.contains("byr") ? Math.round(sp.getFloat("byr", .3f) * sh()) : dp(220);
        clampBubble();
        int f0 = sp.getInt("fps", -1);
        if (f0 >= 0) FpsEngine.prefer(bp, this, FpsEngine.pick(this, f0));
        applyAwake();
        bubble.setAlpha(.92f);
        bubble.setOnTouchListener(new View.OnTouchListener() {
            int sx, sy; float tx, ty; boolean moved;
            @Override public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        sx = bp.x; sy = bp.y; tx = e.getRawX(); ty = e.getRawY(); moved = false; bubble.setAlpha(1f); return true;
                    case MotionEvent.ACTION_MOVE:
                        float dx = e.getRawX() - tx, dy = e.getRawY() - ty;
                        if (Math.abs(dx) + Math.abs(dy) > dp(6)) moved = true;
                        if (moved) { bp.x = sx + (int) dx; bp.y = sy + (int) dy; clampBubble(); pushBubble(); }
                        return true;
                    case MotionEvent.ACTION_UP:
                        bubble.setAlpha(.92f);
                        if (!moved) openPanel(); else { clampBubble(); pushBubble(); savePos(); } // tetap di tempat dilepas, tidak ditarik ke tepi
                        return true;
                    case MotionEvent.ACTION_CANCEL:
                        bubble.setAlpha(.92f); clampBubble(); pushBubble(); savePos(); return true;
                    default: return true;
                }
            }
        });
        try {
            wm.addView(bubble, bp);
        } catch (RuntimeException e) {
            bubble = null;
            // Keep the foreground service alive; the watchdog retries when WindowManager recovers.
        }
    }

    // ------------------------------------------------------------ panel shell
    private int[] panelSize() {
        DisplayMetrics m = getResources().getDisplayMetrics();
        boolean land = m.widthPixels > m.heightPixels;
        int w = Math.min(dp(316), (int) (m.widthPixels * .90f));
        int h = Math.min((int) (m.heightPixels * (land ? .88f : .58f)), dp(440));
        return new int[]{w, h};
    }

    private void openPanel() {
        if (panel != null || !Settings.canDrawOverlays(this)) return;
        if (bubble == null || !bubble.isAttachedToWindow()) showBubble();
        if (bubble == null) return;
        bubble.setVisibility(View.GONE);
        int[] sz = panelSize();

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(11), dp(9), dp(11), dp(8));
        GradientDrawable shell = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0xF51A1A1D, 0xF509090B, 0xF5000000});
        shell.setCornerRadius(dp(22)); shell.setStroke(dp(1), 0x66FFFFFF);
        box.setBackground(shell);
        box.setElevation(dp(14));

        // header = drag handle
        LinearLayout head = row();
        head.setPadding(0, 0, 0, dp(6));
        IconView logo = new IconView(this).set(IconView.LOGO, 0xFFFFFFFF, true);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(dp(26), dp(26)); llp.rightMargin = dp(9);
        LinearLayout titles = new LinearLayout(this); titles.setOrientation(LinearLayout.VERTICAL);
        TextView t1 = txt("GAME TURBO", 13, 0xFFFFFFFF, true); t1.setLetterSpacing(.14f);
        TextView t2 = txt("IMZYY KNOX  •  GALAXY EDITION", 7, MUTE, true); t2.setLetterSpacing(.1f);
        titles.addView(t1); titles.addView(t2);
        logo.setOnClickListener(v -> showTab(TAB_INFO));
        head.addView(logo, llp); head.addView(titles, new LinearLayout.LayoutParams(0, -2, 1));
        IconView min = new IconView(this).set(IconView.MIN, TXT, false);
        min.setPadding(dp(5), dp(5), dp(5), dp(5)); min.setOnClickListener(v -> closePanel());
        IconView close = new IconView(this).set(IconView.CLOSE, 0xFFFFFFFF, false);
        close.setPadding(dp(5), dp(5), dp(5), dp(5));
        close.setOnClickListener(v -> closePanel());
        head.addView(min, new LinearLayout.LayoutParams(dp(30), dp(30)));
        head.addView(close, new LinearLayout.LayoutParams(dp(30), dp(30)));
        head.setOnTouchListener(new View.OnTouchListener() {
            int sx, sy; float tx, ty;
            @Override public boolean onTouch(View v, MotionEvent e) {
                if (pp == null || panel == null) return false;
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        sx = pp.x; sy = pp.y; tx = e.getRawX(); ty = e.getRawY(); return true;
                    case MotionEvent.ACTION_MOVE:
                        pp.x = clamp(sx + (int) (e.getRawX() - tx), 0, sw() - pp.width);
                        pp.y = clamp(sy + (int) (e.getRawY() - ty), 0, sh() - pp.height);
                        // bubble ikut posisi panel supaya saat di-minimize muncul di sini, bukan di tempat lama
                        bp.x = pp.x; bp.y = pp.y; clampBubble();
                        try { wm.updateViewLayout(panel, pp); } catch (Exception ignored) { }
                        return true;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        bp.x = pp.x; bp.y = pp.y; clampBubble(); savePos();
                        return true;
                    default: return true;
                }
            }
        });
        box.addView(head);
        box.addView(sheen());

        status = txt("SIAP", 9, TXT, true);
        status.setPadding(dp(9), dp(6), dp(9), dp(6));
        status.setSingleLine(true); status.setEllipsize(TextUtils.TruncateAt.END);
        status.setBackground(bg(0xFF1D1D20, 0xFF111113, 10, 0x22FFFFFF));
        box.addView(status, mt(6));

        // Left-side vertical rail, Redmi-style. The actual page stays on the right.
        LinearLayout body = row();
        body.setGravity(Gravity.FILL);
        LinearLayout nav = new LinearLayout(this);
        nav.setOrientation(LinearLayout.VERTICAL);
        nav.setGravity(Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        nav.setPadding(dp(3), dp(5), dp(3), dp(5));
        nav.setBackground(bg(0xFF101013, 0xFF070708, 14, 0x30FFFFFF));
        navItems.clear();
        String[] shortNames = {"HOME", "FPS", "PIXEL", "TOOLS", "WINDOW", "CACHE", "VOICE", "GPU", "NETWORK", "SYSTEM"};
        for (int i = 0; i < TAB_NAME.length; i++) {
            final int idx = i;
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setGravity(Gravity.CENTER);
            item.setPadding(dp(2), dp(4), dp(2), dp(4));
            item.setMinimumHeight(dp(35));
            IconView ic = new IconView(this).set(TAB_ICON[i], MUTE, false);
            item.addView(ic, new LinearLayout.LayoutParams(dp(19), dp(19)));
            TextView lb = txt(shortNames[i], 7, MUTE, true);
            lb.setGravity(Gravity.CENTER);
            lb.setSingleLine(true);
            lb.setLetterSpacing(-0.025f);
            item.addView(lb, new LinearLayout.LayoutParams(-1, -2));
            item.setContentDescription(TAB_NAME[i]);
            item.setOnClickListener(v -> showTab(idx));
            LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(-1, dp(37));
            nlp.topMargin = dp(2);
            nlp.bottomMargin = dp(2);
            nav.addView(item, nlp);
            navItems.add(item);
        }
        ScrollView navScroll = new ScrollView(this);
        navScroll.setFillViewport(false);
        navScroll.setVerticalScrollBarEnabled(false);
        navScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        navScroll.addView(nav, new ScrollView.LayoutParams(-1, -2));
        LinearLayout.LayoutParams nvp = new LinearLayout.LayoutParams(dp(52), -1);
        nvp.rightMargin = dp(8);
        body.addView(navScroll, nvp);

        content = new FrameLayout(this);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, -1, 1f);
        clp.topMargin = dp(2); clp.bottomMargin = dp(2);
        body.addView(content, clp);
        LinearLayout.LayoutParams bodyLp = new LinearLayout.LayoutParams(-1, 0, 1f);
        bodyLp.topMargin = dp(5);
        bodyLp.bottomMargin = dp(4);
        box.addView(body, bodyLp);

        panel = box;
        pp = lp(sz[0], sz[1]);
        // Panel muncul tepat di tempat bubble berada (tidak lompat ke tengah lagi).
        pp.x = clamp(bp.x, 0, sw() - sz[0]);
        pp.y = clamp(bp.y, 0, sh() - sz[1]);
        bp.x = pp.x; bp.y = pp.y; clampBubble();
        applyAwake();
        int f0 = sp.getInt("fps", -1);
        if (f0 >= 0) FpsEngine.prefer(pp, this, FpsEngine.pick(this, f0));
        box.setAlpha(0f); box.setScaleX(.96f); box.setScaleY(.96f); box.setTranslationY(dp(10));
        try {
            wm.addView(panel, pp);
        } catch (RuntimeException e) {
            panel = null; pp = null; status = null; content = null;
            if (bubble != null && bubble.isAttachedToWindow()) bubble.setVisibility(View.VISIBLE);
            else showBubble();
            return;
        }
        box.animate().alpha(1f).scaleX(1f).scaleY(1f).translationY(0f).setDuration(220).start();
        sp.edit().putBoolean("panel_open", true).apply();
        showTab(curTab);
        ui.removeCallbacks(tick);
        ui.post(tick);
    }

    private void closePanel() {
        ui.removeCallbacks(tick);
        stopLive();
        if (panel != null) {
            // minimize: bubble muncul di posisi panel terakhir
            if (pp != null) { bp.x = pp.x; bp.y = pp.y; clampBubble(); savePos(); }
            try { wm.removeView(panel); } catch (Exception ignored) { }
        }
        panel = null; pp = null; status = null; content = null;
        navItems.clear();
        sp.edit().putBoolean("panel_open", false).apply();
        if (bubble != null) { pushBubble(); bubble.setVisibility(View.VISIBLE); }
    }

    private void stopLive() {
        meter.stop();
        tRam = tBat = tTemp = tTherm = tHz = tCpu = tGpu = tGameFps = null;
        sparkCpu = sparkGpu = null;
        barFill = barRest = null;
        appList = null; logBox = null; gpuName = null; gpuSub = null; optLine = null; appSummary = null; loadingApps = false;
        netLine = null; netSub = null;
        localModeResult = null; renderModeResult = null;
        fpsBtns.clear(); toggles.clear(); fxChips.clear();
        scanGen++;
    }

    private void paintNav() {
        for (int i = 0; i < navItems.size(); i++) {
            boolean on = i == curTab;
            LinearLayout it = navItems.get(i);
            it.setBackground(on ? bg(0xFFECECF0, 0xFFCFCFD5, 10, 0xFFFFFFFF) : bg(0xFF19191D, 0xFF0B0B0D, 10, 0x22FFFFFF));
            ((IconView) it.getChildAt(0)).setColor(on ? 0xFF09090B : MUTE, on);
            ((TextView) it.getChildAt(1)).setTextColor(on ? 0xFF09090B : MUTE);
        }
    }

    private void showTab(int i) {
        if (content == null) return;
        curTab = i;
        sp.edit().putInt("tab", i).apply();
        stopLive();
        monitorSetupOverlay = null;
        content.removeAllViews();
        tRam = tBat = tTemp = tTherm = tHz = tCpu = tGpu = tGameFps = null;
        sparkCpu = sparkGpu = null;
        paintNav();
        switch (i) {
            case 6: pageVoice(); break;
            case 7: pageGpu(); break;
            case TAB_NET: pageNet(); break;
            case TAB_SYSTEM: pageShizuku(); break;
            case 0: pageHome(); break;
            case 1: pageFps(); break;
            case 2: pageStyle(); break;
            case 3: pageTools(); break;
            case TAB_APPS: pageApps(true); break;
            case TAB_CACHE: pageApps(false); break;
            default: pageInfo(); break;
        }
    }

    // ------------------------------------------------------------ pages
    private LinearLayout newGalaxyPage() {
        FrameLayout host = new FrameLayout(this);
        host.setBackgroundColor(0xFF050507);

        ImageView galaxy = new ImageView(this);
        galaxy.setImageResource(R.drawable.knox_galaxy);
        galaxy.setScaleType(ImageView.ScaleType.CENTER_CROP);
        galaxy.setAlpha(0.50f);
        galaxy.setScaleX(1.28f);
        galaxy.setScaleY(1.28f);
        host.addView(galaxy, new FrameLayout.LayoutParams(-1, -1));

        View shade = new View(this);
        GradientDrawable overlay = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x99000000, 0x22000000, 0xBB000000});
        shade.setBackground(overlay);
        host.addView(shade, new FrameLayout.LayoutParams(-1, -1));

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.setBackgroundColor(0x00000000);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(0, dp(4), 0, dp(8));
        col.setBackgroundColor(0x00000000);
        scroll.addView(col, new ScrollView.LayoutParams(-1, -2));
        host.addView(scroll, new FrameLayout.LayoutParams(-1, -1));
        content.addView(host, new FrameLayout.LayoutParams(-1, -1));
        galaxy.post(() -> spinGalaxy(galaxy));
        return col;
    }

    private void pageHome() {
        LinearLayout c = newGalaxyPage();
        LinearLayout brand = new LinearLayout(this);
        brand.setOrientation(LinearLayout.VERTICAL);
        brand.setPadding(dp(12), dp(10), dp(12), dp(16));
        TextView eyebrow = txt("HOME  /  IMZYY KNOX", 9, 0xFFDADAE0, true);
        eyebrow.setLetterSpacing(0.14f);
        TextView heroTitle = txt("GALAXY BOOSTED", 22, 0xFFFFFFFF, true);
        heroTitle.setLetterSpacing(0.015f);
        TextView heroSub = txt("PERFORMANCE  •  GAMING HUB", 8, 0xFFE1E1E6, true);
        heroSub.setLetterSpacing(0.12f);
        brand.addView(eyebrow);
        brand.addView(heroTitle, mt(3));
        brand.addView(heroSub, mt(3));
        c.addView(brand);

        LinearLayout oc = row();
        oc.setPadding(dp(10), dp(8), dp(10), dp(8));
        oc.setBackground(bg(0xDD111115, 0xCC080809, 12, 0x55FFFFFF));
        oc.addView(icon(IconView.CHECK, 14, 0xFFFFFFFF));
        optLine = txt(optText(), 9, 0xFFFFFFFF, true);
        optLine.setPadding(dp(8), 0, 0, 0);
        oc.addView(optLine);
        c.addView(oc, mt(2));

        LinearLayout r1 = row();
        tRam = tile(r1, IconView.RAM, "RAM", true);
        tBat = tile(r1, IconView.BATTERY, "BATERAI", false);
        c.addView(r1, mt(7));
        LinearLayout r2 = row();
        tTemp = tile(r2, IconView.THERMO, "SUHU", true);
        tTherm = tile(r2, IconView.FPS, "THERMAL", false);
        c.addView(r2, mt(6));

        LinearLayout r3 = row();
        tCpu = tile(r3, IconView.RAM, "CPU", true);
        tGpu = tile(r3, IconView.GPU, "GPU", false);
        tGameFps = tile(r3, IconView.FPS, "GAME FPS", false);
        sparkCpu = attachHomeSparkline(tCpu, 0xFFB99AFF);
        sparkGpu = attachHomeSparkline(tGpu, 0xFF8BDDF6);
        if (tGpu != null && tGpu.getParent() instanceof View) {
            ((View) tGpu.getParent()).setOnClickListener(v -> {
                if (!ShizukuEngine.hasPermission()) requestShizukuPermission();
                else status(lastMonitorSample != null && lastMonitorSample.gpuClockBased
                        ? "GPU: beban terkunci firmware, angka = clock GPU saat ini dari maksimum"
                        : "GPU dibaca via Shizuku", OK);
            });
        }
        c.addView(r3, mt(6));

        LinearLayout monitorActions = row();
        ibtn(monitorActions, IconView.GPU, "SHOW MONITOR", true, this::showPerformanceMonitorOverlay);
        ibtn(monitorActions, IconView.CLOSE, "HIDE", false, () -> removePerformanceMonitorOverlay(true));
        ibtn(monitorActions, IconView.STYLE, "SETUP", false, this::configurePerformanceMonitor);
        c.addView(monitorActions, mt(7));

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setBackground(bg(0xCC202024, 0xCC202024, 3, 0));
        barFill = new View(this);
        barFill.setBackground(bg(CY, PU, 3, 0));
        barRest = new View(this);
        bar.addView(barFill, new LinearLayout.LayoutParams(0, dp(5), 50));
        bar.addView(barRest, new LinearLayout.LayoutParams(0, dp(5), 50));
        c.addView(bar, mt(9));

        bigButton(c, IconView.CACHE, "OPTIMALKAN PONSEL", this::optimizePhone, true);
        bigButton(c, IconView.BOLT, "TURBO BOOST", () -> boost(0), false);
        LinearLayout tg = row();
        toggle(tg, "dnd", "DND", true);
        toggle(tg, "awake", "AWAKE", false);
        toggle(tg, "bright", "BRIGHT", false);
        toggle(tg, "touch_profile", "TOUCH", false);
        c.addView(tg, mt(8));
        refresh();
    }

    private void spinGalaxy(ImageView view) {
        view.animate().cancel();
        view.setRotation(0f);
        view.animate().rotationBy(360f).setDuration(90000L).setInterpolator(new LinearInterpolator())
                .withEndAction(() -> { if (view.isAttachedToWindow()) spinGalaxy(view); }).start();
    }

    private void pageFps() {
        LinearLayout c = newPage();
        LinearLayout live = row();
        TextView ll = txt("LIVE", 8, MUTE, true); ll.setLetterSpacing(.2f);
        tHz = txt("-- Hz", 24, CY, true); tHz.setPadding(dp(10), 0, 0, 0);
        live.addView(ll); live.addView(tHz);
        c.addView(live, mt(4));
        meter.start(tHz);
        c.addView(title("FPS TARGET"), mt(0));
        LinearLayout fr = row();
        for (int i = 0; i < TARGETS.length; i++) {
            final int tgt = TARGETS[i];
            fpsBtns.add(btn(fr, tgt == 0 ? "MAX" : String.valueOf(tgt), i == 0, () -> setFps(tgt)));
        }
        c.addView(fr, mt(2));
        c.addView(title("PRECISION"), mt(0));
        final TextView readout = txt("90 Hz", 18, CY, true);
        c.addView(readout, mt(0));
        SeekBar slider = new SeekBar(this);
        slider.setMax(110); slider.setProgress(80);
        slider.setProgressTintList(ColorStateList.valueOf(CY));
        slider.setThumbTintList(ColorStateList.valueOf(0xFFFFFFFF));
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int p, boolean user) {
                int req = 10 + p, act = FpsEngine.pick(FloatingService.this, req);
                readout.setText(act + " Hz" + (act != req ? " • terdekat" : ""));
            }
            @Override public void onStartTrackingTouch(SeekBar sb) { }
            @Override public void onStopTrackingTouch(SeekBar sb) { int val = 10 + sb.getProgress(); setFps(val >= 115 ? 0 : val); }
        });
        c.addView(slider, mt(2));
        btn1(c, "RESET AUTO", () -> { FpsEngine.reset(this); paintFps(); status("Refresh rate kembali otomatis", MUTE); });
        c.addView(note("Mengunci laju layar (nyata). Aplikasi biasa tidak bisa memaksa FPS di dalam game lain tanpa root."), mt(6));
        paintFps();
    }

    private void btn1(LinearLayout parent, String s, Runnable a) {
        LinearLayout r = row();
        btn(r, s, true, a);
        parent.addView(r, mt(8));
    }

    private void showArcadeFxBubble() {
        if (wm == null || !Settings.canDrawOverlays(this)) { status("Izinkan overlay untuk Neon Spark", WARN); return; }
        boolean restoringAllFx = sp.getBoolean("fx_hidden", false);
        SharedPreferences.Editor fxEditor = sp.edit()
                .putBoolean("fx_manual_opt_in", true)
                .putBoolean("fx_enabled", true)
                .putBoolean("fx_hidden", false);
        if (restoringAllFx) fxEditor.putBoolean("fx_whip_user_hidden", false);
        fxEditor.apply();
        if (arcadeFxBubble != null && arcadeFxBubble.isAttachedToWindow()) {
            arcadeFxBubble.setVisibility(View.VISIBLE);
            if (!sp.getBoolean("fx_whip_user_hidden", false)) showArcadeFxWhip(sp.getInt("fx_skin", 0), false);
            return;
        }
        View fx = new ArcadeFxBubbleView(this);
        fx.setElevation(dp(9));
        fx.setContentDescription("Energy lash effects");
        arcadeFxBubble = fx;
        fxParams = lp(dp(48), dp(48));
        fxParams.x = sp.getInt("fx_x", Math.max(dp(8), sw() - dp(66)));
        fxParams.y = sp.getInt("fx_y", sh() / 2);
        fxParams.x = clamp(fxParams.x, 0, sw() - dp(48)); fxParams.y = clamp(fxParams.y, 0, sh() - dp(48));
        fx.setOnTouchListener(new View.OnTouchListener() {
            int sx, sy; float tx, ty; boolean moved;
            @Override public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN: sx = fxParams.x; sy = fxParams.y; tx = e.getRawX(); ty = e.getRawY(); moved = false; return true;
                    case MotionEvent.ACTION_MOVE:
                        float dx = e.getRawX() - tx, dy = e.getRawY() - ty;
                        if (Math.abs(dx) + Math.abs(dy) > dp(5)) moved = true;
                        if (moved) { fxParams.x = clamp(sx + (int) dx, 0, sw() - dp(48)); fxParams.y = clamp(sy + (int) dy, 0, sh() - dp(48)); try { wm.updateViewLayout(arcadeFxBubble, fxParams); } catch (Throwable ignored) { } }
                        return true;
                    case MotionEvent.ACTION_UP:
                        if (moved) sp.edit().putInt("fx_x", fxParams.x).putInt("fx_y", fxParams.y).apply();
                        else showArcadeFxMenu();
                        return true;
                    default: return true;
                }
            }
        });
        try {
            wm.addView(fx, fxParams);
            if (!sp.getBoolean("fx_whip_user_hidden", false)) showArcadeFxWhip(sp.getInt("fx_skin", 0), false);
            status("GALAXY FX READY", OK);
        } catch (Throwable e) { arcadeFxBubble = null; status("FX overlay gagal dipasang", WARN); }
    }

    private void showArcadeFxMenu() {
        if (wm == null || (arcadeFxMenu != null && arcadeFxMenu.isAttachedToWindow())) return;
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(10), dp(9), dp(10), dp(9));
        box.setBackground(bg(0xF21B1B20, 0xFF0A0A0C, 16, 0x66D4B2FF));
        box.setElevation(dp(12));
        TextView head = txt("GALAXY FX  /  SKIN", 9, 0xFFFFFFFF, true);
        box.addView(head);
        box.addView(txt("SWIPE UNTUK MAIN  •  TAHAN 650MS + GESER = PINDAH", 7, MUTE, false), mt(2));
        String[] skins = {"GALAXY • SWOOSH", "GOLD • SWOOSH", "ICE • SWOOSH", "SHADOW • SWOOSH"};
        for (int i = 0; i < skins.length; i++) {
            final int skin = i;
            TextView item = txt(skins[i], 9, 0xFFEDEDF0, true);
            item.setPadding(dp(8), dp(9), dp(8), dp(9));
            item.setBackground(bg(0xFF29292F, 0xFF29292F, 11, 0x1AFFFFFF));
            item.setOnClickListener(v -> {
                removeArcadeFxMenu();
                sp.edit().putInt("fx_skin", skin).putBoolean("fx_whip_visible", true).apply();
                showArcadeFxWhip(skin, true);
            });
            box.addView(item, mt(5));
        }
        TextView hideWhip = txt("HIDE WHIP", 8, 0xFFE5E5E8, true);
        hideWhip.setGravity(Gravity.CENTER);
        hideWhip.setPadding(dp(8), dp(9), dp(8), dp(9));
        hideWhip.setBackground(bg(0xFF29292F, 0xFF222226, 11, 0x22FFFFFF));
        hideWhip.setOnClickListener(v -> { removeArcadeFxMenu(); hideArcadeFxWhip(); });
        box.addView(hideWhip, mt(5));
        TextView hideAll = txt("HIDE ALL FX", 8, 0xFFE5E5E8, true);
        hideAll.setGravity(Gravity.CENTER);
        hideAll.setPadding(dp(8), dp(9), dp(8), dp(9));
        hideAll.setBackground(bg(0xFF29292F, 0xFF222226, 11, 0x22FFFFFF));
        hideAll.setOnClickListener(v -> { removeArcadeFxMenu(); hideArcadeFxBubble(); });
        box.addView(hideAll, mt(5));
        arcadeFxMenu = box;
        WindowManager.LayoutParams p = lp(dp(196), -2);
        p.x = clamp(fxParams == null ? dp(8) : fxParams.x - dp(148), 0, Math.max(0, sw() - dp(196)));
        p.y = clamp(fxParams == null ? dp(180) : fxParams.y - dp(150), 0, Math.max(0, sh() - dp(360)));
        try { wm.addView(box, p); } catch (Throwable ignored) { arcadeFxMenu = null; }
    }

    /** Draggable decorative PNG energy ribbon with a soft animated wave. */
    private void showArcadeFxWhip(int skin, boolean swingNow) {
        if (wm == null || !Settings.canDrawOverlays(this)) return;
        final int selectedSkin = Math.max(0, Math.min(3, skin));
        sp.edit().putBoolean("fx_whip_visible", true).putBoolean("fx_whip_user_hidden", false).apply();
        if (arcadeFxWhip instanceof EnergyRibbonView && arcadeFxWhip.isAttachedToWindow()) {
            EnergyRibbonView existing = (EnergyRibbonView) arcadeFxWhip;
            existing.setSkin(selectedSkin);
            if (swingNow) swingArcadeFxWhip(selectedSkin, 0f, 0f);
            return;
        }

        EnergyRibbonView whip = new EnergyRibbonView(this);
        whip.setSkin(selectedSkin);
        whip.setElevation(dp(12));
        arcadeFxWhip = whip;
        fxWhipParams = lp(dp(232), dp(164));
        fxWhipParams.x = sp.getInt("fx_whip_x", Math.max(dp(6), sw() - dp(248)));
        fxWhipParams.y = sp.getInt("fx_whip_y", Math.max(dp(70), sh() / 2 - dp(82)));
        fxWhipParams.x = clamp(fxWhipParams.x, 0, Math.max(0, sw() - dp(232)));
        fxWhipParams.y = clamp(fxWhipParams.y, 0, Math.max(0, sh() - dp(164)));
        whip.setOnTouchListener(new View.OnTouchListener() {
            int startX, startY;
            float downX, downY, lastX, lastY, velocityX, velocityY;
            long downAt, lastAt;
            boolean reposition, swiping;
            @Override public boolean onTouch(View v, MotionEvent e) {
                EnergyRibbonView ribbon = (EnergyRibbonView) v;
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        startX = fxWhipParams.x; startY = fxWhipParams.y;
                        downX = lastX = e.getRawX(); downY = lastY = e.getRawY();
                        downAt = lastAt = e.getEventTime();
                        velocityX = velocityY = 0f; reposition = false; swiping = false;
                        return true;
                    case MotionEvent.ACTION_MOVE: {
                        float rawX = e.getRawX(), rawY = e.getRawY();
                        float dx = rawX - downX, dy = rawY - downY;
                        float stepX = rawX - lastX, stepY = rawY - lastY;
                        long dt = Math.max(1L, e.getEventTime() - lastAt);
                        velocityX = stepX * 1000f / dt;
                        velocityY = stepY * 1000f / dt;
                        float travel = (float) Math.hypot(dx, dy);
                        if (!reposition && e.getEventTime() - downAt >= 650L && travel > dp(14)) reposition = true;
                        if (reposition) {
                            fxWhipParams.x = clamp(startX + (int) dx, 0, Math.max(0, sw() - dp(232)));
                            fxWhipParams.y = clamp(startY + (int) dy, 0, Math.max(0, sh() - dp(164)));
                            try { wm.updateViewLayout(arcadeFxWhip, fxWhipParams); } catch (Throwable ignored) { }
                            ribbon.updateGesture(dx, dy, velocityX, velocityY);
                        } else if (travel > dp(5)) {
                            // The ribbon reacts during the swipe. No separate tap/click is required.
                            swiping = true;
                            ribbon.updateGesture(dx, dy, velocityX, velocityY);
                        }
                        lastX = rawX; lastY = rawY; lastAt = e.getEventTime();
                        return true;
                    }
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        if (reposition) {
                            sp.edit().putInt("fx_whip_x", fxWhipParams.x)
                                    .putInt("fx_whip_y", fxWhipParams.y).apply();
                            ribbon.releaseGesture(velocityX, velocityY);
                        } else if (e.getActionMasked() == MotionEvent.ACTION_UP && swiping
                                && Math.hypot(e.getRawX() - downX, e.getRawY() - downY) > dp(13)) {
                            swingArcadeFxWhip(sp.getInt("fx_skin", selectedSkin), velocityX, velocityY);
                        } else {
                            ribbon.releaseGesture(0f, 0f);
                        }
                        return true;
                    default: return true;
                }
            }
        });
        try {
            wm.addView(whip, fxWhipParams);
            sp.edit().putBoolean("fx_whip_visible", true).apply();
            if (swingNow) swingArcadeFxWhip(selectedSkin, 0f, 0f);
        } catch (Throwable error) {
            arcadeFxWhip = null; fxWhipParams = null;
            status("FX overlay gagal dipasang", WARN);
        }
    }

    private void swingArcadeFxWhip(int skin, float velocityX, float velocityY) {
        if (!(arcadeFxWhip instanceof EnergyRibbonView) || !arcadeFxWhip.isAttachedToWindow()) return;
        ((EnergyRibbonView) arcadeFxWhip).startFlick(velocityX, velocityY);
        playArcadeFxBurst(skin);
    }

    private void playArcadeFxBurst(int skin) {
        sp.edit().putInt("fx_skin", skin).apply();
        if (arcadeFxBurst != null) try { if (arcadeFxBurst.isAttachedToWindow()) wm.removeView(arcadeFxBurst); } catch (Throwable ignored) { }
        ArcadeFxBurstView burst = new ArcadeFxBurstView(this, skin);
        WindowManager.LayoutParams p = lp(-1, -1);
        p.flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        p.gravity = Gravity.TOP | Gravity.START;
        try {
            wm.addView(burst, p); arcadeFxBurst = burst;
            try {
                if (arcadeSounds == null) arcadeSounds = new ArcadeSoundEngine(this);
                arcadeSounds.play(skin);
            } catch (Throwable ignored) { }
            ui.postDelayed(() -> {
                if (arcadeFxBurst == burst) {
                    try { if (burst.isAttachedToWindow()) wm.removeView(burst); } catch (Throwable ignored) { }
                    arcadeFxBurst = null;
                }
            }, 1250);
        } catch (Throwable e) { arcadeFxBurst = null; status("FX tidak bisa tampil di layar ini", WARN); }
    }

    private void playArcadeFx(int skin) {
        removeArcadeFxMenu();
        sp.edit().putInt("fx_skin", skin).putBoolean("fx_whip_visible", true).apply();
        showArcadeFxWhip(skin, true);
    }

    private void hideArcadeFxWhip() {
        sp.edit().putBoolean("fx_whip_visible", false).putBoolean("fx_whip_user_hidden", true).apply();
        View old = arcadeFxWhip; arcadeFxWhip = null; fxWhipParams = null;
        if (old instanceof EnergyRibbonView) ((EnergyRibbonView) old).stopAnimation();
        if (old != null) try { if (old.isAttachedToWindow()) wm.removeView(old); } catch (Throwable ignored) { }
    }

    private void removeArcadeFxMenu() {
        View old = arcadeFxMenu; arcadeFxMenu = null;
        if (old != null) try { if (old.isAttachedToWindow()) wm.removeView(old); } catch (Throwable ignored) { }
    }

    private void hideArcadeFxBubble() {
        sp.edit().putBoolean("fx_manual_opt_in", false).putBoolean("fx_enabled", false)
                .putBoolean("fx_hidden", true).putBoolean("fx_whip_visible", false)
                .putBoolean("fx_whip_user_hidden", true).apply();
        removeArcadeFxMenu(); hideArcadeFxWhip();
        View old = arcadeFxBubble; arcadeFxBubble = null; fxParams = null;
        if (old != null) try { if (old.isAttachedToWindow()) wm.removeView(old); } catch (Throwable ignored) { }
        status("FX HIDDEN", MUTE);
    }

    private void removeArcadeFxViews() {
        removeArcadeFxMenu();
        if (arcadeFxWhip instanceof EnergyRibbonView) ((EnergyRibbonView) arcadeFxWhip).stopAnimation();
        View[] views = {arcadeFxBubble, arcadeFxBurst, arcadeFxWhip};
        arcadeFxBubble = null; arcadeFxBurst = null; arcadeFxWhip = null;
        fxParams = null; fxWhipParams = null;
        for (View v : views) if (v != null) try { if (v.isAttachedToWindow()) wm.removeView(v); } catch (Throwable ignored) { }
        try { if (arcadeSounds != null) arcadeSounds.release(); } catch (Throwable ignored) { }
        arcadeSounds = null;
    }

    private void pageStyle() {
        LinearLayout c = newPage();
        c.addView(title("RENDER / DISPLAY PROFILE"), mt(0));
        chips(c, "render_profile", new String[]{"AUTO", "LOW", "60Hz", "MAX"});
        btn1(c, "APPLY DISPLAY PROFILE", this::applyRenderProfile);
        c.addView(title("GRAPHICS PRESET"), mt(4));
        chips(c, "graphics_profile", new String[]{"AUTO", "ULTRA", "BAL", "PERF", "SAFE"});
        btn1(c, "APPLY GRAPHIC PRESET", () -> {
            String res = ProfileEngine.applyGraphics(this, sp.getInt("graphics_profile", 0));
            if (res.startsWith("Izin")) askWrite();
            status(res, res.startsWith("Refresh") ? OK : WARN);
        });
        c.addView(note("Preset display dan grafis yang sudah ada tetap dipertahankan. Minecraft Shader menu lama dihapus; tekstur/shader internal tetap dikendalikan oleh game."), mt(4));
        c.addView(title("SMART SWITCH"), mt(8));
        smartSwitch(c, "frame_opt", IconView.FPS, "FRAME RATE OPT", "Refresh rate tertinggi yang didukung.");
        smartSwitch(c, "thermal_guard", IconView.THERMO, "THERMAL GUARD", "Waspada 42°C • tahan boost 44°C.");
        smartSwitch(c, "battery_profile", IconView.BATTERY, "BATTERY BALANCE", "Mode hemat lokal; refresh rate dibatasi bila diizinkan.");
        c.addView(title("TOUCH SENSITIVITY BOOST"), mt(4));
        smartSwitch(c, "touch_profile", IconView.STYLE, "TOUCH BOOST", "Langsung dari sini • tanpa buka Setelan.");
        if (!sp.contains("touch_hold")) sp.edit().putInt("touch_hold", 1).apply();
        c.addView(title("SENTUH & TAHAN"), mt(2));
        chips(c, "touch_hold", TouchEngine.HOLD_LABEL, () -> {
            if (sp.getBoolean("touch_profile", false)) {
                TouchEngine.setHold(this, sp.getInt("touch_hold", 1));
                status("Sentuh & tahan: " + TouchEngine.HOLD_LABEL[sp.getInt("touch_hold", 1)], OK);
            }
        });
        final TextView touchInfo = note("Membaca key sentuhan Samsung…");
        c.addView(touchInfo, mt(4));
        LinearLayout tr = row();
        ibtn(tr, IconView.TOOLS, "CEK KEY", true, () -> scanTouch(touchInfo));
        c.addView(tr, mt(4));
        scanTouch(touchInfo);

        c.addView(title("GRAPHIC PIXEL BY IMZYY • POTATO RENDER"), mt(12));
        c.addView(note("Mode render pixel menurunkan resolusi logis layar melalui Shizuku. Game benar-benar digambar pada resolusi lebih rendah lalu dibentangkan oleh sistem. Efek berlaku untuk SELURUH layar Android, bukan hanya satu game."), mt(3));
        GraphicPixelPreviewView preview = new GraphicPixelPreviewView(this);
        LinearLayout.LayoutParams pv = new LinearLayout.LayoutParams(-1, dp(142)); pv.topMargin = dp(10);
        c.addView(preview, pv);
        LinearLayout labels = row();
        TextView normal = txt("NATIVE RENDER", 8, MUTE, true); normal.setGravity(Gravity.CENTER);
        TextView pixel = txt("POTATO PIXEL", 8, CY, true); pixel.setGravity(Gravity.CENTER);
        labels.addView(normal, w1(true)); labels.addView(pixel, w1(false)); c.addView(labels, mt(4));

        final TextView renderState = txt(PixelRenderEngine.currentState(sp), 9, sp.getBoolean("pixel_render_original_saved", false) ? OK : MUTE, true);
        c.addView(renderState, mt(8));
        c.addView(title("RENDER SCALE • LOGICAL DISPLAY"), mt(10));
        chips(c, "pixel_render_scale", new String[]{"90%", "80%", "67%", "50%"});
        btn1(c, "APPLY POTATO RENDER", () -> applyPixelResolution(renderState));
        btn1(c, "RESTORE NATIVE RESOLUTION", () -> restorePixelResolution(renderState));
        c.addView(note("90% = ringan • 80% = seimbang • 67% = pixel terlihat • 50% = sangat potato. Perubahan resolusi memengaruhi seluruh UI dan aplikasi, bukan hanya tekstur game. Gunakan RESTORE setelah selesai bermain."), mt(5));

        c.addView(title("PIXEL ACCENT OVERLAY • OPTIONAL"), mt(12));
        final TextView artState = txt(sp.getBoolean("pixel_overlay", false) ? "ART OVERLAY AKTIF" : "ART OVERLAY NONAKTIF", 9, sp.getBoolean("pixel_overlay", false) ? OK : MUTE, true);
        c.addView(artState, mt(4));
        LinearLayout artButtons = row();
        ibtn(artButtons, IconView.CHECK, "SHOW ART", true, () -> {
            sp.edit().putBoolean("pixel_overlay", true).apply();
            showPixelOverlay();
            artState.setText(pixelOverlay != null ? "ART OVERLAY AKTIF" : "OVERLAY PERLU IZIN TAMPIL DI ATAS APLIKASI");
            artState.setTextColor(pixelOverlay != null ? OK : WARN);
        });
        ibtn(artButtons, IconView.CLOSE, "HIDE ART", false, () -> {
            sp.edit().putBoolean("pixel_overlay", false).apply();
            hidePixelOverlay(); artState.setText("ART OVERLAY NONAKTIF"); artState.setTextColor(MUTE);
        });
        c.addView(artButtons, mt(2));
        c.addView(title("ART BLOCK SIZE"), mt(10));
        chips(c, "pixel_block_size", new String[]{"SMALL", "MEDIUM", "LARGE", "XL"}, this::refreshPixelOverlayConfig);
        c.addView(title("ART COLOR PROFILE"), mt(8));
        chips(c, "pixel_palette", new String[]{"MONO", "GALAXY", "MATRIX", "AMBER"}, this::refreshPixelOverlayConfig);
        c.addView(title("ART EFFECT TOGGLES"), mt(10));
        pixelToggleRow(c, "pixel_mosaic", "BLOCK MOSAIC", true);
        pixelToggleRow(c, "pixel_grid", "GRID OUTLINE", true);
        pixelToggleRow(c, "pixel_dither", "DITHER / CHECKER", false);
        pixelToggleRow(c, "pixel_scanlines", "SCANLINES", false);
        pixelToggleRow(c, "pixel_edge_light", "EDGE HIGHLIGHT", false);
        c.addView(note("ART OVERLAY hanya efek dekoratif tambahan. POTATO RENDER di atas adalah bagian yang menurunkan resolusi render sistem secara nyata."), mt(5));
    }

    private void applyPixelResolution(TextView stateView) {
        if (!ShizukuEngine.isRunning()) {
            status("Jalankan Shizuku dahulu untuk Potato Render", WARN);
            requestShizukuPermission();
            return;
        }
        if (!ShizukuEngine.hasPermission()) {
            status("Izinkan Shizuku untuk mengubah resolusi render", WARN);
            requestShizukuPermission();
            return;
        }
        final int[] scales = {90, 80, 67, 50};
        int idx = Math.max(0, Math.min(scales.length - 1, sp.getInt("pixel_render_scale", 0)));
        int percent = scales[idx];
        status("MENERAPKAN POTATO RENDER " + percent + "%…", WARN);
        new Thread(() -> {
            try {
                String result = PixelRenderEngine.apply(sp, percent);
                ui.post(() -> {
                    if (stateView != null) { stateView.setText(PixelRenderEngine.currentState(sp)); stateView.setTextColor(OK); }
                    status(result, OK);
                });
            } catch (Throwable error) {
                ui.post(() -> status("POTATO RENDER GAGAL: " + safeMessage(error), WARN));
            }
        }, "knox-pixel-render-apply").start();
    }

    private void restorePixelResolution(TextView stateView) {
        if (!ShizukuEngine.isRunning() || !ShizukuEngine.hasPermission()) {
            status("Shizuku diperlukan untuk mengembalikan resolusi asli", WARN);
            requestShizukuPermission();
            return;
        }
        status("MENGEMBALIKAN RESOLUSI ASLI…", WARN);
        new Thread(() -> {
            try {
                String result = PixelRenderEngine.restore(sp);
                ui.post(() -> {
                    if (stateView != null) { stateView.setText(PixelRenderEngine.currentState(sp)); stateView.setTextColor(MUTE); }
                    status(result, OK);
                });
            } catch (Throwable error) {
                ui.post(() -> status("RESTORE GAGAL: " + safeMessage(error), WARN));
            }
        }, "knox-pixel-render-restore").start();
    }

    private String safeMessage(Throwable error) {
        String message = error == null ? null : error.getMessage();
        if (message == null || message.trim().isEmpty()) return error == null ? "error" : error.getClass().getSimpleName();
        return message.length() > 180 ? message.substring(0, 180) : message;
    }

    private void pixelToggleRow(LinearLayout parent, String key, String label, boolean defaultValue) {
        LinearLayout line = row();
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setPadding(dp(9), dp(3), dp(8), dp(3));
        line.setBackground(bg(0xFF1B1B1F, 0xFF101013, 10, 0x22FFFFFF));
        TextView text = txt(label, 8, TXT, true);
        line.addView(text, new LinearLayout.LayoutParams(0, dp(42), 1f));
        Switch sw = new Switch(this);
        sw.setChecked(sp.getBoolean(key, defaultValue));
        sw.setOnCheckedChangeListener((button, checked) -> {
            sp.edit().putBoolean(key, checked).apply();
            refreshPixelOverlayConfig();
        });
        line.addView(sw, new LinearLayout.LayoutParams(-2, dp(42)));
        parent.addView(line, mt(4));
    }

    private void configurePixelView(PixelGridOverlayView view) {
        if (view == null || sp == null) return;
        final int[] sizesDp = {12, 18, 24, 32};
        int sizeIndex = Math.max(0, Math.min(sizesDp.length - 1, sp.getInt("pixel_block_size", 2)));
        view.configure(
                sp.getInt("pixel_strength", 2), sizesDp[sizeIndex],
                sp.getInt("pixel_palette", 0),
                sp.getBoolean("pixel_mosaic", true),
                sp.getBoolean("pixel_grid", true),
                sp.getBoolean("pixel_dither", false),
                sp.getBoolean("pixel_scanlines", false),
                sp.getBoolean("pixel_edge_light", false));
    }

    private void refreshPixelOverlayConfig() {
        if (pixelOverlay instanceof PixelGridOverlayView) {
            configurePixelView((PixelGridOverlayView) pixelOverlay);
        }
    }

    private void showPixelOverlay() {
        if (wm == null || !Settings.canDrawOverlays(this)) {
            status("Izinkan Tampil di atas aplikasi untuk Graphic Pixel", WARN);
            return;
        }
        if (pixelOverlay != null && pixelOverlay.isAttachedToWindow()) return;
        PixelGridOverlayView view = new PixelGridOverlayView(this);
        configurePixelView(view);
        WindowManager.LayoutParams p = lp(-1, -1);
        p.flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL;
        p.gravity = Gravity.TOP | Gravity.START;
        try { wm.addView(view, p); pixelOverlay = view; status("Graphic Pixel by Imzyy aktif di atas aplikasi", OK); }
        catch (Throwable e) { pixelOverlay = null; status("Overlay Pixel gagal dipasang: " + e.getClass().getSimpleName(), WARN); }
    }

    private void hidePixelOverlay() {
        if (pixelOverlay != null) {
            try { if (pixelOverlay.isAttachedToWindow()) wm.removeView(pixelOverlay); } catch (Throwable ignored) { }
            pixelOverlay = null;
        }
    }

    private void removePixelOverlay() { hidePixelOverlay(); }

    private void showBottomBanner(String gameLabel) {
        if (wm == null || !Settings.canDrawOverlays(this)) return;
        removeActivationBanner();
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL); card.setGravity(Gravity.CENTER);
        card.setPadding(dp(18), dp(11), dp(18), dp(11));
        GradientDrawable shell = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xF12B2B30, 0xF20A0A0C});
        shell.setCornerRadius(dp(18)); shell.setStroke(dp(1), 0x66FFFFFF); card.setBackground(shell);
        TextView main = txt("IMZYY BOOSTER KNOX DIAKTIFKAN", 10, 0xFFFFFFFF, true);
        main.setGravity(Gravity.CENTER); main.setLetterSpacing(.08f);
        TextView sub = txt(gameLabel == null ? "GAME SESSION" : gameLabel.toUpperCase(Locale.ROOT), 8, 0xFFC8C8CE, true);
        sub.setGravity(Gravity.CENTER); sub.setPadding(0, dp(3), 0, 0);
        card.addView(main); card.addView(sub);
        WindowManager.LayoutParams p = lp(Math.min(sw() - dp(28), dp(300)), -2);
        p.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL; p.y = dp(28);
        p.flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        try {
            wm.addView(card, p); activationBanner = card;
            card.setAlpha(0f); card.setTranslationY(dp(54));
            card.animate().alpha(1f).translationY(0).setDuration(320).start();
            ui.postDelayed(() -> {
                if (activationBanner != card) return;
                card.animate().alpha(0f).translationY(dp(36)).setDuration(260).withEndAction(() -> {
                    try { if (card.isAttachedToWindow()) wm.removeView(card); } catch (Throwable ignored) { }
                    if (activationBanner == card) activationBanner = null;
                }).start();
            }, 2600);
        } catch (Throwable ignored) { activationBanner = null; }
    }

    private void removeActivationBanner() {
        View old = activationBanner; activationBanner = null;
        if (old != null) try { if (old.isAttachedToWindow()) wm.removeView(old); } catch (Throwable ignored) { }
    }

    private void detectForegroundGame() {
        if (!hasUsageAccess()) {
            lastDetectedGamePackage = "";
            return;
        }
        try {
            long now = System.currentTimeMillis();
            UsageStatsManager manager = (UsageStatsManager) getSystemService(USAGE_STATS_SERVICE);
            UsageEvents events = manager.queryEvents(now - 12000, now);
            UsageEvents.Event event = new UsageEvents.Event();
            String foreground = ""; long newest = 0;
            while (events != null && events.hasNextEvent()) {
                events.getNextEvent(event);
                int type = event.getEventType();
                if (type == UsageEvents.Event.ACTIVITY_RESUMED || type == UsageEvents.Event.MOVE_TO_FOREGROUND) {
                    if (event.getTimeStamp() >= newest) { newest = event.getTimeStamp(); foreground = event.getPackageName(); }
                }
            }
            if (foreground.isEmpty()) {
                lastDetectedGamePackage = "";
                return;
            }
            // Do not treat the launcher, settings, or KNOX itself as the active game.
            // This prevents FPS sampling from querying the wrong foreground surface.
            if (!GameDetector.isRecognized(this, foreground)) {
                lastDetectedGamePackage = "";
                return;
            }
            if (!foreground.equals(lastDetectedGamePackage)) {
                lastDetectedGamePackage = foreground;
                showBottomBanner(GameDetector.labelFor(this, foreground));
                sp.edit().putString("saved_game_package", foreground)
                        .putString("saved_game_name", GameDetector.labelFor(this, foreground)).apply();
                final String activePackage = foreground;
                new Thread(() -> GameProfileActivity.applyForLaunch(getApplicationContext(), activePackage),
                        "knox-auto-game-profile").start();
            }
        } catch (Throwable ignored) { }
    }

    /** Cari key Touch sensitivity Samsung di HP ini dan tampilkan hasilnya di floating window. */
    private void scanTouch(final TextView out) {
        new Thread(() -> {
            final ArrayList<String[]> ks = TouchEngine.scan(this);
            ui.post(() -> {
                if (out == null) return;
                if (ks.isEmpty()) { out.setText("Tidak ada key Touch sensitivity di firmware ini. Boost memakai sentuh & tahan cepat (butuh izin adb sekali)."); return; }
                StringBuilder sb = new StringBuilder("Key terdeteksi:");
                for (String[] k : ks) sb.append("\n• ").append(TouchEngine.describe(k));
                out.setText(sb.toString());
            });
        }).start();
    }

    /**
     * Touch Sensitivity Boost langsung dari floating window (tanpa membuka Setelan / aplikasi Samsung).
     * Return true bila perubahan benar-benar tertulis.
     */
    private boolean touchBoost(boolean on, boolean announce) {
        TouchEngine.Result r = TouchEngine.apply(this, on, sp.getInt("touch_hold", 1));
        if (r.needWrite && !Settings.System.canWrite(this)) askWrite();
        sp.edit().putBoolean("touch_profile", on ? r.ok : !r.ok).apply();
        addLog("Touch boost " + (on ? "ON" : "OFF") + ": " + r.msg);
        if (announce) status("Touch: " + r.msg, r.ok ? OK : WARN);
        paintAll();
        return r.ok;
    }

    private void pageTools() {
        LinearLayout c = newPage();
        c.addView(title(AndroidDeviceInfo.label().toUpperCase(Locale.ROOT)), mt(0));
        String game = sp.getString("saved_game_name", "");
        c.addView(title("GAME SESSION"), mt(6));
        LinearLayout gl = row();
        gl.addView(icon(IconView.GAME, 14, TXT));
        TextView gt = txt(game.isEmpty() ? "Belum ada game dipilih" : game, 11, 0xFFFFFFFF, true); gt.setPadding(dp(6), 0, 0, 0);
        gl.addView(gt);
        c.addView(gl, mt(2));
        LinearLayout g1 = row();
        ibtn(g1, IconView.GAME, "PILIH GAME", true, this::pageGamePicker);
        ibtn(g1, IconView.PLAY, "AUTO START", false, this::startGameSession);
        c.addView(g1, mt(6));
        c.addView(title("KEEP GAME / APP PROTECTION"), mt(7));
        TextView protectInfo = note("Lindungi game terpilih dari pembatasan Doze melalui Shizuku. Tanpa Shizuku, buka info aplikasi untuk mengatur Baterai ke Tidak dibatasi.");
        c.addView(protectInfo, mt(2));
        LinearLayout protectRow = row();
        ibtn(protectRow, IconView.SHIELD, "PROTECT GAME", true, () -> setSelectedGameProtection(true));
        ibtn(protectRow, IconView.CLOSE, "RELEASE", false, () -> setSelectedGameProtection(false));
        c.addView(protectRow, mt(3));
        LinearLayout protectRow2 = row();
        ibtn(protectRow2, IconView.BATTERY, "BATTERY SETTINGS", true, this::openSelectedGameBatterySettings);
        ibtn(protectRow2, IconView.SHIELD, "PROTECT KNOX", false, this::antiKill);
        c.addView(protectRow2, mt(3));
        c.addView(title("BOOST"), mt(7));
        LinearLayout b1 = row();
        ibtn(b1, IconView.RAM, "CLEAN RAM", true, () -> boost(1));
        ibtn(b1, IconView.CACHE, "CACHE APP", false, () -> boost(2));
        ibtn(b1, IconView.PING, "PING", false, this::ping);
        c.addView(b1, mt(2));
        c.addView(title("ENERGY LASH OVERLAY"), mt(4));
        LinearLayout fxRow = row();
        ibtn(fxRow, IconView.STYLE, "TAMPILKAN FX", true, this::showArcadeFxBubble);
        ibtn(fxRow, IconView.CLOSE, "HIDE FX", false, this::hideArcadeFxBubble);
        c.addView(fxRow, mt(2));
        c.addView(note("Galaxy Energy Ribbon: efek cahaya abstrak non-kontak. Swipe untuk menggerakkan gelombang dan suara; tahan lalu geser untuk memindahkan."), mt(3));
        c.addView(title("GRAPHIC PIXEL BY IMZYY"), mt(8));
        LinearLayout pixelRow = row();
        ibtn(pixelRow, IconView.STYLE, "POTATO RENDER", true, () -> showTab(2));
        ibtn(pixelRow, IconView.CHECK, sp.getBoolean("pixel_overlay", false) ? "HIDE ART" : "SHOW ART", false, () -> {
            boolean on = !sp.getBoolean("pixel_overlay", false);
            sp.edit().putBoolean("pixel_overlay", on).apply();
            if (on) showPixelOverlay(); else hidePixelOverlay();
            status(on ? "Graphic Pixel diaktifkan" : "Graphic Pixel disembunyikan", on ? OK : MUTE);
        });
        c.addView(pixelRow, mt(2));
        c.addView(note("Potato Render menurunkan resolusi render sistem; opsi visual tambahan tersedia di tab PIXEL."), mt(3));
        c.addView(title("JENDELA MENGAMBANG"), mt(4));
        LinearLayout f1 = row();
        ibtn(f1, IconView.FLOAT, "FLOAT GAME", true, () -> launchFloating(sp.getString("saved_game_package", ""), sp.getString("saved_game_name", ""), 0, true));
        ibtn(f1, IconView.TOOLS, "SETUP", false, this::setupFreeform);
        ibtn(f1, IconView.SHIELD, "ANTI KILL", false, this::antiKill);
        c.addView(f1, mt(2));
        c.addView(note("Atur aplikasi jendela mengambang di tab JENDELA: tambah aplikasi sesukamu, pilih ukuran, lalu FLOAT. Sekali saja tap SETUP: jendela bentuk bebas diaktifkan langsung (butuh izin adb sekali)."), mt(4));
        c.addView(title("IZIN"), mt(4));
        permRow(c, "Ubah setelan sistem", Settings.System.canWrite(this), this::openWriteSettings);
        permRow(c, "Izin adb (touch, animasi, jendela)", GpuEngine.canSecure(this), this::copyAdb);
        permRow(c, "Usage Access", hasUsageAccess(), () -> open(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)));
        permRow(c, "Shizuku (GPU, clear cache, force stop)", ShizukuEngine.hasPermission(), this::requestShizukuPermission);
        permRow(c, "Akses semua file (bersihkan tuntas)", hasAllFiles(), () -> open(new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:" + getPackageName()))));
        permRow(c, "Mikrofon (voice changer)", hasMic(), () -> launchMicPermission(0));
        LinearLayout pr = row();
        ibtn(pr, IconView.PLAY, "REFRESH IZIN", true, () -> { Perm.resetAll(this); showTab(3); status("Izin dicek ulang • yang kurang bisa diminta sekali lagi", OK); });
        c.addView(pr, mt(4));
        c.addView(note("Izin hanya diminta SEKALI. Kalau tadi kamu tolak, tap barisnya atau REFRESH IZIN. Izin adb sekali: tap barisnya untuk menyalin perintah, jalankan lewat debugging nirkabel. Setelah itu Touch, SETUP, animasi, dan DNS aktif otomatis dari sini. Tidak ada izin Aksesibilitas."), mt(4));
        c.addView(title("SHORTCUT"), mt(4));
        LinearLayout s1 = row();
        ibtn(s1, IconView.STYLE, "DISPLAY", true, () -> open(new Intent(Settings.ACTION_DISPLAY_SETTINGS)));
        ibtn(s1, IconView.BATTERY, "BATERAI", false, () -> open(new Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS)));
        ibtn(s1, IconView.APPS, "STORAGE", false, () -> open(new Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS)));
        c.addView(s1, mt(2));
        LinearLayout s2 = row();
        ibtn(s2, IconView.MIC, "VOICE", true, () -> showTab(6));
        ibtn(s2, IconView.LOGO, "BUKA APP", false, () -> open(new Intent(this, MainActivity.class)));
        ibtn(s2, IconView.SHIELD, "IZIN APP", false, () -> open(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()))));
        c.addView(s2, mt(6));
    }

    private void permRow(LinearLayout parent, String name, boolean ok, Runnable fix) {
        LinearLayout r = row();
        r.setPadding(dp(9), dp(7), dp(9), dp(7));
        r.setBackground(bg(0xFF141416, 0xFF0A0A0B, 10, 0x1FFFFFFF));
        TextView n = txt(name, 9, 0xFFF5F5F7, true); n.setSingleLine(true); n.setEllipsize(TextUtils.TruncateAt.END);
        r.addView(n, new LinearLayout.LayoutParams(0, -2, 1));
        r.addView(txt(ok ? "AKTIF" : "AKTIFKAN", 8, ok ? OK : WARN, true));
        if (!ok) r.setOnClickListener(v -> fix.run());
        parent.addView(r, mt(4));
    }

    /** Salin perintah adb sekali (WRITE_SECURE_SETTINGS) ke clipboard. */
    private void copyAdb() {
        try {
            ((ClipboardManager) getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("adb",
                    "adb shell pm grant " + getPackageName() + " android.permission.WRITE_SECURE_SETTINGS"));
            status("Perintah adb disalin • jalankan sekali, lalu semua otomatis", OK);
        } catch (Exception e) { status("Gagal menyalin. Perintah ada di tab GPU.", WARN); }
    }

    /** Jendela bentuk bebas + paksa resizable: ditulis langsung bila izin adb ada, kalau tidak buka Opsi Pengembang. */
    private void setupFreeform() {
        if (GpuEngine.canSecure(this)) {
            try {
                ContentResolver cr = getContentResolver();
                Settings.Global.putInt(cr, "enable_freeform_support", 1);
                Settings.Global.putInt(cr, "force_resizable_activities", 1);
                addLog("Jendela bentuk bebas + paksa resizable: ON");
                status("Jendela mengambang diaktifkan • restart HP sekali bila belum berlaku", OK);
                return;
            } catch (Throwable ignored) { }
        }
        if (Perm.first(this, "freeform")) {
            open(new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS));
            status("Aktifkan 'jendela bentuk bebas' + 'paksa resizable' (atau beri izin adb agar otomatis)", WARN);
        } else status("Jendela bentuk bebas belum aktif • aktifkan di Opsi Pengembang atau beri izin adb sekali", WARN);
    }

    private void antiKill() {
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        if (pm != null && pm.isIgnoringBatteryOptimizations(getPackageName())) {
            status("KNOX sudah diizinkan berjalan tanpa optimasi baterai", OK);
            return;
        }
        try {
            open(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:" + getPackageName())));
            status("Konfirmasi izin baterai untuk KNOX", WARN);
        } catch (Throwable error) {
            try { open(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)); }
            catch (Throwable ignored) { open(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + getPackageName()))); }
        }
    }

    private String selectedProtectionPackage() {
        String pkg = sp.getString("saved_game_package", "");
        if (pkg.isEmpty()) status("Pilih game terlebih dahulu", WARN);
        return pkg;
    }

    private void openSelectedGameBatterySettings() {
        String pkg = selectedProtectionPackage();
        if (pkg.isEmpty()) return;
        try {
            open(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + pkg)));
            status("Atur Baterai aplikasi ke Tidak dibatasi bila tersedia", WARN);
        } catch (Throwable error) { status("Pengaturan baterai aplikasi tidak tersedia", WARN); }
    }

    private void setSelectedGameProtection(boolean enabled) {
        String pkg = selectedProtectionPackage();
        if (pkg.isEmpty()) return;
        if (!ShizukuEngine.hasPermission()) {
            if (enabled) openSelectedGameBatterySettings();
            else status("Untuk melepas Doze allowlist, sambungkan Shizuku lalu coba lagi", WARN);
            return;
        }
        status(enabled ? "Mengaktifkan proteksi Doze game…" : "Melepas proteksi Doze game…", WARN);
        new Thread(() -> {
            boolean success = false;
            String detail;
            try {
                ShizukuEngine.Result result = ShizukuEngine.setDeviceIdleWhitelist(pkg, enabled);
                success = result.isSuccess();
                detail = result.message();
            } catch (Throwable error) {
                detail = error.getClass().getSimpleName() + ": " + String.valueOf(error.getMessage());
            }
            final boolean ok = success;
            final String message = detail;
            ui.post(() -> status(ok
                    ? (enabled ? "Proteksi Doze aktif untuk " : "Proteksi Doze dilepas dari ") + GameDetector.labelFor(this, pkg)
                    : "Proteksi game gagal: " + message, ok ? OK : WARN));
        }, "knox-game-protection").start();
    }

    private void pageGamePicker() {
        if (content == null) return;
        stopLive();
        monitorSetupOverlay = null;
        content.removeAllViews();
        LinearLayout c = newPage();
        LinearLayout head = row();
        LinearLayout back = row(); back.setPadding(0, dp(4), dp(10), dp(4));
        back.addView(icon(IconView.BACK, 13, CY));
        TextView bt = txt("KEMBALI", 9, CY, true); bt.setPadding(dp(3), 0, 0, 0); back.addView(bt);
        back.setOnClickListener(v -> showTab(3));
        head.addView(back); head.addView(txt("PILIH GAME", 10, 0xFFFFFFFF, true));
        c.addView(head, mt(0));
        final PackageManager pm = getPackageManager();
        List<ResolveInfo> apps = pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0);
        Collections.sort(apps, (x, y) -> String.CASE_INSENSITIVE_ORDER.compare(String.valueOf(x.loadLabel(pm)), String.valueOf(y.loadLabel(pm))));
        HashSet<String> seen = new HashSet<>();
        for (ResolveInfo ri : apps) {
            final String pkg = ri.activityInfo.packageName;
            if (pkg.equals(getPackageName()) || !seen.add(pkg)) continue;
            final String label = String.valueOf(ri.loadLabel(pm));
            TextView t = txt(label, 10, 0xFFFFFFFF, true);
            t.setPadding(dp(10), dp(10), dp(10), dp(10));
            t.setBackground(bg(0xFF1A1A1D, 0xFF0E0E10, 10, 0x22FFFFFF));
            t.setOnClickListener(v -> {
                sp.edit().putString("saved_game_package", pkg).putString("saved_game_name", label).apply();
                showTab(3);
                status("Tersimpan: " + label, OK);
            });
            c.addView(t, mt(4));
        }
    }

    // ------------------------------------------------------------ GPU
    private void pageGpu() {
        LinearLayout c = newPage();
        c.addView(title("GPU PERANGKAT"), mt(0));
        LinearLayout card = row();
        card.setPadding(dp(10), dp(9), dp(10), dp(9));
        card.setBackground(bg(0xFF1D1D20, 0xFF0C0C0D, 12, 0x33FFFFFF));
        IconView gi = new IconView(this).set(IconView.GPU, 0xFFFFFFFF, true);
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(dp(26), dp(26)); glp.rightMargin = dp(10);
        card.addView(gi, glp);
        LinearLayout col = new LinearLayout(this); col.setOrientation(LinearLayout.VERTICAL);
        gpuName = txt("Membaca GPU…", 12, 0xFFFFFFFF, true);
        gpuSub = txt("", 8, MUTE, false);
        col.addView(gpuName); col.addView(gpuSub);
        card.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
        c.addView(card, mt(2));
        DisplayMetrics m = getResources().getDisplayMetrics();
        List<Integer> rates = FpsEngine.rates(this);
        final String disp = Math.max(m.widthPixels, m.heightPixels) + "x" + Math.min(m.widthPixels, m.heightPixels)
                + (rates.isEmpty() ? "" : " • hingga " + rates.get(rates.size() - 1) + " Hz");
        new Thread(() -> {
            final String[] g = GpuEngine.info();
            ui.post(() -> {
                if (gpuName == null) return;
                gpuName.setText(g[0]);
                gpuSub.setText(g[1] + " • " + g[2] + "\n" + disp);
            });
        }).start();

        bigButton(c, IconView.BOLT, "OPTIMASI GAME SEKARANG", this::optimizeGame, true);

        c.addView(title("PRESET GPU / PERFORMA"), mt(6));
        chips(c, "gpu_profile", GPU_NAMES);
        btn1(c, "TERAPKAN PRESET", this::applyGpuPreset);
        c.addView(note("PERFORMA: refresh rate maksimum + animasi 0.5x + bersihkan RAM. SEIMBANG: 90 Hz. HEMAT: 60 Hz. AUTO: kembali ke bawaan sistem."), mt(4));

        c.addView(title("ANIMASI SISTEM (BEBAN GPU UI)"), mt(6));
        c.addView(txt(GpuEngine.canSecure(this) ? "Izin animasi: AKTIF" : "Izin animasi: belum (lihat catatan)", 8, GpuEngine.canSecure(this) ? OK : WARN, true), mt(0));
        chips(c, "anim_scale", new String[]{"1.0x", "0.5x", "OFF"});
        btn1(c, "TERAPKAN ANIMASI", () -> {
            float[] v = {1f, .5f, 0f};
            int i = sp.getInt("anim_scale", 0);
            if (GpuEngine.setAnim(this, v[i])) { addLog("Animasi sistem " + (i == 2 ? "OFF" : v[i] + "x")); status("Animasi sistem " + (i == 2 ? "OFF" : v[i] + "x"), OK); }
            else status("Butuh izin sekali lewat adb (lihat catatan)", WARN);
        });

        c.addView(title("PENGATURAN GRAFIS SAMSUNG"), mt(6));
        LinearLayout s1 = row();
        ibtn(s1, IconView.GAME, "GAME LAUNCHER", true, () -> openPkg("com.samsung.android.game.gamehome", "Game Launcher"));
        ibtn(s1, IconView.BOLT, "GAME BOOSTER", false, () -> openPkg("com.samsung.android.game.gametools", "Game Booster"));
        c.addView(s1, mt(2));
        LinearLayout s2 = row();
        ibtn(s2, IconView.TOOLS, "OPSI PENGEMBANG", true, () -> { open(new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)); status("Cari: Force GPU rendering, Force 4x MSAA, Game driver", WARN); });
        ibtn(s2, IconView.STYLE, "DISPLAY", false, () -> open(new Intent(Settings.ACTION_DISPLAY_SETTINGS)));
        c.addView(s2, mt(5));
        btn1(c, "SALIN PERINTAH ADB", this::copyAdb);
        c.addView(note("Catatan jujur: aplikasi biasa tidak bisa overclock GPU atau ganti driver per game tanpa root. Yang dilakukan di sini nyata: kunci refresh rate, kurangi beban animasi, bersihkan RAM/cache, jaga suhu, dan jalan pintas ke Game Booster serta Opsi Pengembang (MSAA, game driver).\n\nIzin animasi (sekali): sambungkan debugging lalu jalankan\nadb shell pm grant com.imzyyknox.gameturbo android.permission.WRITE_SECURE_SETTINGS"), mt(6));
    }

    private void openPkg(String pkg, String name) {
        Intent i = getPackageManager().getLaunchIntentForPackage(pkg);
        if (i == null) { status(name + " tidak terpasang di HP ini", WARN); return; }
        open(i);
    }

    private void applyGpuPreset() {
        int p = sp.getInt("gpu_profile", 0);
        if (p == 0) {
            FpsEngine.reset(this);
            GpuEngine.setAnim(this, 1f);
            sp.edit().remove("fps").apply();
            addLog("GPU AUTO: kembali ke bawaan sistem");
            status("GPU AUTO: bawaan sistem dipulihkan", OK);
            return;
        }
        float anim = p == 1 ? .5f : p == 2 ? .75f : 1f;
        boolean animOk = GpuEngine.setAnim(this, anim);
        setFps(p == 1 ? 0 : p == 2 ? 90 : 60);
        addLog("GPU " + GPU_NAMES[p] + (animOk ? " • animasi " + anim + "x" : " • animasi butuh izin adb"));
    }

    private void optimizeGame() {
        if (thermalBlocked()) return;
        sp.edit().putInt("gpu_profile", 1).apply();
        addLog("Optimasi game: GPU PERFORMA + boost RAM + network");
        applyGpuPreset();
        boost(0);
        netBoost(false);
    }

    // ------------------------------------------------------------ NETWORK GAME
    private void pageNet() {
        LinearLayout c = newPage();
        c.addView(title("KUALITAS JARINGAN GAME"), mt(0));
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(10), dp(9), dp(10), dp(9));
        card.setBackground(bg(0xFF1D1D20, 0xFF0C0C0D, 12, 0x33FFFFFF));
        netLine = txt("Belum diuji", 15, 0xFFFFFFFF, true);
        netSub = txt("Tap UJI JARINGAN untuk ping, jitter, dan packet loss", 8, MUTE, false);
        card.addView(netLine); card.addView(netSub);
        c.addView(card, mt(2));
        String last = sp.getString("net_last", "");
        if (!last.isEmpty()) {
            String[] parts = last.split("\\|", 2);
            netLine.setText(parts[0]);
            if (parts.length > 1) netSub.setText(parts[1]);
        }
        bigButton(c, IconView.PING, "UJI JARINGAN", this::netTest, true);
        bigButton(c, IconView.BOLT, "OPTIMALKAN NETWORK GAME", () -> netBoost(true), false);
        c.addView(title("PENGATURAN"), mt(6));
        smartSwitch(c, "net_boost", IconView.PING, "WI-FI LOW-LATENCY", "Wi-Fi tidak masuk hemat daya selama hub aktif.");
        LinearLayout d = row();
        ibtn(d, IconView.TOOLS, "DNS TERCEPAT", true, this::netDns);
        ibtn(d, IconView.BACK, "PULIHKAN DNS", false, this::netDnsRestore);
        c.addView(d, mt(4));
        String dh = sp.getBoolean("dns_applied", false) ? "DNS pribadi aktif: " + sp.getString("dns_host", "") : "DNS pribadi: bawaan sistem";
        c.addView(note(dh), mt(4));
        c.addView(note("OPTIMALKAN NETWORK GAME melakukan 3 hal nyata: kunci Wi-Fi low-latency, pilih DNS pribadi tercepat (Cloudflare / Google / Quad9, butuh izin adb sekali, bisa dipulihkan), lalu uji ulang kualitasnya. Aplikasi biasa tidak bisa memprioritaskan paket game atau mempercepat server game tanpa root; kecepatan akhir tetap bergantung pada sinyal dan provider."), mt(6));
    }

    private void showQuality(NetEngine.Quality q) {
        String head = q.avg >= 0 ? q.rating + " • " + q.avg + " ms" : q.rating;
        StringBuilder sb = new StringBuilder();
        if (q.avg >= 0) sb.append("Ping terbaik ").append(q.best).append(" ms • jitter ").append(q.jitter).append(" ms • loss ").append(q.loss).append("%\n");
        sb.append(q.link);
        if (!q.tip.isEmpty()) sb.append("\n").append(q.tip);
        sp.edit().putString("net_last", head + "|" + sb).apply();
        if (netLine != null) netLine.setText(head);
        if (netSub != null) netSub.setText(sb.toString());
    }

    private void netTest() {
        if (netBusy) { status("Sedang menguji…", WARN); return; }
        netBusy = true;
        status("Menguji jaringan…", WARN);
        new Thread(() -> {
            final NetEngine.Quality q = NetEngine.measure(this);
            ui.post(() -> {
                netBusy = false;
                showQuality(q);
                String m = q.avg >= 0 ? "Jaringan " + q.rating + " • " + q.avg + " ms • loss " + q.loss + "%" : "Tidak ada internet";
                addLog(m);
                status(m, q.avg >= 0 ? OK : BAD);
            });
        }).start();
    }

    /** Optimasi network game: Wi-Fi low-latency + DNS pribadi tercepat (bila ada izin adb) + uji ulang. */
    private void netBoost(final boolean announce) {
        if (netBusy) { if (announce) status("Sedang berjalan…", WARN); return; }
        netBusy = true;
        final boolean held = NetEngine.lockOn(this);
        sp.edit().putBoolean("net_boost", held).apply();
        if (announce) status("Mengoptimalkan network game…", WARN);
        new Thread(() -> {
            String dns;
            if (NetEngine.canSecure(this)) {
                int[] best = NetEngine.fastestDns();
                if (best != null && NetEngine.applyDns(this, NetEngine.DNS_HOST[best[0]])) dns = "DNS " + NetEngine.DNS_NAME[best[0]] + " " + best[1] + " ms";
                else dns = "DNS tidak diubah";
            } else dns = "DNS butuh izin adb sekali";
            final String dnsMsg = dns;
            final NetEngine.Quality q = NetEngine.measure(this);
            ui.post(() -> {
                netBusy = false;
                String msg = (held ? "Wi-Fi low-latency ON" : "Wi-Fi lock tidak aktif") + " • " + dnsMsg + " • " + q.rating + (q.avg >= 0 ? " " + q.avg + " ms" : "");
                addLog(msg);
                if (announce) status(msg, q.avg >= 0 ? OK : WARN);
                showQuality(q);
                if (curTab == TAB_NET) showTab(TAB_NET);
            });
        }).start();
    }

    private void netDns() {
        if (!NetEngine.canSecure(this)) { copyAdb(); status("DNS butuh izin adb sekali • perintah disalin, atau atur manual: DNS Pribadi", WARN); return; }
        if (netBusy) { status("Sedang berjalan…", WARN); return; }
        netBusy = true;
        status("Mencari DNS tercepat…", WARN);
        new Thread(() -> {
            final int[] best = NetEngine.fastestDns();
            final boolean ok = best != null && NetEngine.applyDns(this, NetEngine.DNS_HOST[best[0]]);
            ui.post(() -> {
                netBusy = false;
                String m = ok ? "DNS pribadi: " + NetEngine.DNS_NAME[best[0]] + " (" + best[1] + " ms)" : "Semua DNS gagal dijangkau / izin ditolak";
                addLog(m);
                status(m, ok ? OK : WARN);
                if (curTab == TAB_NET) showTab(TAB_NET);
            });
        }).start();
    }

    private void netDnsRestore() {
        boolean ok = NetEngine.restoreDns(this);
        String m = ok ? "DNS pribadi dipulihkan ke pengaturan semula" : "Tidak ada perubahan DNS dari IMZYY untuk dipulihkan";
        addLog(m);
        status(m, ok ? OK : MUTE);
        if (curTab == TAB_NET) showTab(TAB_NET);
    }

    // ------------------------------------------------------------ Shizuku / Android Game Mode
    private void pageShizuku() {
        LinearLayout c = newPage();
        c.addView(title("ADVANCED SYSTEM ACCESS"), mt(0));
        c.addView(note("Shizuku dipakai hanya untuk perintah sistem yang memang didukung firmware. Profil KNOX lokal tetap bisa digunakan tanpa Shizuku."), mt(2));
        shizukuState = txt("Memeriksa Shizuku…", 9, CY, true);
        shizukuState.setPadding(dp(10), dp(10), dp(10), dp(10));
        shizukuState.setBackground(bg(0xFF161618, 0xFF0B0B0C, 12, 0x33FFFFFF));
        c.addView(shizukuState, mt(8));
        btn1(c, "BUKA / AKTIFKAN SHIZUKU", this::openShizuku);
        btn1(c, "MINTA IZIN SHIZUKU", this::requestShizukuPermission);
        c.addView(title("IZIN SISTEM TAMBAHAN"), mt(8));
        btn1(c, "AKTIFKAN WRITE_SECURE_SETTINGS", this::grantSecureSettings);

        c.addView(title("ANTI MATI • FLOATING"), mt(10));
        c.addView(note("Shizuku membebaskan KNOX dari pembatasan baterai dan background (Doze allowlist, RUN_IN_BACKGROUND, bucket aktif) supaya floating tidak dibunuh sistem. Tanpa Shizuku, atur Baterai KNOX ke Tanpa batasan."), mt(2));
        btn1(c, "KUNCI ANTI-MATI (SHIZUKU)", () -> hardenSelfAsync(true));
        btn1(c, "BATERAI: TANPA BATASAN", this::antiKill);
        c.addView(title("KENAPA FLOATING MATI?"), mt(10));
        final String deathReport = CrashGuard.report(this);
        TextView death = txt(deathReport, 8, MUTE, false);
        death.setPadding(dp(8), dp(7), dp(8), dp(7));
        death.setBackground(bg(0xFF17171A, 0xFF101012, 10, 0x22FFFFFF));
        c.addView(death, mt(4));
        btn1(c, "SALIN LAPORAN", () -> {
            try {
                ((ClipboardManager) getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("knox-laporan", CrashGuard.report(this)));
                status("Laporan disalin • tempel ke chat", OK);
            } catch (Throwable error) { status("Gagal menyalin laporan", WARN); }
        });

        c.addView(title("ANDROID GAME MODE • OPSIONAL"), mt(10));
        String pkg = selectedGamePackage();
        TextView selected = txt(pkg.isEmpty() ? "Pilih game dari TOOLS > PILIH GAME" : "TARGET  •  " + gameLabel(pkg) + "\n" + pkg, 8, MUTE, false);
        c.addView(selected, mt(3));
        gameModeResult = txt("API Android opsional. Tidak semua game mendeklarasikan mode Performance/Battery; preset KNOX di bawah tetap bekerja tanpa Shizuku.", 8, MUTE, false);
        gameModeResult.setPadding(dp(8), dp(7), dp(8), dp(7));
        gameModeResult.setBackground(bg(0xFF17171A, 0xFF101012, 10, 0x22FFFFFF));
        c.addView(gameModeResult, mt(5));
        btn1(c, "CEK MODE SISTEM", () -> runGameMode("check"));
        LinearLayout modes1 = row();
        btn(modes1, "PERFORMANCE", true, () -> runGameMode("performance"));
        c.addView(modes1, mt(5));
        LinearLayout modes2 = row();
        btn(modes2, "BATTERY", true, () -> runGameMode("battery"));
        btn(modes2, "STANDARD / RESET", false, () -> runGameMode("standard"));
        c.addView(modes2, mt(5));

        c.addView(title("KNOX GAME MODES • TANPA SHIZUKU"), mt(12));
        localModeResult = txt("Profil lokal untuk aplikasi yang dipilih. Perubahan hanya memakai fungsi yang didukung Android/perangkat.", 8, MUTE, false);
        localModeResult.setPadding(dp(8), dp(7), dp(8), dp(7));
        localModeResult.setBackground(bg(0xFF17171A, 0xFF101012, 10, 0x22FFFFFF));
        c.addView(localModeResult, mt(4));
        LinearLayout local1 = row();
        btn(local1, "PERFORMANCE", true, () -> applyLocalGameMode(GameModeEngine.PERFORMANCE));
        btn(local1, "LOW LATENCY", false, () -> applyLocalGameMode(GameModeEngine.LOW_LATENCY));
        c.addView(local1, mt(5));
        LinearLayout local2 = row();
        btn(local2, "BALANCED", true, () -> applyLocalGameMode(GameModeEngine.BALANCED));
        btn(local2, "BATTERY", false, () -> applyLocalGameMode(GameModeEngine.BATTERY));
        c.addView(local2, mt(5));
        LinearLayout local3 = row();
        btn(local3, "TOUCH PRECISION", true, () -> applyLocalGameMode(GameModeEngine.TOUCH));
        btn(local3, "COOL SESSION", false, () -> applyLocalGameMode(GameModeEngine.COOL));
        c.addView(local3, mt(5));

        c.addView(title("RENDERING OVERRIDE • SHIZUKU"), mt(12));
        renderModeResult = txt("Downscale dan batas FPS per aplikasi melalui Android GameManager. Ini bukan pengganti renderer atau shader; perlu Shizuku dan dukungan firmware.", 8, MUTE, false);
        renderModeResult.setPadding(dp(8), dp(7), dp(8), dp(7));
        renderModeResult.setBackground(bg(0xFF17171A, 0xFF101012, 10, 0x22FFFFFF));
        c.addView(renderModeResult, mt(4));
        LinearLayout render1 = row();
        btn(render1, "100%", true, () -> applyGameRender("disable", 60));
        btn(render1, "90%", false, () -> applyGameRender("0.9", 60));
        btn(render1, "80%", false, () -> applyGameRender("0.8", 60));
        btn(render1, "70%", false, () -> applyGameRender("0.7", 60));
        c.addView(render1, mt(5));
        c.addView(title("FPS OVERRIDE"), mt(5));
        LinearLayout render2 = row();
        final int savedRenderFps = pkg.isEmpty() ? 60
                : sp.getInt(renderFpsKey(pkg), sp.getInt("game_render_fps", 60));
        int[] fpsValues = {0, 30, 45, 60, 90, 120};
        for (int i = 0; i < fpsValues.length; i++) {
            final int fps = fpsValues[i];
            btn(render2, fps == 0 ? "AUTO" : String.valueOf(fps), fps == savedRenderFps,
                    () -> applyGameRender(selectedRenderScale(), fps));
        }
        c.addView(render2, mt(4));
        btn1(c, "RESET RENDER OVERRIDE", this::resetGameRender);

        c.addView(title("RECOVERY"), mt(12));
        LinearLayout auto = row();
        auto.setPadding(dp(10), dp(10), dp(8), dp(10));
        auto.setBackground(bg(0xFF161618, 0xFF0B0B0C, 12, 0x22FFFFFF));
        LinearLayout autoText = new LinearLayout(this); autoText.setOrientation(LinearLayout.VERTICAL);
        autoText.addView(txt("Pulihkan floating panel setelah reboot", 9, TXT, true));
        autoText.addView(txt("START STICKY + recovery alarm saat sistem menghentikan service.", 8, MUTE, false));
        auto.addView(autoText, new LinearLayout.LayoutParams(0, -2, 1));
        Switch autoSwitch = new Switch(this); tintSwitch(autoSwitch);
        autoSwitch.setChecked(sp.getBoolean("auto_start", true));
        autoSwitch.setOnCheckedChangeListener((v, on) -> {
            sp.edit().putBoolean("auto_start", on).apply();
            status(on ? "Auto recovery setelah reboot aktif" : "Auto recovery dimatikan", on ? OK : MUTE);
        });
        auto.addView(autoSwitch);
        c.addView(auto, mt(4));
        refreshShizukuState();
    }

    private void applyLocalGameMode(String mode) {
        final String pkg = selectedGamePackage();
        if (pkg.isEmpty()) { status("Pilih aplikasi/game terlebih dahulu", WARN); pageGamePicker(); return; }
        if (localModeResult != null) localModeResult.setText("Menerapkan profil KNOX…");
        new Thread(() -> {
            final String message = GameModeEngine.applyLocal(this, pkg, mode);
            final boolean applied = !message.startsWith("Pilih aplikasi") && !message.startsWith("Aplikasi tidak ditemukan");
            ui.post(() -> {
                if (localModeResult != null) localModeResult.setText(message);
                status(applied ? "KNOX game profile diterapkan" : "Game profile gagal diterapkan", applied ? OK : WARN);
                addLog("KNOX local game mode " + mode + " • " + pkg + ": " + message);
            });
        }, "knox-local-game-mode").start();
    }

    private void applyGameRender(String scale, int fps) {
        final String pkg = selectedGamePackage();
        if (pkg.isEmpty()) { status("Pilih aplikasi/game terlebih dahulu", WARN); pageGamePicker(); return; }
        if (!ShizukuEngine.isRunning() || !ShizukuEngine.hasPermission()) {
            if (renderModeResult != null) renderModeResult.setText("Render override Android perlu Shizuku aktif dan izin disetujui. KNOX Local Game Modes tetap bisa dipakai tanpa Shizuku.");
            status("Render override perlu izin Shizuku", WARN);
            return;
        }
        if (renderModeResult != null) renderModeResult.setText("Menerapkan render " + scale + " • " + fps + " FPS…");
        new Thread(() -> {
            boolean ok = false; String message;
            try {
                ShizukuEngine.Result result = ShizukuEngine.setGameRendering(pkg, scale, fps);
                ok = result.isSuccess(); message = result.message();
            } catch (Throwable e) { message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage(); }
            final boolean success = ok; final String detail = message;
            ui.post(() -> {
                if (success) sp.edit().putString(renderScaleKey(pkg), scale).putInt(renderFpsKey(pkg), fps)
                        .putString("game_render_scale", scale).putInt("game_render_fps", fps).apply();
                String label = success ? "Render override diterapkan" : "Firmware/GameManager menolak render override";
                if (renderModeResult != null) renderModeResult.setText(label + "\n" + detail);
                status(label, success ? OK : WARN);
                addLog("Game render " + pkg + " scale=" + scale + " fps=" + fps + ": " + detail);
            });
        }, "knox-game-render").start();
    }

    private void resetGameRender() {
        final String pkg = selectedGamePackage();
        if (pkg.isEmpty()) { status("Pilih aplikasi/game terlebih dahulu", WARN); pageGamePicker(); return; }
        if (!ShizukuEngine.isRunning() || !ShizukuEngine.hasPermission()) { status("Reset render perlu izin Shizuku", WARN); return; }
        new Thread(() -> {
            boolean ok = false; String detail;
            try { ShizukuEngine.Result r = ShizukuEngine.resetGameRendering(pkg); ok = r.isSuccess(); detail = r.message(); }
            catch (Throwable e) { detail = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage(); }
            final boolean success = ok; final String msg = detail;
            ui.post(() -> {
                if (success) sp.edit().putString(renderScaleKey(pkg), "disable").putInt(renderFpsKey(pkg), 0)
                        .putString("game_render_scale", "disable").putInt("game_render_fps", 0).apply();
                if (renderModeResult != null) renderModeResult.setText((success ? "Render override direset" : "Reset render gagal") + "\n" + msg);
                status(success ? "Render kembali ke konfigurasi sistem" : "Reset render ditolak", success ? OK : WARN);
            });
        }, "knox-game-render-reset").start();
    }

    private String selectedGamePackage() {
        String pkg = sp.getString("saved_game_package", "");
        return pkg == null ? "" : pkg.trim();
    }

    private String renderScaleKey(String pkg) { return "game_profile." + pkg + ".render_scale"; }
    private String renderFpsKey(String pkg) { return "game_profile." + pkg + ".render_fps"; }
    private String selectedRenderScale() {
        String pkg = selectedGamePackage();
        return pkg.isEmpty() ? "disable" : sp.getString(renderScaleKey(pkg), sp.getString("game_render_scale", "disable"));
    }

    private String gameLabel(String pkg) {
        try { return String.valueOf(getPackageManager().getApplicationLabel(getPackageManager().getApplicationInfo(pkg, 0))); }
        catch (Exception ignored) { return pkg; }
    }

    private void refreshShizukuState() {
        if (shizukuState == null) return;
        boolean runningNow = ShizukuEngine.isRunning();
        boolean granted = runningNow && ShizukuEngine.hasPermission();
        String value;
        if (!runningNow) value = "SHIZUKU OFFLINE • mulai service Shizuku terlebih dahulu";
        else if (!granted) value = "TERHUBUNG • izin untuk IMZYY belum diberikan";
        else {
            int uid = ShizukuEngine.uid();
            value = "SHIZUKU SIAP • " + (uid == 0 ? "ROOT" : uid == 2000 ? "ADB / SHELL" : "UID " + uid);
        }
        shizukuState.setText(value);
        shizukuState.setTextColor(granted ? 0xFF9BE7B0 : runningNow ? 0xFFDADAE0 : 0xFFE5E5E8);
    }

    private void openShizuku() {
        Intent launch = getPackageManager().getLaunchIntentForPackage("moe.shizuku.privileged.api");
        if (launch != null) { launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); open(launch); }
        else open(new Intent(Intent.ACTION_VIEW, Uri.parse("https://shizuku.rikka.app/download/")));
    }

    private void requestShizukuPermission() {
        if (!ShizukuEngine.isRunning()) {
            status("Shizuku belum berjalan • buka aplikasi Shizuku dulu", WARN);
            openShizuku();
            return;
        }
        if (ShizukuEngine.hasPermission()) { refreshShizukuState(); status("Izin Shizuku sudah aktif", OK); return; }
        try { Shizuku.requestPermission(ShizukuEngine.REQUEST_CODE); }
        catch (Throwable e) { status("Gagal meminta izin: " + e.getMessage(), BAD); }
    }

    private void grantSecureSettings() {
        if (!ShizukuEngine.isRunning()) { status("Shizuku belum berjalan", WARN); openShizuku(); return; }
        if (!ShizukuEngine.hasPermission()) { requestShizukuPermission(); return; }
        status("Meminta izin WRITE_SECURE_SETTINGS…", WARN);
        new Thread(() -> {
            String message;
            boolean success;
            try {
                ShizukuEngine.Result result = ShizukuEngine.grantSecureSettings(getPackageName());
                success = result.isSuccess();
                message = result.message();
            } catch (Throwable e) {
                success = false;
                message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            }
            final boolean okay = success;
            final String detail = message;
            ui.post(() -> {
                boolean active = GpuEngine.canSecure(FloatingService.this);
                String state = active ? "WRITE_SECURE_SETTINGS aktif" : detail;
                addLog("Shizuku permission grant: " + state);
                status(active ? state : "Izin tidak berhasil diberikan", active ? OK : WARN);
                if (gameModeResult != null && curTab == TAB_SYSTEM) gameModeResult.setText(state);
            });
        }, "imzyy-shizuku-grant").start();
    }

    private void runGameMode(String mode) {
        final String pkg = selectedGamePackage();
        if (pkg.isEmpty()) { status("Pilih game di aplikasi utama dahulu", WARN); pageGamePicker(); return; }
        if ("check".equals(mode)) {
            if (!ShizukuEngine.isRunning() || !ShizukuEngine.hasPermission()) {
                if (gameModeResult != null) gameModeResult.setText("Android GameManager membutuhkan Shizuku. Profil KNOX lokal tersedia di bawah dan tidak membutuhkan Shizuku.");
                status("KNOX Local Game Modes siap tanpa Shizuku", OK);
                return;
            }
        } else if (!ShizukuEngine.isRunning() || !ShizukuEngine.hasPermission()) {
            String local = "performance".equals(mode) ? GameModeEngine.PERFORMANCE
                    : "battery".equals(mode) ? GameModeEngine.BATTERY : GameModeEngine.BALANCED;
            applyLocalGameMode(local);
            if (gameModeResult != null) gameModeResult.setText("Android Game Mode dilewati. Profil lokal KNOX diterapkan tanpa Shizuku.");
            return;
        }
        if (gameModeResult != null) gameModeResult.setText("Memeriksa Android GameManager…");
        new Thread(() -> {
            String message; boolean okay = false; boolean localFallback = false;
            try {
                ShizukuEngine.Result result = "check".equals(mode)
                        ? ShizukuEngine.checkGameModes(pkg)
                        : ShizukuEngine.runGameMode(mode, pkg);
                okay = result.isSuccess(); message = result.message();
                if (!okay && !"check".equals(mode)) {
                    String local = "performance".equals(mode) ? GameModeEngine.PERFORMANCE
                            : "battery".equals(mode) ? GameModeEngine.BATTERY : GameModeEngine.BALANCED;
                    String localMessage = GameModeEngine.applyLocal(this, pkg, local);
                    message = "Android GameManager tidak menerima mode ini. " + message + "\nKNOX local fallback: " + localMessage;
                    localFallback = true;
                }
            } catch (Throwable e) {
                message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                if (!"check".equals(mode)) {
                    String local = "performance".equals(mode) ? GameModeEngine.PERFORMANCE
                            : "battery".equals(mode) ? GameModeEngine.BATTERY : GameModeEngine.BALANCED;
                    message = "Android GameManager gagal: " + message + "\nKNOX local fallback: " + GameModeEngine.applyLocal(this, pkg, local);
                    localFallback = true;
                }
            }
            final String finalMessage = message; final boolean success = okay; final boolean fallback = localFallback;
            ui.post(() -> {
                refreshShizukuState();
                if (gameModeResult != null) gameModeResult.setText(finalMessage);
                status(success ? "Android Game Mode diterapkan" : fallback ? "KNOX local game mode aktif" : "Mode ini tidak didukung aplikasi/firmware", success || fallback ? OK : WARN);
                addLog("Game Mode " + mode + " • " + pkg + ": " + finalMessage);
            });
        }, "imzyy-game-mode").start();
    }

    private void pageInfo() {
        LinearLayout c = newPage();
        IconView logo = new IconView(this).set(IconView.LOGO, 0xFFFFFFFF, true);
        LinearLayout.LayoutParams lg = new LinearLayout.LayoutParams(dp(54), dp(54)); lg.gravity = Gravity.CENTER_HORIZONTAL; lg.topMargin = dp(8);
        c.addView(logo, lg);
        TextView n = txt("GAME TURBO", 18, 0xFFFFFFFF, true); n.setGravity(Gravity.CENTER); n.setLetterSpacing(.14f);
        c.addView(n, mt(6));
        TextView by = txt("BY IMZYYKNOX", 11, CY, true); by.setGravity(Gravity.CENTER); by.setLetterSpacing(.22f);
        c.addView(by, mt(2));
        TextView ver = txt("Galaxy Performance Suite • v9.1.4", 8, MUTE, false); ver.setGravity(Gravity.CENTER);
        c.addView(ver, mt(4));
        c.addView(title("CREDIT"), mt(10));
        c.addView(txt("Game Turbo by ImzyyKnox\nDesain, kode & konsep: ImzyyKnox", 10, 0xFFC9C9CF, false), mt(0));
        c.addView(title("CATATAN"), mt(6));
        c.addView(note("• Bubble dan panel memiliki posisi tersimpan serta dipulihkan setelah reboot jika Auto Recovery aktif.\n• Shizuku hanya diperlukan untuk fitur GameManager/render override sistem; KNOX local game modes tetap berjalan tanpanya.\n• Refresh rate layar: nyata, via izin Ubah setelan sistem.\n• Optimalkan Ponsel, Touch boost, FPS, GPU, Voice: jalan langsung dari floating window.\n• Touch boost mencari key Touch sensitivity Samsung sendiri, tanpa buka Setelan.\n• Clear cache & Force Stop per aplikasi: lewat Shizuku (tanpa Aksesibilitas), progres tampil di LOG. GPU/CPU sistem juga dibaca lewat Shizuku.\n• Jendela mengambang antar aplikasi: perlu opsi jendela bentuk bebas di Opsi Pengembang (sekali saja).\n• Daftar app aktif memakai Usage Access (aplikasi yang dipakai ≤ 2 jam terakhir).\n• Graphic Pixel adalah lapisan tampilan transparan untuk semua aplikasi, bukan shader atau pengganti tekstur internal game."), mt(0));
    }

    // ------------------------------------------------------------ apps / cache pages
    private boolean hasUsageAccess() {
        try {
            AppOpsManager ops = (AppOpsManager) getSystemService(APP_OPS_SERVICE);
            return ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, android.os.Process.myUid(), getPackageName()) == AppOpsManager.MODE_ALLOWED;
        } catch (Exception e) { return false; }
    }

    private String sizeText(long b) {
        if (b < 1024) return b + " B";
        if (b < 1024L * 1024) return String.format(Locale.US, "%.0f KB", b / 1024d);
        if (b < 1024L * 1024 * 1024) return String.format(Locale.US, "%.1f MB", b / (1024d * 1024));
        return String.format(Locale.US, "%.2f GB", b / (1024d * 1024 * 1024));
    }

    private ArrayList<String> getFavs() {
        ArrayList<String> out = new ArrayList<>();
        String raw = sp.getString("float_pkgs", "");
        PackageManager pm = getPackageManager();
        for (String x : raw.split(",")) {
            if (x.isEmpty() || out.contains(x)) continue;
            if (pm.getLaunchIntentForPackage(x) != null) out.add(x);
        }
        return out;
    }

    private void setFavs(List<String> l) { sp.edit().putString("float_pkgs", TextUtils.join(",", l)).apply(); }

    private String labelOf(String pkg) {
        try { return String.valueOf(getPackageManager().getApplicationLabel(getPackageManager().getApplicationInfo(pkg, 0))); }
        catch (Exception e) { return pkg; }
    }

    private void pageApps(final boolean runningMode) {
        LinearLayout c = newPage();
        if (ShizukuEngine.hasPermission()) {
            c.addView(txt("Shizuku aktif • CLEAR/STOP langsung, tanpa membuka aplikasi", 8, OK, true), mt(0));
        } else {
            TextView warn = txt("CLEAR/STOP aplikasi lain butuh Shizuku (sekali saja). Ketuk di sini.", 8, TXT, true);
            warn.setPadding(dp(8), dp(6), dp(8), dp(6));
            warn.setBackground(bg(0xFF2A2A2D, 0xFF1A1A1C, 10, 0x66FFFFFF));
            warn.setOnClickListener(v -> requestShizukuPermission());
            c.addView(warn, mt(2));
        }
        if (runningMode) {
            c.addView(title("JENDELA APLIKASI • UKURAN"), mt(2));
            chips(c, "float_size", new String[]{"SEDANG", "KECIL", "BESAR"});
            c.addView(title("APLIKASI PILIHANMU"), mt(2));
            ArrayList<String> favs = getFavs();
            if (favs.isEmpty()) c.addView(note("Belum ada aplikasi. Tap TAMBAH untuk memilih aplikasi yang mau dibuka di jendela mengambang."), mt(2));
            int idx = 0;
            for (final String pkg : favs) {
                final String label = labelOf(pkg); final int at = idx++;
                LinearLayout item = row();
                item.setPadding(dp(8), dp(6), dp(5), dp(6));
                item.setBackground(bg(0xFF1A1A1D, 0xFF0E0E10, 10, 0x22FFFFFF));
                TextView nm = txt(label, 10, 0xFFFFFFFF, true); nm.setSingleLine(true); nm.setEllipsize(TextUtils.TruncateAt.END);
                item.addView(nm, new LinearLayout.LayoutParams(0, -2, 1));
                item.addView(iconBtn(IconView.FLOAT, 0xFFFFFFFF, () -> launchFloating(pkg, label, at, true)));
                item.addView(iconBtn(IconView.CLOSE, 0xFFFFFFFF, () -> {
                    ArrayList<String> l = getFavs(); l.remove(pkg); setFavs(l); showTab(TAB_APPS); addLog("Dihapus dari jendela: " + label);
                }));
                c.addView(item, mt(4));
            }
            LinearLayout fa = row();
            ibtn(fa, IconView.PLUS, "TAMBAH", true, this::pageFloatPicker);
            ibtn(fa, IconView.FLOAT, "BUKA SEMUA", false, this::floatAll);
            c.addView(fa, mt(6));
            c.addView(title("AKTIF ≤ 2 JAM • FLOAT / STOP / CLEAR"), mt(6));
        } else {
            c.addView(title("BERSIHKAN CACHE • TANPA BUKA APLIKASI"), mt(2));
            bigButton(c, IconView.CACHE, "CLEAR CACHE SEKARANG", this::clearAllCache, true);
            bigButton(c, IconView.SHIELD, "BERSIHKAN TUNTAS (SISTEM)", this::systemClean, false);
            c.addView(note("CLEAR CACHE SEKARANG: langsung di sini, tanpa dialog, tanpa membuka aplikasi. Android sendiri yang melepas cache aplikasi lain, jadi sebagian cache yang masih dalam kuota bisa tertahan. BERSIHKAN TUNTAS: dialog resmi Android, tekan Hapus sekali untuk semua aplikasi (butuh Akses semua file sekali). PER APP: Shizuku membersihkan satu per satu di latar belakang."), mt(4));
            c.addView(title("SEMUA APLIKASI BERCACHE • TAP SAPU = BERSIHKAN"), mt(4));
        }
        LinearLayout acts = row();
        ibtn(acts, IconView.PLAY, "REFRESH", true, this::reloadApps);
        if (runningMode) ibtn(acts, IconView.STOP, "STOP SEMUA", false, this::stopAll);
        if (!runningMode) ibtn(acts, IconView.CACHE, "PER APP", false, this::deepClean);
        ibtn(acts, IconView.CLOSE, "BATAL", false, this::cancelCacheJob);
        c.addView(acts, mt(6));
        c.addView(title("LOG"), mt(6));
        logBox = new LinearLayout(this);
        logBox.setOrientation(LinearLayout.VERTICAL);
        c.addView(logBox, mt(2));
        renderLog();
        appSummary = txt("Memuat…", 8, CY, true);
        c.addView(appSummary, mt(8));
        appList = new LinearLayout(this);
        appList.setOrientation(LinearLayout.VERTICAL);
        c.addView(appList, mt(2));
        lastRows.clear();
        reloadApps();
    }

    private void addLog(String m) {
        String t = new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date());
        LOG.add(t + "  " + m);
        while (LOG.size() > 80) LOG.remove(0);
        renderLog();
    }

    private void renderLog() {
        if (logBox == null) return;
        logBox.removeAllViews();
        logBox.setPadding(dp(8), dp(6), dp(8), dp(6));
        logBox.setBackground(bg(0xFF0E0E10, 0xFF070708, 10, 0x22FFFFFF));
        if (LOG.isEmpty()) { logBox.addView(note("Belum ada aktivitas. Progres clear cache dan force stop tampil di sini. PER APP membuka Info Aplikasi satu per satu.")); return; }
        int from = Math.max(0, LOG.size() - 7);
        for (int i = LOG.size() - 1; i >= from; i--) {
            TextView t = txt(LOG.get(i), 8, i == LOG.size() - 1 ? TXT : MUTE, false);
            t.setTypeface(Typeface.MONOSPACE); t.setSingleLine(true); t.setEllipsize(TextUtils.TruncateAt.END);
            logBox.addView(t);
        }
    }

    /** Pilih aplikasi apa saja yang mau dipakai di jendela mengambang (tap untuk tambah / hapus). */
    private void pageFloatPicker() {
        if (content == null) return;
        stopLive();
        monitorSetupOverlay = null;
        content.removeAllViews();
        LinearLayout c = newPage();
        LinearLayout head = row();
        LinearLayout back = row(); back.setPadding(0, dp(4), dp(10), dp(4));
        back.addView(icon(IconView.BACK, 13, CY));
        TextView bt = txt("SELESAI", 9, CY, true); bt.setPadding(dp(3), 0, 0, 0); back.addView(bt);
        back.setOnClickListener(v -> showTab(TAB_APPS));
        head.addView(back); head.addView(txt("TAMBAH APLIKASI JENDELA", 10, 0xFFFFFFFF, true));
        c.addView(head, mt(0));
        final PackageManager pm = getPackageManager();
        List<ResolveInfo> apps = pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0);
        Collections.sort(apps, (x, y) -> String.CASE_INSENSITIVE_ORDER.compare(String.valueOf(x.loadLabel(pm)), String.valueOf(y.loadLabel(pm))));
        final ArrayList<String> favs = getFavs();
        HashSet<String> seen = new HashSet<>();
        for (ResolveInfo ri : apps) {
            final String pkg = ri.activityInfo.packageName;
            if (pkg.equals(getPackageName()) || !seen.add(pkg)) continue;
            final String label = String.valueOf(ri.loadLabel(pm));
            LinearLayout item = row();
            item.setPadding(dp(10), dp(9), dp(10), dp(9));
            item.setBackground(bg(0xFF1A1A1D, 0xFF0E0E10, 10, 0x22FFFFFF));
            TextView nm = txt(label, 10, 0xFFFFFFFF, true); nm.setSingleLine(true); nm.setEllipsize(TextUtils.TruncateAt.END);
            item.addView(nm, new LinearLayout.LayoutParams(0, -2, 1));
            final IconView mark = new IconView(this).set(favs.contains(pkg) ? IconView.CHECK : IconView.PLUS, favs.contains(pkg) ? 0xFFFFFFFF : MUTE, favs.contains(pkg));
            item.addView(mark, new LinearLayout.LayoutParams(dp(16), dp(16)));
            item.setOnClickListener(v -> {
                if (favs.contains(pkg)) { favs.remove(pkg); mark.set(IconView.PLUS, MUTE, false); status("Dihapus: " + label, MUTE); }
                else { favs.add(pkg); mark.set(IconView.CHECK, 0xFFFFFFFF, true); status("Ditambahkan: " + label, OK); }
                setFavs(favs);
            });
            c.addView(item, mt(4));
        }
    }

    // ------------------------------------------------------------ voice changer di dalam floating window
    private int voiceFx() { return sp.getInt("voice_fx", 1); }

    private String voiceFxName() { int f = voiceFx(); return f >= 0 && f < VoiceEngine.FX_NAME.length ? VoiceEngine.FX_NAME[f] : "PITCH " + String.format(Locale.US, "%.2fx", customPitch); }

    private void paintFx() { paintChips(fxChips, voiceFx()); }

    private void pickFx(int idx) {
        sp.edit().putInt("voice_fx", idx).apply();
        paintFx();
        if (voice.isLive()) { voice.setLive(idx, customPitch); status("LIVE • efek " + voiceFxName(), OK); }
        else status("Efek " + voiceFxName() + " dipilih", MUTE);
    }

    private void pageVoice() {
        LinearLayout c = newPage();
        c.addView(title("VOICE CHANGER LIVE"), mt(0));
        LinearLayout l1 = row();
        ibtn(l1, IconView.MIC, "LIVE ON", true, this::requestLive);
        ibtn(l1, IconView.STOP, "LIVE OFF", false, this::stopLiveVoice);
        c.addView(l1, mt(2));
        c.addView(title("EFEK SUARA"), mt(4));
        fxChips.clear();
        for (int rIdx = 0; rIdx < 2; rIdx++) {
            LinearLayout line = row();
            for (int k = 0; k < 4; k++) {
                final int idx = rIdx * 4 + k;
                TextView t = txt(VoiceEngine.FX_NAME[idx], 7, TXT, true);
                t.setGravity(Gravity.CENTER); t.setPadding(0, dp(9), 0, dp(9)); t.setMaxLines(1);
                t.setOnClickListener(v -> pickFx(idx));
                fxChips.add(t); line.addView(t, w1(k == 0));
            }
            c.addView(line, mt(rIdx == 0 ? 2 : 4));
        }
        paintFx();
        c.addView(title("PITCH BEBAS"), mt(4));
        final TextView readout = txt(String.format(Locale.US, "%.2fx", customPitch), 16, CY, true);
        c.addView(readout, mt(0));
        SeekBar sb = new SeekBar(this);
        sb.setMax(120); sb.setProgress(Math.round((customPitch - 0.6f) * 100));
        sb.setProgressTintList(ColorStateList.valueOf(CY));
        sb.setThumbTintList(ColorStateList.valueOf(0xFFFFFFFF));
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar b, int p, boolean user) {
                customPitch = 0.6f + p / 100f;
                readout.setText(String.format(Locale.US, "%.2fx", customPitch));
                if (!user) return;
                sp.edit().putInt("voice_fx", -1).apply();
                paintFx();
                if (voice.isLive()) voice.setLive(-1, customPitch);
            }
            @Override public void onStartTrackingTouch(SeekBar b) { }
            @Override public void onStopTrackingTouch(SeekBar b) { }
        });
        c.addView(sb, mt(2));
        c.addView(title("VOLUME KELUARAN"), mt(4));
        SeekBar vol = new SeekBar(this);
        vol.setMax(100); vol.setProgress(Math.round((sp.getFloat("voice_gain", 1f) - 0.2f) / 2.3f * 100));
        vol.setProgressTintList(ColorStateList.valueOf(CY));
        vol.setThumbTintList(ColorStateList.valueOf(0xFFFFFFFF));
        vol.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar b, int p, boolean user) {
                float g = 0.2f + p / 100f * 2.3f;
                sp.edit().putFloat("voice_gain", g).apply();
                voice.setGain(g);
            }
            @Override public void onStartTrackingTouch(SeekBar b) { }
            @Override public void onStopTrackingTouch(SeekBar b) { }
        });
        c.addView(vol, mt(2));
        voice.setGain(sp.getFloat("voice_gain", 1f));
        c.addView(title("REKAM & PUTAR ULANG"), mt(4));
        LinearLayout r1 = row();
        ibtn(r1, IconView.MIC, "REC", true, this::requestRec);
        ibtn(r1, IconView.STOP, "STOP REC", false, () -> {
            voice.stop();
            foreground(false);
            status(voice.hasAudio() ? "Rekaman siap • " + voice.seconds() + " detik" : "Belum ada rekaman", voice.hasAudio() ? OK : WARN);
        });
        c.addView(r1, mt(2));
        LinearLayout r4 = row();
        ibtn(r4, IconView.PLAY, "PUTAR EFEK", true, this::playVoice);
        ibtn(r4, IconView.STOP, "STOP PUTAR", false, () -> { voice.stopPlay(); status("Playback dihentikan", MUTE); });
        c.addView(r4, mt(5));
        c.addView(note("LIVE: suaramu diubah real-time (jeda sekitar 30 ms) dan keluar di earphone, Bluetooth, atau speaker. Pakai earphone supaya tidak berdengung. Jujur: Android tidak mengizinkan aplikasi biasa menggantikan mikrofon game atau panggilan telepon, itu butuh root atau perangkat audio eksternal. Lewat speaker dekat mic, lawan bicara mendengar efek dan suara asli bersamaan."), mt(6));
        if (voice.isLive()) status("LIVE aktif • efek " + voiceFxName(), OK);
    }

    private void launchMicPermission(int purpose) {
        micFor = purpose;
        Intent i = new Intent(this, MicPermissionActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION);
        try { startActivity(i); } catch (Exception e) { status("Buka izin mikrofon dari IZIN APP", WARN); }
    }

    private void requestLive() {
        if (!hasMic()) {
            if (Perm.first(this, "mic")) { status("Izinkan mikrofon (sekali saja)…", WARN); launchMicPermission(2); }
            else status("Izin mikrofon belum aktif • aktifkan di TOOLS > IZIN", WARN);
            return;
        }
        startLive();
    }

    private void startLive() {
        if (!foreground(true)) { status("Mikrofon ditolak sistem", WARN); return; }
        String err = voice.startLive(voiceFx(), customPitch);
        if (err != null) { foreground(false); status(err, BAD); return; }
        boolean hs = VoiceEngine.hasHeadset(this);
        status(hs ? "LIVE • efek " + voiceFxName() + " • keluar di earphone" : "LIVE • efek " + voiceFxName() + " • tanpa earphone bisa berdengung", hs ? OK : WARN);
        addLog("Voice LIVE: " + voiceFxName());
    }

    private void stopLiveVoice() {
        if (!voice.isLive()) { status("LIVE tidak aktif", MUTE); return; }
        voice.stopLive();
        foreground(false);
        status("LIVE dihentikan", MUTE);
        addLog("Voice LIVE berhenti");
    }

    private void requestRec() {
        if (!hasMic()) {
            if (Perm.first(this, "mic")) { status("Izinkan mikrofon (sekali saja)…", WARN); launchMicPermission(1); }
            else status("Izin mikrofon belum aktif • aktifkan di TOOLS > IZIN", WARN);
            return;
        }
        startRec();
    }

    private void startRec() {
        if (!foreground(true)) { status("Mikrofon ditolak sistem", WARN); return; }
        String err = voice.start();
        if (err != null) { foreground(false); status(err, BAD); return; }
        ui.removeCallbacks(recTick);
        ui.post(recTick);
    }

    private final Runnable recTick = new Runnable() {
        @Override public void run() {
            if (!voice.isRecording()) return;
            status("Merekam… " + voice.seconds() + " dtk • tap STOP REC", WARN);
            ui.postDelayed(this, 500);
        }
    };

    private void playVoice() {
        String err = voice.play(voiceFx(), customPitch);
        if (err != null) status(err, WARN); else status("Memutar efek " + voiceFxName(), OK);
    }

    private void reloadApps() {
        if (appList == null || loadingApps) return;
        if (!hasUsageAccess()) {
            appList.removeAllViews();
            if (appSummary != null) appSummary.setText("Usage Access belum aktif");
            LinearLayout b = row(); b.setGravity(Gravity.CENTER); b.setPadding(0, dp(12), 0, dp(12)); b.setBackground(bg(CY, PU, 12, 0));
            TextView t = txt("IZINKAN USAGE ACCESS", 10, DARK, true);
            b.addView(t);
            b.setOnClickListener(v -> open(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)));
            appList.addView(b, mt(4));
            return;
        }
        loadingApps = true;
        final int gen = ++scanGen;
        final boolean runningMode = curTab == TAB_APPS;
        new Thread(() -> {
            final ArrayList<AppRow> rows = scanApps(runningMode);
            ui.post(() -> {
                loadingApps = false;
                if (gen != scanGen || appList == null) return;
                lastRows.clear(); lastRows.addAll(rows);
                renderApps(runningMode);
            });
        }).start();
    }

    private ArrayList<AppRow> scanApps(boolean runningMode) {
        PackageManager pm = getPackageManager();
        StorageStatsManager sm = (StorageStatsManager) getSystemService(STORAGE_STATS_SERVICE);
        UsageStatsManager um = (UsageStatsManager) getSystemService(USAGE_STATS_SERVICE);
        long now = System.currentTimeMillis();
        HashMap<String, Long> last = new HashMap<>();
        try {
            List<UsageStats> us = um.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, now - 24L * 3600 * 1000, now);
            if (us != null) for (UsageStats u : us) {
                Long old = last.get(u.getPackageName());
                if (old == null || u.getLastTimeUsed() > old) last.put(u.getPackageName(), u.getLastTimeUsed());
            }
        } catch (Exception ignored) { }
        ArrayList<String> pkgs = new ArrayList<>();
        if (runningMode) {
            for (Map.Entry<String, Long> en : last.entrySet())
                if (now - en.getValue() <= 2L * 3600 * 1000 && en.getValue() > 0) pkgs.add(en.getKey());
        } else {
            for (ApplicationInfo ai : pm.getInstalledApplications(0)) pkgs.add(ai.packageName);
        }
        ArrayList<AppRow> out = new ArrayList<>();
        for (String pkg : pkgs) {
            if (pkg.equals(getPackageName())) continue;
            try {
                if (runningMode && pm.getLaunchIntentForPackage(pkg) == null) continue;
                long cache = 0;
                try {
                    StorageStats st = sm.queryStatsForPackage(StorageManager.UUID_DEFAULT, pkg, android.os.Process.myUserHandle());
                    cache = st.getCacheBytes();
                } catch (Exception ignored) { }
                if (!runningMode && cache <= 0) continue;
                String label = String.valueOf(pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)));
                Long lt = last.get(pkg);
                out.add(new AppRow(label, pkg, cache, lt == null ? 0 : lt));
            } catch (Exception ignored) { }
        }
        if (runningMode) Collections.sort(out, (x, y) -> Long.compare(y.last, x.last));
        else Collections.sort(out, (x, y) -> Long.compare(y.cache, x.cache));
        return out;
    }

    private void renderApps(boolean runningMode) {
        if (appList == null) return;
        appList.removeAllViews();
        long total = 0;
        for (AppRow r : lastRows) total += r.cache;
        if (appSummary != null) appSummary.setText(lastRows.size() + " aplikasi • total cache " + sizeText(total));
        if (lastRows.isEmpty()) { appList.addView(note(runningMode ? "Tidak ada aplikasi aktif terdeteksi." : "Tidak ada cache terdeteksi."), mt(6)); return; }
        long now = System.currentTimeMillis();
        int shown = 0;
        for (AppRow r : lastRows) {
            if (shown++ >= 50) break;
            final AppRow ar = r;
            LinearLayout item = row();
            item.setPadding(dp(8), dp(6), dp(5), dp(6));
            item.setBackground(bg(0xFF1A1A1D, 0xFF0E0E10, 10, 0x22FFFFFF));
            LinearLayout col = new LinearLayout(this); col.setOrientation(LinearLayout.VERTICAL);
            TextView nm = txt(ar.label, 10, 0xFFFFFFFF, true); nm.setSingleLine(true); nm.setEllipsize(TextUtils.TruncateAt.END);
            String sub = "cache " + sizeText(ar.cache);
            if (runningMode && ar.last > 0) sub += " • " + Math.max(0, (now - ar.last) / 60000) + " mnt lalu";
            TextView sb = txt(sub, 8, 0xFF9A9AA2, false); sb.setSingleLine(true);
            col.addView(nm); col.addView(sb);
            item.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
            if (runningMode) {
                item.addView(iconBtn(IconView.FLOAT, TXT, () -> launchFloating(ar.pkg, ar.label, 0, true)));
                item.addView(iconBtn(IconView.STOP, 0xFFFFFFFF, () -> stopApp(ar.pkg, ar.label)));
            }
            item.addView(iconBtn(IconView.CACHE, 0xFFFFFFFF, () -> clearCache(ar.pkg, ar.label), () -> clearCachePerApp(ar.pkg, ar.label)));
            appList.addView(item, mt(4));
        }
    }

    private View iconBtn(int ic, int color, Runnable a) { return iconBtn(ic, color, a, null); }

    private View iconBtn(int ic, int color, Runnable a, Runnable longA) {
        FrameLayout f = new FrameLayout(this);
        f.setBackground(bg(0xFF2C2C30, 0xFF18181A, 9, 0x2AFFFFFF));
        IconView v = new IconView(this).set(ic, color, false);
        f.addView(v, new FrameLayout.LayoutParams(dp(16), dp(16), Gravity.CENTER));
        f.setOnClickListener(x -> a.run());
        if (longA != null) f.setOnLongClickListener(x -> { longA.run(); return true; });
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(dp(32), dp(32));
        p.leftMargin = dp(4);
        f.setLayoutParams(p);
        return f;
    }

    private void stopApp(String pkg, String label) {
        if (pkg == null || pkg.isEmpty() || pkg.equals(getPackageName())) return;
        if (ShizukuEngine.hasPermission()) {
            status("Menghentikan " + label + "…", WARN);
            new Thread(() -> {
                boolean ok = false;
                String detail;
                try {
                    ShizukuEngine.Result result = ShizukuEngine.forceStopPackage(pkg);
                    ok = result.isSuccess();
                    detail = result.message();
                } catch (Throwable error) {
                    detail = error.getClass().getSimpleName();
                }
                final boolean success = ok;
                final String message = detail;
                ui.post(() -> status(success ? label + " dihentikan" : "Force Stop ditolak: " + message,
                        success ? OK : WARN));
            }, "knox-stop-app").start();
        } else {
            try {
                open(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + pkg)));
                status("Tap Paksa berhenti di halaman ini • atau aktifkan Shizuku agar langsung", WARN);
            } catch (Throwable ignored) {
                status("Force Stop butuh Shizuku", WARN);
            }
        }
    }

    /** Tahan ikon sapu: buka Info Aplikasi supaya cache dibersihkan manual (tanpa aksesibilitas). */
    private void clearCachePerApp(String pkg, String label) {
        try {
            open(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + pkg)));
            addLog("Info Aplikasi: " + label);
            status(label + " • Penyimpanan > Hapus cache", WARN);
        } catch (Throwable ignored) { status("Info Aplikasi tidak bisa dibuka", WARN); }
    }

    /** Tap ikon sapu: langsung di floating window, tanpa membuka aplikasi apa pun. */
    private void clearCache(final String pkg, final String label) {
        if (reclaiming) { status("Sedang membersihkan…", WARN); return; }
        if (pkg == null || pkg.isEmpty() || pkg.equals(getPackageName())) return;
        if (!ShizukuEngine.hasPermission()) {
            try { open(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + pkg))); }
            catch (Throwable ignored) { }
            status("Cache aplikasi lain butuh Shizuku • atau hapus manual di halaman ini", WARN);
            return;
        }
        reclaiming = true;
        status("Membersihkan cache " + label + "…", WARN);
        new Thread(() -> {
            String message;
            try {
                ShizukuEngine.Result result = ShizukuEngine.clearPackageCache(pkg);
                message = result.isSuccess() ? "Cache " + label + " dibersihkan • data dan world tetap aman"
                        : "Cache " + label + " tidak dibersihkan: " + result.message();
            } catch (Throwable error) {
                message = "Gagal membersihkan cache " + label + ": " + error.getClass().getSimpleName();
            }
            final String line = message;
            ui.post(() -> {
                reclaiming = false;
                addLog(line);
                status(line, line.contains("dibersihkan") ? OK : WARN);
                if (curTab == TAB_CACHE || curTab == TAB_APPS) reloadApps();
            });
        }, "knox-package-cache").start();
    }

    private void stopAll() {
        if (lastRows.isEmpty()) { status("Belum ada aplikasi di daftar", WARN); return; }
        int n = 0;
        addLog("Mulai force stop " + lastRows.size() + " aplikasi");
        for (AppRow r : new ArrayList<>(lastRows)) { stopApp(r.pkg, r.label); n++; }
        status(n + " aplikasi diantrikan untuk STOP", WARN);
    }

    private String optText() {
        long t = sp.getLong("last_opt", 0);
        if (t == 0) return "Belum dioptimalkan • tap OPTIMALKAN PONSEL";
        long m = Math.max(0, (System.currentTimeMillis() - t) / 60000);
        String info = sp.getString("last_opt_info", "");
        return "Dioptimalkan " + (m < 1 ? "baru saja" : m + " mnt lalu") + (info.isEmpty() ? "" : " • " + info);
    }

    private volatile boolean optimizing;

    /** OPTIMALKAN PONSEL: berjalan penuh di dalam floating window (RAM + cache semua aplikasi), tidak membuka aplikasi lain. */
    private void optimizePhone() {
        if (optimizing || reclaiming) { status("Sedang berjalan…", WARN); return; }
        optimizing = true;
        status("Mengoptimalkan ponsel…", WARN);
        addLog("Optimalkan ponsel (langsung, tanpa buka aplikasi lain)");
        new Thread(() -> {
            final OptimizeEngine.Report rep = OptimizeEngine.run(this, line -> ui.post(() -> { addLog(line); status(line, WARN); }));
            ui.post(() -> {
                optimizing = false;
                addLog(rep.summary);
                status(rep.summary, rep.ok ? OK : WARN);
                if (optLine != null) optLine.setText(optText());
                refresh();
                if (curTab == TAB_CACHE || curTab == TAB_APPS) reloadApps();
            });
        }).start();
    }

    private volatile boolean reclaiming;

    /** One-tap cache request: uses a small system reclaim only when storage is low. */
    private void clearAllCache() {
        if (reclaiming) { status("Sedang membersihkan…", WARN); return; }
        reclaiming = true;
        status("Mengecek cache…", WARN);
        addLog("Pembersihan cache terukur dimulai");
        new Thread(() -> {
            long ownBytes = Boost.size(getCacheDir())
                    + (getExternalCacheDir() == null ? 0 : Boost.size(getExternalCacheDir()));
            Boost.wipe(getCacheDir(), getCacheDir());
            if (getExternalCacheDir() != null) Boost.wipe(getExternalCacheDir(), getExternalCacheDir());
            final CacheEngine.Result result = CacheEngine.reclaim(this);
            final String message = result.msg + " • cache lokal KNOX " + sizeText(ownBytes);
            ui.post(() -> {
                reclaiming = false;
                addLog(message);
                status(message, result.ok ? OK : WARN);
                if (curTab == TAB_CACHE || curTab == TAB_APPS) reloadApps();
            });
        }, "knox-cache-reclaim").start();
    }

    private long totalCacheNow() {
        if (!hasUsageAccess()) return -1;
        long total = 0;
        for (AppRow app : scanApps(false)) total += app.cache;
        return total;
    }

    /**
     * BERSIHKAN TUNTAS: dialog resmi Android "bersihkan cache semua aplikasi"; pengguna menekan Hapus sekali.
     * Satu dialog untuk semua aplikasi, tidak ada halaman Info Aplikasi. Butuh Android 11+ dan Akses semua file (sekali).
     */
    private void systemClean() {
        if (Build.VERSION.SDK_INT < 30) { status("Bersihkan tuntas butuh Android 11+ • pakai CLEAR CACHE SEKARANG", WARN); return; }
        if (!hasAllFiles()) {
            if (Perm.first(this, "allfiles")) {
                open(new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:" + getPackageName())));
                status("Izinkan 'Akses semua file' (sekali), lalu tap lagi", WARN);
            } else status("Akses semua file belum aktif • aktifkan di TOOLS > IZIN", WARN);
            return;
        }
        if (sysCleaning) { status("Sedang berjalan…", WARN); return; }
        sysCleaning = true;
        status("Dialog sistem muncul • tap Hapus/Clear sekali", WARN);
        addLog("Bersihkan tuntas (dialog sistem)");
        new Thread(() -> {
            sysBefore = totalCacheNow();
            ui.post(() -> {
                Intent i = new Intent(this, CacheClearActivity.class);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION);
                try { startActivity(i); }
                catch (Exception e) { sysCleaning = false; status("Gagal membuka dialog pembersihan sistem", BAD); }
            });
        }).start();
    }

    private void onSystemCleanDone(final int code) {
        new Thread(() -> {
            final long after = totalCacheNow();
            ui.post(() -> {
                sysCleaning = false;
                String line;
                if (code == android.app.Activity.RESULT_OK) {
                    line = sysBefore >= 0 && after >= 0 ? "Cache " + sizeText(sysBefore) + " menjadi " + sizeText(after) : "Cache semua aplikasi dibersihkan sistem";
                } else if (code == -2) {
                    line = "Firmware ini tidak punya dialog bersihkan cache sistem • pakai CLEAR CACHE SEKARANG";
                } else {
                    line = "Dibatalkan atau ditolak sistem • tap lagi, atau pakai CLEAR CACHE SEKARANG";
                }
                addLog(line);
                status(line, code == android.app.Activity.RESULT_OK ? OK : WARN);
                if (curTab == TAB_CACHE || curTab == TAB_APPS) reloadApps();
            });
        }).start();
    }

    private volatile boolean cacheJobRunning, cacheJobCancel;

    private void cancelCacheJob() {
        if (cacheJobRunning) { cacheJobCancel = true; status("Membatalkan pembersihan…", WARN); }
        else status("Tidak ada pembersihan yang berjalan", WARN);
    }

    /** PER APP: Shizuku membersihkan cache aplikasi satu per satu di latar belakang, tanpa membuka halaman apa pun. */
    private void deepClean() {
        if (!ShizukuEngine.hasPermission()) { status("PER APP butuh Shizuku • izinkan dulu (sekali)", WARN); requestShizukuPermission(); return; }
        if (cacheJobRunning) { status("Pembersihan sedang berjalan…", WARN); return; }
        cacheJobRunning = true; cacheJobCancel = false;
        status("Memindai cache semua aplikasi…", WARN);
        new Thread(() -> {
            final boolean usage = hasUsageAccess();
            final ArrayList<AppRow> rows = new ArrayList<>();
            try {
                if (usage) {
                    for (AppRow r : scanApps(false)) if (r.cache >= MIN_CACHE_BYTES) rows.add(r);
                } else {
                    PackageManager pm = getPackageManager();
                    for (ApplicationInfo ai : pm.getInstalledApplications(0)) {
                        if ((ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0 || ai.packageName.equals(getPackageName()) || pm.getLaunchIntentForPackage(ai.packageName) == null) continue;
                        rows.add(new AppRow(String.valueOf(pm.getApplicationLabel(ai)), ai.packageName, 0, 0));
                    }
                }
            } catch (Throwable ignored) { }
            if (rows.isEmpty()) {
                cacheJobRunning = false;
                ui.post(() -> status("Tidak ada cache yang perlu dibersihkan", OK));
                return;
            }
            ui.post(() -> addLog("Mulai clear cache " + rows.size() + " aplikasi (Shizuku)"));
            int ok = 0, total = rows.size(), n = 0;
            for (AppRow r : rows) {
                if (cacheJobCancel) break;
                n++;
                try {
                    if (ShizukuEngine.clearPackageCache(r.pkg).isSuccess()) ok++;
                } catch (Throwable ignored) { }
                final String line = "(" + n + "/" + total + ") " + r.label;
                ui.post(() -> status(line, WARN));
            }
            final boolean cancelled = cacheJobCancel;
            final int done = ok;
            cacheJobRunning = false; cacheJobCancel = false;
            ui.post(() -> {
                String line = (cancelled ? "Dibatalkan • " : "Selesai • ") + done + "/" + total + " aplikasi dibersihkan";
                addLog(line);
                status(line, OK);
                if (curTab == TAB_APPS || curTab == TAB_CACHE) reloadApps();
            });
        }, "knox-deep-clean").start();
    }

    private void floatAll() {
        final ArrayList<String> favs = getFavs();
        if (favs.isEmpty()) { status("Tambah aplikasi dulu", WARN); return; }
        closePanel();
        for (int i = 0; i < favs.size(); i++) {
            final int at = i; final String pkg = favs.get(i);
            ui.postDelayed(() -> launchFloating(pkg, labelOf(pkg), at, false), i * 500L);
        }
    }

    /** Buka aplikasi di jendela mengambang (freeform). Ukuran dari pilihan KECIL/SEDANG/BESAR, bertumpuk rapi per urutan. */
    private void launchFloating(String pkg, String label, int idx, boolean closeAfter) {
        if (pkg == null || pkg.isEmpty()) { status("Pilih game/aplikasi dulu", WARN); return; }
        Intent li = getPackageManager().getLaunchIntentForPackage(pkg);
        if (li == null) { status("Aplikasi tidak bisa dibuka", WARN); return; }
        li.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        DisplayMetrics m = getResources().getDisplayMetrics();
        boolean land = m.widthPixels > m.heightPixels;
        int sz = sp.getInt("float_size", 0); // 0 sedang, 1 kecil, 2 besar
        float[] pw = land ? new float[]{.5f, .38f, .66f} : new float[]{.80f, .62f, .94f};
        float[] ph = land ? new float[]{.80f, .62f, .92f} : new float[]{.46f, .34f, .62f};
        int w = (int) (m.widthPixels * pw[sz]), h = (int) (m.heightPixels * ph[sz]);
        int off = (idx % 4) * dp(26);
        int l = clamp((m.widthPixels - w) / 2 + off - dp(26), 0, m.widthPixels - w);
        int t = clamp((int) (m.heightPixels * .08f) + off, 0, m.heightPixels - h);
        ActivityOptions o = ActivityOptions.makeBasic();
        o.setLaunchBounds(new Rect(l, t, l + w, t + h));
        boolean freeform = false;
        try { ActivityOptions.class.getMethod("setLaunchWindowingMode", int.class).invoke(o, 5); freeform = true; } catch (Throwable ignored) { }
        try {
            startActivity(li, o.toBundle());
            addLog("Jendela: " + label);
            if (closeAfter) closePanel();
        } catch (Exception e) {
            status("Gagal membuka jendela mengambang", BAD);
            return;
        }
        if (!freeform && status != null) status("Dibuka: " + label + " • aktifkan jendela bentuk bebas di Opsi Pengembang", WARN);
    }

    // ------------------------------------------------------------ performance monitor
    private void showPerformanceMonitorOverlay() {
        if (wm == null || !Settings.canDrawOverlays(this)) {
            status("Izinkan tampil di atas aplikasi untuk Live Monitor", WARN);
            return;
        }
        if (performanceMonitor != null && performanceMonitor.isAttachedToWindow()) {
            performanceMonitor.setVisibility(View.VISIBLE);
            sp.edit().putBoolean("monitor_overlay_enabled", true).apply();
            return;
        }
        PerformanceMonitorView monitor = new PerformanceMonitorView(this);
        monitor.setVisibleMetrics(readMonitorVisibility());
        performanceMonitor = monitor;
        performanceMonitorParams = lp(dp(292), dp(128));
        performanceMonitorParams.x = clamp(sp.getInt("monitor_x", dp(8)), 0, Math.max(0, sw() - dp(292)));
        performanceMonitorParams.y = clamp(sp.getInt("monitor_y", Math.max(dp(80), sh() / 3)), 0, Math.max(0, sh() - dp(128)));
        monitor.setOnTouchListener(new View.OnTouchListener() {
            int startX, startY; float downX, downY; boolean moved;
            @Override public boolean onTouch(View v, MotionEvent event) {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        startX = performanceMonitorParams.x; startY = performanceMonitorParams.y;
                        downX = event.getRawX(); downY = event.getRawY(); moved = false; return true;
                    case MotionEvent.ACTION_MOVE:
                        float dx = event.getRawX() - downX, dy = event.getRawY() - downY;
                        if (Math.abs(dx) + Math.abs(dy) > dp(5)) moved = true;
                        if (moved) {
                            performanceMonitorParams.x = clamp(startX + (int) dx, 0, Math.max(0, sw() - dp(292)));
                            performanceMonitorParams.y = clamp(startY + (int) dy, 0, Math.max(0, sh() - dp(128)));
                            try { wm.updateViewLayout(performanceMonitor, performanceMonitorParams); } catch (Throwable ignored) { }
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        if (moved) sp.edit().putInt("monitor_x", performanceMonitorParams.x)
                                .putInt("monitor_y", performanceMonitorParams.y).apply();
                        return true;
                    default: return true;
                }
            }
        });
        try {
            wm.addView(monitor, performanceMonitorParams);
            sp.edit().putBoolean("monitor_overlay_enabled", true).apply();
            if (lastMonitorSample != null) monitor.setMetrics(lastMonitorSample);
            status("KNOX LIVE MONITOR AKTIF", OK);
        } catch (Throwable error) {
            performanceMonitor = null; performanceMonitorParams = null;
            status("Live Monitor tidak bisa dipasang", WARN);
        }
    }

    private void removePerformanceMonitorOverlay(boolean updatePreference) {
        if (updatePreference && sp != null) sp.edit().putBoolean("monitor_overlay_enabled", false).apply();
        View old = performanceMonitor; performanceMonitor = null; performanceMonitorParams = null;
        if (old != null) try { if (old.isAttachedToWindow()) wm.removeView(old); } catch (Throwable ignored) { }
    }

    private boolean[] readMonitorVisibility() {
        return new boolean[]{
                sp.getBoolean("monitor_fps", true), sp.getBoolean("monitor_display", true),
                sp.getBoolean("monitor_cpu", true), sp.getBoolean("monitor_gpu", true),
                sp.getBoolean("monitor_battery", true), sp.getBoolean("monitor_soc_temp", true),
                sp.getBoolean("monitor_temp", true), sp.getBoolean("monitor_thermal", true)
        };
    }

    /**
     * Render monitor setup inside the existing overlay panel. A Service has no normal
     * Activity window token, so showing AlertDialog from it can throw BadTokenException.
     */
    private void configurePerformanceMonitor() {
        if (content == null || !content.isAttachedToWindow()) {
            if (status != null) status("Buka panel HOME untuk mengatur monitor", WARN);
            return;
        }
        if (monitorSetupOverlay != null && monitorSetupOverlay.isAttachedToWindow()) return;

        final String[] labels = {
                "Game FPS", "Refresh layar", "CPU", "GPU", "Baterai",
                "Suhu SoC", "Suhu baterai", "Status thermal"
        };
        final String[] keys = {
                "monitor_fps", "monitor_display", "monitor_cpu", "monitor_gpu",
                "monitor_battery", "monitor_soc_temp", "monitor_temp", "monitor_thermal"
        };
        final boolean[] checked = readMonitorVisibility();

        FrameLayout overlay = new FrameLayout(this);
        overlay.setBackgroundColor(0xB8000000);
        overlay.setClickable(true);
        overlay.setOnClickListener(v -> closeMonitorSetup());

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(12), dp(12), dp(12), dp(10));
        card.setBackground(bg(0xFF202024, 0xFF09090B, 15, 0x66FFFFFF));
        card.setElevation(dp(12));
        card.setOnClickListener(v -> { /* consume taps inside the sheet */ });

        TextView heading = txt("KNOX LIVE MONITOR", 12, 0xFFFFFFFF, true);
        heading.setLetterSpacing(.08f);
        card.addView(heading);
        TextView subheading = txt("PILIH METRIK YANG INGIN DITAMPILKAN", 8, 0xFFBDBDC5, true);
        subheading.setPadding(0, dp(3), 0, dp(8));
        card.addView(subheading);

        ScrollView optionsScroll = new ScrollView(this);
        optionsScroll.setFillViewport(false);
        optionsScroll.setVerticalScrollBarEnabled(false);
        LinearLayout options = new LinearLayout(this);
        options.setOrientation(LinearLayout.VERTICAL);
        for (int i = 0; i < labels.length; i++) {
            final int index = i;
            CheckBox check = new CheckBox(this);
            check.setText(labels[i]);
            check.setTextColor(0xFFF2F2F5);
            check.setTextSize(10f);
            check.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            check.setButtonTintList(new android.content.res.ColorStateList(
                    new int[][]{{android.R.attr.state_checked}, {}},
                    new int[]{0xFFFFFFFF, 0xFF777780}));
            check.setMinHeight(dp(38));
            check.setPadding(dp(4), 0, dp(4), 0);
            check.setChecked(checked[index]);
            check.setOnCheckedChangeListener((button, value) -> checked[index] = value);
            options.addView(check, new LinearLayout.LayoutParams(-1, -2));
            View separator = new View(this);
            separator.setBackgroundColor(0x22FFFFFF);
            options.addView(separator, new LinearLayout.LayoutParams(-1, dp(1)));
        }
        optionsScroll.addView(options, new ScrollView.LayoutParams(-1, -2));
        card.addView(optionsScroll, new LinearLayout.LayoutParams(-1, 0, 1f));

        LinearLayout actions = row();
        TextView cancel = txt("BATAL", 9, 0xFFE5E5EA, true);
        cancel.setGravity(Gravity.CENTER);
        cancel.setPadding(dp(8), dp(11), dp(8), dp(11));
        cancel.setBackground(bg(0xFF29292E, 0xFF151518, 10, 0x33FFFFFF));
        cancel.setOnClickListener(v -> closeMonitorSetup());
        TextView save = txt("SIMPAN", 9, 0xFF08080A, true);
        save.setGravity(Gravity.CENTER);
        save.setPadding(dp(8), dp(11), dp(8), dp(11));
        save.setBackground(bg(0xFFF1F1F4, 0xFFD5D5DB, 10, 0));
        save.setOnClickListener(v -> {
            SharedPreferences.Editor editor = sp.edit();
            for (int i = 0; i < keys.length; i++) editor.putBoolean(keys[i], checked[i]);
            editor.apply();
            if (performanceMonitor != null) performanceMonitor.setVisibleMetrics(checked);
            closeMonitorSetup();
            if (status != null) status("Susunan monitor disimpan", OK);
        });
        actions.addView(cancel, w1(true));
        actions.addView(save, w1(false));
        card.addView(actions, mt(8));

        FrameLayout.LayoutParams cardParams = new FrameLayout.LayoutParams(-1, -1);
        cardParams.setMargins(dp(5), dp(5), dp(5), dp(5));
        overlay.addView(card, cardParams);
        content.addView(overlay, new FrameLayout.LayoutParams(-1, -1));
        monitorSetupOverlay = overlay;
    }

    private void closeMonitorSetup() {
        View old = monitorSetupOverlay;
        monitorSetupOverlay = null;
        if (old != null && old.getParent() instanceof FrameLayout) {
            try { ((FrameLayout) old.getParent()).removeView(old); } catch (Throwable ignored) { }
        }
    }

    /** Teks tile mengecil otomatis bila panjang supaya tidak terpotong. */
    private void setTileText(TextView v, String text) {
        if (v == null) return;
        v.setText(text);
        v.setTextSize(text.length() <= 6 ? 15f : text.length() <= 9 ? 12f : 9f);
    }

    private void applyPerformanceSample(SystemMonitorEngine.Sample sample) {
        lastMonitorSample = sample;
        if (performanceMonitor != null && performanceMonitor.isAttachedToWindow()) performanceMonitor.setMetrics(sample);
        setTileText(tCpu, sample.cpuPercent >= 0
                ? sample.cpuPercent + "%" + ("KNOX".equals(sample.cpuSource) ? " APP" : "") : "--");
        setTileText(tGpu, sample.gpuPercent >= 0 ? sample.gpuPercent + "%" + (sample.gpuClockBased ? " CLK" : "")
                : "SHIZUKU".equals(sample.gpuStatus) ? "TAP IZIN" : sample.gpuStatus);
        setTileText(tGameFps, sample.gameFps >= 0 ? sample.gameFps + " FPS" : sample.gameFpsStatus);
        if (sparkCpu != null) sparkCpu.push(sample.cpuPercent);
        if (sparkGpu != null) sparkGpu.push(sample.gpuPercent);
        if (tBat != null && sample.batteryPercent >= 0) tBat.setText(sample.batteryPercent + "%");
        if (tTemp != null) {
            float shownTemp = !Float.isNaN(sample.socTempC) ? sample.socTempC : sample.batteryTempC;
            if (!Float.isNaN(shownTemp)) tTemp.setText(String.format(Locale.US, "%.1f°", shownTemp));
        }
        if (tTherm != null) {
            String label = sample.thermalStatus < 0 ? "N/A" : sample.thermalStatus <= 0 ? "COOL" : sample.thermalStatus == 1 ? "WARM" : sample.thermalStatus == 2 ? "WARM+" : sample.thermalStatus == 3 ? "HOT" : "CRIT";
            tTherm.setText(label);
        }
    }

    // ------------------------------------------------------------ live stats
    private ActivityManager.MemoryInfo mem() {
        ActivityManager.MemoryInfo m = new ActivityManager.MemoryInfo();
        ((ActivityManager) getSystemService(ACTIVITY_SERVICE)).getMemoryInfo(m);
        return m;
    }

    private void refresh() {
        if (panel == null || curTab != 0 || tRam == null) return;
        ActivityManager.MemoryInfo mi = mem();
        int used = (int) (100 - mi.availMem * 100 / Math.max(1, mi.totalMem));
        tRam.setText(used + "%"); tRam.setTextColor(used > 85 ? BAD : used > 70 ? WARN : OK);
        if (barFill != null && barRest != null) {
            ((LinearLayout.LayoutParams) barFill.getLayoutParams()).weight = Math.max(1, used);
            ((LinearLayout.LayoutParams) barRest.getLayoutParams()).weight = Math.max(1, 100 - used);
            barFill.requestLayout();
        }
        Intent b = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (b != null) {
            int lv = b.getIntExtra("level", 0) * 100 / Math.max(1, b.getIntExtra("scale", 100));
            float batteryTemp = b.getIntExtra("temperature", 0) / 10f;
            float shownTemp = lastMonitorSample != null && !Float.isNaN(lastMonitorSample.socTempC)
                    ? lastMonitorSample.socTempC : batteryTemp;
            tBat.setText(lv + "%");
            tTemp.setText(String.format(Locale.US, "%.1f°", shownTemp));
            tTemp.setTextColor(shownTemp >= 75f ? BAD : shownTemp >= 60f ? WARN : OK);
        }
        if (Build.VERSION.SDK_INT >= 29) {
            int ts = ((PowerManager) getSystemService(POWER_SERVICE)).getCurrentThermalStatus();
            tTherm.setText(ts <= 0 ? "COOL" : ts == 1 ? "WARM" : ts == 2 ? "WARM+" : ts == 3 ? "HOT" : "CRIT");
            tTherm.setTextColor(ts <= 0 ? OK : ts <= 2 ? WARN : BAD);
        } else tTherm.setText("N/A");
    }

    // ------------------------------------------------------------ actions
    private boolean thermalBlocked() {
        if (!sp.getBoolean("thermal_guard", false)) return false;
        Intent battery = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        float temp = battery == null ? 0 : battery.getIntExtra("temperature", 0) / 10f;
        if (temp >= 44f) { status("THERMAL GUARD: ditahan • suhu " + temp + "°C", WARN); return true; }
        if (temp >= 42f) status("THERMAL GUARD: suhu tinggi " + temp + "°C", WARN);
        return false;
    }

    private void boost(final int mode) { // 0 = turbo, 1 = RAM reading, 2 = local cache only
        if (thermalBlocked()) return;
        status("Menjalankan boost lokal…", WARN);
        new Thread(() -> {
            final String message = Boost.run(this, mode);
            ui.post(() -> {
                if (mode == 0) {
                    awake(true);
                    NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
                    if (nm != null && nm.isNotificationPolicyAccessGranted() && !sp.getBoolean("dnd", false)) dnd(true);
                    if (TouchEngine.canApply(FloatingService.this) && !sp.getBoolean("touch_profile", false)) touchBoost(true, false);
                    paintAll();
                }
                status(message, OK);
                refresh();
            });
        }, "knox-local-boost").start();
    }

    private void ping() {
        status("Mengetes latency…", WARN);
        new Thread(() -> {
            long best = 9999, tot = 0; int good = 0;
            for (int i = 0; i < 3; i++) {
                try {
                    long t0 = SystemClock.elapsedRealtime();
                    HttpURLConnection conn = (HttpURLConnection) new URL("https://www.google.com/generate_204").openConnection();
                    conn.setConnectTimeout(3000); conn.setReadTimeout(3000); conn.getResponseCode(); conn.disconnect();
                    long d = SystemClock.elapsedRealtime() - t0;
                    best = Math.min(best, d); tot += d; good++;
                } catch (Exception ignored) { }
            }
            final String m = good == 0 ? "Tidak ada internet" : "Ping rata-rata " + (tot / good) + " ms • terbaik " + best + " ms";
            final int col = good == 0 ? BAD : OK;
            ui.post(() -> status(m, col));
        }).start();
    }

    private void dnd(boolean on) {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (!nm.isNotificationPolicyAccessGranted()) {
            sp.edit().putBoolean("dnd", false).apply();
            if (Perm.first(this, "dnd")) {
                open(new Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS));
                status("Izinkan akses DND (sekali), lalu tap lagi", WARN);
            } else status("Akses DND belum aktif • lewati, atau REFRESH IZIN di TOOLS", WARN);
            return;
        }
        if (on) {
            sp.edit().putInt("prevf", nm.getCurrentInterruptionFilter()).putBoolean("dnd", true).apply();
            nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALARMS);
            status("DND aktif (alarm tetap bunyi)", OK);
        } else {
            nm.setInterruptionFilter(sp.getInt("prevf", NotificationManager.INTERRUPTION_FILTER_ALL));
            sp.edit().putBoolean("dnd", false).apply();
            status("DND dikembalikan", MUTE);
        }
    }

    private void bright(boolean on) {
        if (!Settings.System.canWrite(this)) {
            sp.edit().putBoolean("bright", false).apply();
            askWrite();
            return;
        }
        ContentResolver cr = getContentResolver();
        try {
            if (on) {
                sp.edit().putInt("pb", Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS, 128))
                        .putInt("pm", Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, 0)).putBoolean("bright", true).apply();
                Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, 0);
                Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, 255);
                status("Brightness maksimal", OK);
            } else {
                Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, sp.getInt("pb", 128));
                Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, sp.getInt("pm", 0));
                sp.edit().putBoolean("bright", false).apply();
                status("Brightness dikembalikan", MUTE);
            }
        } catch (Exception e) { status("Gagal ubah brightness", BAD); }
    }

    private void paintFps() {
        int sel = sp.getInt("fps", -1);
        for (int i = 0; i < fpsBtns.size(); i++) {
            TextView t = fpsBtns.get(i); boolean on = TARGETS[i] == sel;
            t.setTextColor(on ? DARK : TXT);
            t.setBackground(on ? bg(CY, PU, 11, 0) : bg(0xFF262629, 0xFF161618, 11, 0x33FFFFFF));
        }
    }

    private void preferOnWindows(int hz) {
        try {
            FpsEngine.prefer(bp, this, hz); pushBubble();
            if (panel != null && pp != null) { FpsEngine.prefer(pp, this, hz); wm.updateViewLayout(panel, pp); }
        } catch (Exception ignored) { }
    }

    private void setFps(final int target) {
        final int hz = FpsEngine.pick(this, target);
        if (!FpsEngine.apply(this, hz)) {
            askWrite();
            return;
        }
        sp.edit().putInt("fps", target).apply();
        preferOnWindows(hz);
        paintFps(); status("Menerapkan " + hz + " Hz…", WARN);
        ui.postDelayed(() -> { String m = FpsEngine.verify(this, target, hz); status(m, m.startsWith("Layar berjalan") ? OK : WARN); }, 900);
    }

    private void applyRenderProfile() {
        int profile = sp.getInt("render_profile", 0);
        if (profile == 0) {
            FpsEngine.reset(this);
            status("SYSTEM AUTO: refresh rate dikembalikan", OK);
            return;
        }
        List<Integer> rates = FpsEngine.rates(this);
        if (rates.isEmpty()) { status("Mode refresh rate tidak terbaca", WARN); return; }
        int target = profile == 1 ? rates.get(0) : profile == 2 ? FpsEngine.pick(this, 60) : rates.get(rates.size() - 1);
        if (!FpsEngine.apply(this, target)) {
            askWrite();
            return;
        }
        sp.edit().putInt("fps", target).apply();
        preferOnWindows(target);
        paintFps();
        status("Profil diterapkan • " + target + " Hz", OK);
    }

    private void startGameSession() {
        String pkg = sp.getString("saved_game_package", "");
        if (pkg.isEmpty()) { pageGamePicker(); return; }
        if (thermalBlocked()) return;
        status("Menyiapkan sesi game…", WARN);
        applyRenderProfile();
        boost(0);
        netBoost(false);
        ui.postDelayed(this::launchSavedGame, 1500);
    }

    private void launchSavedGame() {
        String pkg = sp.getString("saved_game_package", "");
        if (pkg.isEmpty()) return;
        Intent launch = getPackageManager().getLaunchIntentForPackage(pkg);
        if (launch == null) { status("Game tidak ditemukan. Pilih ulang.", WARN); return; }
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(launch);
    }

    private void awake(boolean on) { sp.edit().putBoolean("awake", on).apply(); applyAwake(); }

    static void applySessionSettings(Context context) {
        FloatingService service = inst;
        if (service == null) return;
        service.ui.post(() -> {
            if (service.sp.getBoolean("battery_profile", false)) {
                service.sp.edit().putBoolean("awake", false).putBoolean("net_boost", false).apply();
                NetEngine.lockOff();
            } else if (service.sp.getBoolean("net_boost", false)) {
                NetEngine.lockOn(service);
            } else {
                NetEngine.lockOff();
            }
            service.applyAwake();
        });
    }

    private void applyAwake() {
        boolean on = sp.getBoolean("awake", false);
        for (WindowManager.LayoutParams p : new WindowManager.LayoutParams[]{bp, pp}) {
            if (p == null) continue;
            if (on) p.flags |= WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON; else p.flags &= ~WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON;
        }
        try {
            pushBubble();
            if (panel != null && pp != null) wm.updateViewLayout(panel, pp);
        } catch (Exception ignored) { }
    }

    /** Rotasi layar: posisi dihitung dari rasio tersimpan, bukan ditarik ke tepi. */
    private void reflow() {
        if (wm == null || bp == null) return;
        if (panel == null) {
            bp.x = Math.round(sp.getFloat("bxr", 0f) * sw());
            bp.y = Math.round(sp.getFloat("byr", .3f) * sh());
        }
        clampBubble();
        if (panel != null && pp != null) {
            int[] sz = panelSize();
            pp.width = sz[0]; pp.height = sz[1];
            pp.x = clamp(Math.round(sp.getFloat("bxr", 0f) * sw()), 0, sw() - sz[0]);
            pp.y = clamp(Math.round(sp.getFloat("byr", .3f) * sh()), 0, sh() - sz[1]);
            bp.x = pp.x; bp.y = pp.y; clampBubble();
            try { wm.updateViewLayout(panel, pp); } catch (Exception ignored) { }
        } else pushBubble();
    }

    private long fileSize(File f) {
        if (!f.exists()) return 0;
        if (f.isFile()) return f.length();
        long n = 0; File[] a = f.listFiles();
        if (a != null) for (File x : a) n += fileSize(x);
        return n;
    }

    private void wipe(File f) {
        if (!f.exists()) return;
        if (f.isDirectory()) { File[] a = f.listFiles(); if (a != null) for (File x : a) wipe(x); }
        if (!f.equals(getCacheDir())) f.delete();
    }
}
