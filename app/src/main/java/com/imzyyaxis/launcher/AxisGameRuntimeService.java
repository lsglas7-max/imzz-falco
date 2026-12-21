package com.imzyyaxis.launcher;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.IBinder;
import android.os.Process;

/** Keeps the dedicated AXIS Minecraft Surface/JLI process alive while the launcher Activity is not visible. */
public final class AxisGameRuntimeService extends Service {
    private static final String CHANNEL_ID = "axis_game_runtime";
    private static final int NOTIFICATION_ID = 1301;
    private static final String PREFS = "axis_game_runtime_service";
    private static final String KEY_ACTIVE = "active";
    private static final String KEY_STOP_REQUESTED = "stop_requested";
    private static final String KEY_PROCESS_ID = "process_id";
    private static final String KEY_PARENT_PID = "parent_pid";
    private static final String KEY_VERSION = "game_version";
    private static final String ACTION_START = "com.imzyyaxis.launcher.action.GAME_START";
    private static final String ACTION_PROCESS_STARTED = "com.imzyyaxis.launcher.action.GAME_PROCESS_STARTED";
    private static final String ACTION_STOP = "com.imzyyaxis.launcher.action.GAME_STOP";
    private static final String ACTION_FINISH = "com.imzyyaxis.launcher.action.GAME_FINISH";
    private static final String EXTRA_PROCESS_ID = "process_id";
    private static final String EXTRA_VERSION = "game_version";
    private SharedPreferences state;
    private boolean foreground;

    public static boolean start(Context context) {
        Context app = context.getApplicationContext();
        SharedPreferences state = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        state.edit().putBoolean(KEY_ACTIVE, true).putBoolean(KEY_STOP_REQUESTED, false)
                .putInt(KEY_PROCESS_ID, -1).putInt(KEY_PARENT_PID, Process.myPid())
                .putString(KEY_VERSION, "").commit();
        Intent intent = new Intent(app, AxisGameRuntimeService.class).setAction(ACTION_START);
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) app.startForegroundService(intent);
            else app.startService(intent);
            return true;
        } catch (RuntimeException error) {
            state.edit().clear().commit();
            return false;
        }
    }

    public static void processStarted(Context context, int processId, String version) {
        if (processId <= 0) return;
        Context app = context.getApplicationContext();
        SharedPreferences state = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        state.edit().putInt(KEY_PROCESS_ID, processId).putString(KEY_VERSION, safeVersion(version)).commit();
        boolean delivered = send(app, ACTION_PROCESS_STARTED, processId, version);
        if (!delivered && state.getBoolean(KEY_STOP_REQUESTED, false)) {
            signalGameSurfaceProcess(app, processId);
        }
    }

    public static boolean requestStop(Context context) {
        Context app = context.getApplicationContext();
        if (!isActive(app)) return false;
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putBoolean(KEY_STOP_REQUESTED, true).commit();
        int processId = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY_PROCESS_ID, -1);
        boolean delivered = send(app, ACTION_STOP, -1, "");
        if (!delivered && processId > 0) {
            return signalGameSurfaceProcess(app, processId);
        }
        return delivered || processId <= 0;
    }

    public static boolean isActive(Context context) {
        Context app = context.getApplicationContext();
        SharedPreferences state = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        boolean active = state.getBoolean(KEY_ACTIVE, false);
        int ownerPid = state.getInt(KEY_PARENT_PID, -1);
        if (active && ownerPid != Process.myPid()) {
            state.edit().clear().commit();
            return false;
        }
        return active;
    }

    public static boolean isStopRequested(Context context) {
        Context app = context.getApplicationContext();
        return isActive(app) && app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getBoolean(KEY_STOP_REQUESTED, false);
    }

    public static void finish(Context context) {
        Context app = context.getApplicationContext();
        SharedPreferences state = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (state.getInt(KEY_PARENT_PID, -1) != Process.myPid()) return;
        state.edit().clear().commit();
        send(app, ACTION_FINISH, -1, "");
    }

    private static boolean send(Context context, String action, int processId, String version) {
        Intent intent = new Intent(context, AxisGameRuntimeService.class).setAction(action);
        if (processId > 0) intent.putExtra(EXTRA_PROCESS_ID, processId);
        if (version != null && !version.isEmpty()) intent.putExtra(EXTRA_VERSION, version);
        try {
            context.startService(intent);
            return true;
        } catch (RuntimeException ignored) {
            // The persisted stop flag is also checked by the launch path. Stop requests
            // additionally fall back to AXIS's process registry if the service is unavailable.
            return false;
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        state = getSharedPreferences(PREFS, MODE_PRIVATE);
        createNotificationChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? ACTION_START : intent.getAction();
        if (ACTION_FINISH.equals(action)) {
            clearState();
            stopForeground(true);
            foreground = false;
            stopSelf(startId);
            return START_NOT_STICKY;
        }
        if (!state.getBoolean(KEY_ACTIVE, false)) {
            clearState();
            if (foreground) stopForeground(true);
            foreground = false;
            stopSelf(startId);
            return START_NOT_STICKY;
        }

        if (!ensureForeground(notificationText())) {
            clearState();
            stopSelf(startId);
            return START_NOT_STICKY;
        }

        if (ACTION_PROCESS_STARTED.equals(action)) {
            int pid = intent == null ? -1 : intent.getIntExtra(EXTRA_PROCESS_ID, -1);
            String version = intent == null ? "" : intent.getStringExtra(EXTRA_VERSION);
            if (pid > 0) {
                state.edit().putInt(KEY_PROCESS_ID, pid).putString(KEY_VERSION, safeVersion(version)).commit();
                if (state.getBoolean(KEY_STOP_REQUESTED, false)) signalStop(pid);
            }
        } else if (ACTION_STOP.equals(action)) {
            state.edit().putBoolean(KEY_STOP_REQUESTED, true).commit();
            int pid = state.getInt(KEY_PROCESS_ID, -1);
            if (pid > 0) signalStop(pid);
        }
        updateNotification(notificationText());
        return START_NOT_STICKY;
    }

    private boolean ensureForeground(String text) {
        if (foreground) {
            updateNotification(text);
            return true;
        }
        try {
            Notification notification = buildNotification(text);
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            } else {
                startForeground(NOTIFICATION_ID, notification);
            }
            foreground = true;
            return true;
        } catch (RuntimeException error) {
            return false;
        }
    }

    private void signalStop(int processId) {
        AxisNativeEngine.releaseAllGameInput();
        boolean delivered = signalGameSurfaceProcess(this, processId);
        updateNotification(delivered
                ? "Permintaan berhenti dikirim ke Minecraft. Menunggu proses ditutup..."
                : "Menghentikan proses game AXIS...");
    }

    private static boolean signalGameSurfaceProcess(Context context, int processId) {
        if (processId <= 0 || processId == Process.myPid()) return false;
        boolean delivered = false;
        try {
            Intent stop = new Intent(context, AxisGameSurfaceActivity.class)
                    .setAction(AxisGameSurfaceActivity.ACTION_GAME_STOP)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            context.startActivity(stop);
            delivered = true;
        } catch (RuntimeException ignored) { }
        final boolean requestDelivered = delivered;
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            if (new java.io.File("/proc/" + processId).exists()) {
                try { Process.sendSignal(processId, 15); } catch (RuntimeException ignored) { }
                new Handler(Looper.getMainLooper()).postDelayed(() -> {
                    if (new java.io.File("/proc/" + processId).exists()) Process.killProcess(processId);
                }, 2500L);
            }
        }, requestDelivered ? 5000L : 0L);
        return true;
    }

    private String notificationText() {
        int pid = state.getInt(KEY_PROCESS_ID, -1);
        if (state.getBoolean(KEY_STOP_REQUESTED, false)) return "Menutup proses Minecraft...";
        if (pid > 0) {
            String version = state.getString(KEY_VERSION, "");
            return version.isEmpty() ? "Minecraft sedang berjalan • PID " + pid
                    : "Minecraft " + version + " sedang berjalan • PID " + pid;
        }
        return "Menyiapkan runtime Minecraft...";
    }

    private Notification buildNotification(String text) {
        Intent openIntent = new Intent(this, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        int immutable = Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0;
        PendingIntent content = PendingIntent.getActivity(this, 1301, openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | immutable);
        Intent stopIntent = new Intent(this, AxisGameRuntimeService.class).setAction(ACTION_STOP);
        PendingIntent stop = PendingIntent.getService(this, 1302, stopIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | immutable);
        return new Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_axis)
                .setContentTitle("LAUNCHER BY IMZYY")
                .setContentText(text)
                .setSubText("IMZYY AXIS LAUNCHER")
                .setContentIntent(content)
                .setCategory(Notification.CATEGORY_SERVICE)
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .setPriority(Notification.PRIORITY_LOW)
                .setOnlyAlertOnce(true)
                .setOngoing(true)
                .addAction(android.R.drawable.ic_media_pause, "Hentikan game", stop)
                .build();
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        NotificationChannel channel = new NotificationChannel(CHANNEL_ID,
                "LAUNCHER BY IMZYY", NotificationManager.IMPORTANCE_LOW);
        channel.setDescription("Status proses Minecraft yang dijalankan oleh IMZYY AXIS Launcher.");
        channel.setShowBadge(false);
        NotificationManager manager = getSystemService(NotificationManager.class);
        if (manager != null) manager.createNotificationChannel(channel);
    }

    private void updateNotification(String text) {
        if (!foreground) return;
        NotificationManager manager = getSystemService(NotificationManager.class);
        if (manager != null) manager.notify(NOTIFICATION_ID, buildNotification(text));
    }

    private void clearState() {
        state.edit().clear().commit();
    }

    private static String safeVersion(String value) {
        if (value == null) return "";
        String clean = value.replaceAll("[^A-Za-z0-9._+-]", "");
        return clean.length() > 32 ? clean.substring(0, 32) : clean;
    }

    @Override
    public void onDestroy() {
        // Do not clear the active marker here: Android may recreate the service
        // while the owning application process remains alive. A new app process
        // invalidates the marker through its parent PID check.
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
