package com.imzyyknox.gameturbo;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Locale;

/** Detects Minecraft and Android launcher packages by stable IDs plus visible app labels. */
final class GameDetector {
    private GameDetector() { }

    static final class Game {
        final String label;
        final String packageName;
        final String kind;
        Game(String label, String packageName, String kind) {
            this.label = label;
            this.packageName = packageName;
            this.kind = kind;
        }
    }

    private static final String[] MINECRAFT_IDS = {
            "com.mojang.minecraftpe"
    };
    private static final String[] LAUNCHER_IDS = {
            "git.artdeell.mjlaunch",                 // MojoLauncher / MJLauncher
            "com.movtery.zalithlauncher",            // original Zalith Launcher
            "com.movtery.zalithlauncher.v2",         // Zalith Launcher 2 release
            "com.movtery.zalithlauncher.v2.debug",   // Zalith Launcher 2 debug
            "net.kdt.pojavlaunch"                    // Pojav-compatible launcher
    };

    static ArrayList<Game> detect(Context context) {
        PackageManager pm = context.getPackageManager();
        ArrayList<Game> found = new ArrayList<>();
        try {
            for (ApplicationInfo info : pm.getInstalledApplications(PackageManager.GET_META_DATA)) {
                String pkg = info.packageName;
                if (pkg == null || pkg.equals(context.getPackageName())) continue;
                if (pm.getLaunchIntentForPackage(pkg) == null) continue;
                String label;
                try { label = String.valueOf(pm.getApplicationLabel(info)); }
                catch (Throwable ignored) { label = pkg; }
                String kind = classify(pkg, label);
                if (kind != null) found.add(new Game(label, pkg, kind));
            }
        } catch (Throwable ignored) { }
        Collections.sort(found, Comparator.comparing(g -> g.label.toLowerCase(Locale.ROOT)));
        return found;
    }

    static boolean isRecognized(Context context, String packageName) {
        if (packageName == null || packageName.isEmpty()) return false;
        try {
            ApplicationInfo info = context.getPackageManager().getApplicationInfo(packageName, 0);
            String label = String.valueOf(context.getPackageManager().getApplicationLabel(info));
            if (classify(packageName, label) != null) return true;
        } catch (Throwable ignored) {
            if (isKnownPackage(packageName)) return true;
        }
        // Any package explicitly added by the user to the Game list is a tracked game app.
        String raw = context.getSharedPreferences("turbo", Context.MODE_PRIVATE).getString("game_pkgs", "");
        if (raw != null) {
            for (String item : raw.split(",")) if (packageName.equals(item.trim())) return true;
        }
        return false;
    }

    static String labelFor(Context context, String packageName) {
        try {
            ApplicationInfo info = context.getPackageManager().getApplicationInfo(packageName, 0);
            return String.valueOf(context.getPackageManager().getApplicationLabel(info));
        } catch (Throwable ignored) { return packageName; }
    }

    static boolean isKnownPackage(String pkg) {
        for (String x : MINECRAFT_IDS) if (x.equals(pkg)) return true;
        for (String x : LAUNCHER_IDS) if (x.equals(pkg)) return true;
        return "com.movtery.zalithlauncher.v2.debug".equals(pkg);
    }

    private static String classify(String pkg, String label) {
        String p = pkg.toLowerCase(Locale.ROOT);
        String n = label == null ? "" : label.toLowerCase(Locale.ROOT);
        for (String id : MINECRAFT_IDS) if (id.equals(p)) return "MINECRAFT";
        for (String id : LAUNCHER_IDS) if (id.equals(p)) return "MINECRAFT LAUNCHER";
        if (n.contains("minecraft") || p.contains("minecraft")) return "MINECRAFT / VARIANT";
        if (n.contains("zalith") || p.contains("zalith")) return "MINECRAFT LAUNCHER";
        if (n.contains("mojolauncher") || n.contains("mjlauncher") || p.contains("mjlaunch")) return "MINECRAFT LAUNCHER";
        if (n.contains("pojavlauncher") || p.contains("pojavlaunch")) return "MINECRAFT LAUNCHER";
        return null;
    }

    static void mergeIntoGameList(Context context, ArrayList<Game> games) {
        String raw = context.getSharedPreferences("turbo", Context.MODE_PRIVATE).getString("game_pkgs", "");
        ArrayList<String> all = new ArrayList<>();
        if (raw != null) for (String pkg : raw.split(",")) if (!pkg.trim().isEmpty() && !all.contains(pkg.trim())) all.add(pkg.trim());
        for (Game g : games) if (!all.contains(g.packageName)) all.add(g.packageName);
        String selected = context.getSharedPreferences("turbo", Context.MODE_PRIVATE).getString("saved_game_package", "");
        if (selected.isEmpty() && !games.isEmpty()) selected = games.get(0).packageName;
        context.getSharedPreferences("turbo", Context.MODE_PRIVATE).edit()
                .putString("game_pkgs", android.text.TextUtils.join(",", all))
                .putString("saved_game_package", selected)
                .apply();
    }
}
