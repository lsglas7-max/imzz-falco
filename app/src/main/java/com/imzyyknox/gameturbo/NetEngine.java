package com.imzyyknox.gameturbo;

import android.content.ContentResolver;
import android.content.Context;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.SystemClock;
import android.provider.Settings;
import java.net.InetSocketAddress;
import java.net.Socket;

/**
 * Optimasi jaringan game yang memang bisa dilakukan aplikasi biasa:
 * 1. Uji kualitas (ping, jitter, packet loss) lewat koneksi TCP asli + info Wi-Fi/seluler.
 * 2. Wi-Fi low-latency lock: Wi-Fi tidak masuk mode hemat daya selama hub aktif.
 * 3. DNS pribadi tercepat (DNS-over-TLS), butuh izin WRITE_SECURE_SETTINGS sekali lewat adb. Bisa dipulihkan.
 * Tidak ada klaim palsu: aplikasi biasa tidak bisa memberi prioritas paket ke game lain tanpa root.
 */
final class NetEngine {
    private NetEngine() { }

    static final String[] DNS_NAME = {"Cloudflare", "Google", "Quad9"};
    static final String[] DNS_HOST = {"one.one.one.one", "dns.google", "dns.quad9.net"};
    private static final String[] PING_HOST = {"1.1.1.1", "8.8.8.8", "9.9.9.9"};

    static final class Quality {
        int avg = -1, best = -1, jitter = 0, loss = 100;
        String rating = "TIDAK ADA INTERNET";
        String link = "";
        String tip = "";
    }

    /** Waktu connect TCP dalam ms, atau -1 bila gagal. */
    private static int tcp(String host, int port, int timeoutMs) {
        Socket s = new Socket();
        try {
            InetSocketAddress addr = new InetSocketAddress(host, port);
            long t0 = SystemClock.elapsedRealtime();
            s.connect(addr, timeoutMs);
            return (int) (SystemClock.elapsedRealtime() - t0);
        } catch (Throwable e) {
            return -1;
        } finally {
            try { s.close(); } catch (Throwable ignored) { }
        }
    }

    private static boolean online(Context c) {
        try {
            ConnectivityManager cm = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
            Network n = cm.getActiveNetwork();
            if (n == null) return false;
            NetworkCapabilities nc = cm.getNetworkCapabilities(n);
            return nc != null && nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
        } catch (Throwable e) { return true; }
    }

    /** Blocking. Panggil dari thread background. */
    static Quality measure(Context c) {
        Quality q = new Quality();
        link(c, q);
        if (!online(c)) return q;
        final int rounds = 5;
        int total = 0, okAll = 0, hostsOk = 0, best = Integer.MAX_VALUE;
        long avgSum = 0, jitSum = 0;
        for (String h : PING_HOST) {
            int ok = 0, prev = -1, fails = 0; long sum = 0, js = 0; int jn = 0;
            for (int i = 0; i < rounds; i++) {
                total++;
                if (fails >= 2 && ok == 0) continue; // host mati: jangan buang waktu
                int ms = tcp(h, 443, 1200);
                if (ms < 0) { fails++; continue; }
                ok++; sum += ms; best = Math.min(best, ms);
                if (prev >= 0) { js += Math.abs(ms - prev); jn++; }
                prev = ms;
                try { Thread.sleep(60); } catch (InterruptedException ignored) { }
            }
            if (ok > 0) { hostsOk++; okAll += ok; avgSum += sum / ok; jitSum += jn == 0 ? 0 : js / jn; }
        }
        if (hostsOk == 0) return q;
        q.avg = (int) (avgSum / hostsOk);
        q.best = best;
        q.jitter = (int) (jitSum / hostsOk);
        q.loss = Math.round(100f * (total - okAll) / total);
        if (q.avg < 45 && q.jitter < 12 && q.loss == 0) q.rating = "SANGAT BAGUS";
        else if (q.avg < 90 && q.jitter < 25 && q.loss <= 5) q.rating = "BAGUS";
        else if (q.avg < 160 && q.loss <= 15) q.rating = "CUKUP";
        else q.rating = "BURUK";
        if (q.tip.isEmpty()) {
            if (q.loss > 3) q.tip = "Ada packet loss • dekatkan ke router atau restart router";
            else if (q.jitter > 25) q.tip = "Jitter tinggi • hentikan unduhan/streaming di latar";
        }
        return q;
    }

    /** Isi q.link dan q.tip dari jaringan aktif (Wi-Fi: pita, kekuatan sinyal, kecepatan link). */
    @SuppressWarnings("deprecation")
    static void link(Context c, Quality q) {
        try {
            ConnectivityManager cm = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
            Network n = cm.getActiveNetwork();
            NetworkCapabilities nc = n == null ? null : cm.getNetworkCapabilities(n);
            if (nc == null) { q.link = "Tidak terhubung"; return; }
            if (nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                WifiManager wm = (WifiManager) c.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
                WifiInfo wi = wm.getConnectionInfo();
                int f = wi.getFrequency(), rssi = wi.getRssi(), speed = wi.getLinkSpeed();
                String band = f >= 5925 ? "6 GHz" : f >= 4900 ? "5 GHz" : f > 0 ? "2.4 GHz" : "";
                q.link = ("Wi-Fi " + band + " • " + rssi + " dBm • " + speed + " Mbps").replace("  ", " ");
                if (rssi < -75) q.tip = "Sinyal Wi-Fi lemah • dekatkan ke router";
                else if (f > 0 && f < 3000) q.tip = "Pakai Wi-Fi 5 GHz bila router mendukung";
            } else if (nc.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) {
                q.link = "Data seluler • sekitar " + (nc.getLinkDownstreamBandwidthKbps() / 1000) + " Mbps (perkiraan sistem)";
                q.tip = "Wi-Fi 5 GHz yang kuat biasanya lebih stabil untuk game";
            } else {
                q.link = "Jaringan lain";
            }
        } catch (Throwable e) {
            q.link = "Info jaringan tidak terbaca";
        }
    }

    // ------------------------------------------------------------ Wi-Fi low-latency lock
    private static WifiManager.WifiLock lock;

    @SuppressWarnings("deprecation")
    static synchronized boolean lockOn(Context c) {
        try {
            if (lock == null) {
                WifiManager wm = (WifiManager) c.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
                int mode = Build.VERSION.SDK_INT >= 29 ? WifiManager.WIFI_MODE_FULL_LOW_LATENCY : WifiManager.WIFI_MODE_FULL_HIGH_PERF;
                lock = wm.createWifiLock(mode, "imzyy:netboost");
                lock.setReferenceCounted(false);
            }
            if (!lock.isHeld()) lock.acquire();
            return lock.isHeld();
        } catch (Throwable e) {
            return false;
        }
    }

    static synchronized void lockOff() {
        try { if (lock != null && lock.isHeld()) lock.release(); } catch (Throwable ignored) { }
    }

    static synchronized boolean lockHeld() { return lock != null && lock.isHeld(); }

    // ------------------------------------------------------------ DNS pribadi
    static boolean canSecure(Context c) { return GpuEngine.canSecure(c); }

    /** {indeks DNS_HOST, ms} yang tercepat (DNS-over-TLS port 853), atau null bila semua gagal. Blocking. */
    static int[] fastestDns() {
        int bestI = -1, bestMs = Integer.MAX_VALUE;
        for (int i = 0; i < DNS_HOST.length; i++) {
            long sum = 0; int ok = 0;
            for (int k = 0; k < 4; k++) {
                int ms = tcp(DNS_HOST[i], 853, 1500);
                if (ms >= 0) { sum += ms; ok++; }
            }
            if (ok >= 2) {
                int avg = (int) (sum / ok);
                if (avg < bestMs) { bestMs = avg; bestI = i; }
            }
        }
        return bestI < 0 ? null : new int[]{bestI, bestMs};
    }

    static boolean applyDns(Context c, String host) {
        try {
            ContentResolver cr = c.getContentResolver();
            SharedPreferences sp = c.getSharedPreferences("turbo", Context.MODE_PRIVATE);
            if (!sp.getBoolean("dns_applied", false)) {
                String pm = Settings.Global.getString(cr, "private_dns_mode");
                String ph = Settings.Global.getString(cr, "private_dns_specifier");
                sp.edit().putString("dns_prev_mode", pm == null ? "opportunistic" : pm)
                        .putString("dns_prev_host", ph == null ? "" : ph).apply();
            }
            Settings.Global.putString(cr, "private_dns_specifier", host);
            Settings.Global.putString(cr, "private_dns_mode", "hostname");
            sp.edit().putBoolean("dns_applied", true).putString("dns_host", host).apply();
            return true;
        } catch (Throwable e) {
            return false;
        }
    }

    /** Kembalikan DNS pribadi ke pengaturan sebelum diubah IMZYY. */
    static boolean restoreDns(Context c) {
        try {
            SharedPreferences sp = c.getSharedPreferences("turbo", Context.MODE_PRIVATE);
            if (!sp.getBoolean("dns_applied", false)) return false;
            ContentResolver cr = c.getContentResolver();
            Settings.Global.putString(cr, "private_dns_specifier", sp.getString("dns_prev_host", ""));
            Settings.Global.putString(cr, "private_dns_mode", sp.getString("dns_prev_mode", "opportunistic"));
            sp.edit().putBoolean("dns_applied", false).apply();
            return true;
        } catch (Throwable e) {
            return false;
        }
    }
}
