package com.imzyyknox.gameturbo;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import java.util.ArrayDeque;

/** App-cache and force-stop queue backed by the optional Shizuku shell bridge. */
final class CleanerService {
    interface Listener { void on(String msg, boolean ok, boolean queueDone); }

    static final int CLEAR_CACHE = 1, FORCE_STOP = 2;
    static volatile Listener listener;

    private static final Object LOCK = new Object();
    private static final ArrayDeque<Task> QUEUE = new ArrayDeque<>();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static boolean workerRunning;
    private static boolean active;
    private static int totalCount;
    private static int doneCount;
    private static int generation;

    private static final class Task {
        final String pkg;
        final String label;
        final int type;
        final int generation;
        Task(String pkg, String label, int type, int generation) {
            this.pkg = pkg; this.label = label; this.type = type; this.generation = generation;
        }
    }

    private CleanerService() { }

    /** Shizuku is optional and used only for privileged app maintenance commands. */
    static boolean enabled() { return ShizukuEngine.hasPermission(); }

    // System-wide magnification is not controlled by this service.
    static boolean magnify(float scale) { return false; }
    static boolean hideMagnifier() { return false; }
    static boolean magnifierActive() { return false; }
    static boolean enableViaSecure(Context context) { return false; }
    static boolean watchSystemDialog(long millis) { return false; }

    static int pending() {
        synchronized (LOCK) { return QUEUE.size() + (active ? 1 : 0); }
    }
    static int total() { synchronized (LOCK) { return totalCount; } }
    static int done() { synchronized (LOCK) { return doneCount; } }

    static void cancel() {
        synchronized (LOCK) {
            generation++;
            QUEUE.clear();
            totalCount = doneCount;
            if (!active) workerRunning = false;
        }
        notifyListener("Antrean pembersihan dibatalkan", true, true);
    }

    static void enqueue(String packageName, int type, String label) {
        final String pkg;
        try { pkg = ShizukuEngine.validatePackage(packageName); }
        catch (Throwable error) {
            notifyListener("Paket aplikasi tidak valid", false, true);
            return;
        }
        if (type != CLEAR_CACHE && type != FORCE_STOP) {
            notifyListener("Tindakan cleaner tidak dikenal", false, true);
            return;
        }
        if (!ShizukuEngine.hasPermission()) {
            notifyListener("Cleaner aplikasi lain memerlukan Shizuku opsional", false, true);
            return;
        }
        synchronized (LOCK) {
            if (!workerRunning) {
                workerRunning = true;
                totalCount = 0;
                doneCount = 0;
            }
            QUEUE.addLast(new Task(pkg, label == null ? pkg : label, type, generation));
        }
        startWorker();
    }

    private static void startWorker() {
        synchronized (LOCK) {
            if (active) return;
            active = true;
            workerRunning = true;
        }
        Thread thread = new Thread(() -> {
            while (true) {
                Task task;
                synchronized (LOCK) {
                    task = QUEUE.pollFirst();
                    if (task == null) {
                        active = false;
                        workerRunning = false;
                        return;
                    }
                }
                boolean ok = false;
                String message;
                try {
                    if (!ShizukuEngine.hasPermission()) throw new SecurityException("Shizuku tidak aktif atau izin dicabut");
                    ShizukuEngine.Result result = task.type == CLEAR_CACHE
                            ? ShizukuEngine.clearPackageCache(task.pkg)
                            : ShizukuEngine.forceStopPackage(task.pkg);
                    ok = result.isSuccess();
                    message = ok
                            ? (task.type == CLEAR_CACHE
                                ? "Cache " + task.label + " dibersihkan • data tetap aman"
                                : task.label + " dihentikan")
                            : "Gagal " + task.label + ": " + result.message();
                } catch (Throwable error) {
                    message = "Gagal " + task.label + ": "
                            + (error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage());
                }
                boolean done;
                synchronized (LOCK) {
                    if (task.generation == generation) doneCount++;
                    done = QUEUE.isEmpty();
                }
                notifyListener(message, ok, done);
            }
        }, "knox-shizuku-cleaner");
        thread.setPriority(Thread.NORM_PRIORITY - 1);
        thread.start();
    }

    private static void notifyListener(String message, boolean ok, boolean queueDone) {
        MAIN.post(() -> {
            Listener target = listener;
            if (target != null) target.on(message, ok, queueDone);
        });
    }
}
