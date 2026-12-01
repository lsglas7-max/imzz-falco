package com.imzyyaxis.launcher;

import android.content.SharedPreferences;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;

/** Owns LAN discovery, online room creation and authenticated TCP tunnel lifecycles. */
final class AxisInviteService {
    private static final String KEY_RELAY_URL = "axis_invite_relay_url";
    private final SharedPreferences preferences;
    private AxisLanInvite.Host lanHost;
    private AxisTcpTunnel.HostTunnel onlineHost;
    private AxisTcpTunnel.GuestTunnel onlineGuest;
    private String activeRoomId = "";
    private String activeHostToken = "";
    private String activeRoomRelayUrl = "";
    private String currentMode = "none";

    AxisInviteService(SharedPreferences preferences) { this.preferences = preferences; }

    synchronized String relayUrl() { return preferences.getString(KEY_RELAY_URL, ""); }

    synchronized JSONObject saveRelayUrl(String value) {
        String clean = value == null ? "" : value.trim().replaceAll("/+$", "");
        try {
            if (!clean.isEmpty()) new AxisOnlineInvite(clean);
            boolean saved = preferences.edit().putString(KEY_RELAY_URL, clean).commit();
            if (!saved) throw new IOException("Alamat relay tidak dapat disimpan.");
            return add(result(true, clean.isEmpty() ? "Alamat online relay dihapus." : "Alamat online relay disimpan."), "relayUrl", clean);
        } catch (Exception e) {
            return result(false, safeMessage(e));
        }
    }

    synchronized JSONObject startLanHost(int gamePort) {
        try {
            verifyLocalGamePort(gamePort);
            closeActiveRoomBestEffort();
            stopAll();
            String code = AxisInviteCode.create();
            lanHost = AxisLanInvite.startHost(code, gamePort);
            currentMode = "lan-host";
            JSONObject out = result(true, "Invite LAN aktif. Perangkat lain harus berada di jaringan Wi-Fi yang sama.");
            add(out, "mode", "lan"); add(out, "code", code); add(out, "port", gamePort);
            add(out, "hostActive", true); add(out, "gameReady", true);
            return out;
        } catch (Exception e) {
            closeActiveRoomBestEffort();
            stopAll();
            JSONObject failure = result(false, "Gagal membuat invite LAN: " + safeMessage(e));
            add(failure, "mode", "lan");
            return failure;
        }
    }

    JSONObject resolveLanInvite(String rawCode) {
        try {
            AxisLanInvite.ResolvedInvite target = AxisLanInvite.resolve(rawCode, 4500);
            verifyRemoteGamePort(target.addressText(), target.port);
            JSONObject out = result(true, "Kode LAN ditemukan dan port TCP host merespons. Ini belum menguji handshake Minecraft.");
            add(out, "mode", "lan"); add(out, "host", target.addressText()); add(out, "port", target.port);
            add(out, "serverAddress", target.addressText() + ":" + target.port); add(out, "tcpReachable", true);
            return out;
        } catch (Exception e) {
            JSONObject failure = result(false, "Tidak dapat bergabung melalui kode LAN: " + safeMessage(e));
            add(failure, "mode", "lan");
            return failure;
        }
    }

    synchronized JSONObject createOnlineHost(int gamePort) {
        AxisOnlineInvite api = null;
        JSONObject room = null;
        try {
            String relay = relayUrl();
            if (relay.isEmpty()) throw new IllegalStateException("Atur URL online relay terlebih dahulu. Deploy services/axis-invite-relay dan masukkan URL HTTPS-nya.");
            verifyLocalGamePort(gamePort);
            closeActiveRoomBestEffort();
            stopAll();
            api = new AxisOnlineInvite(relay);
            room = api.createRoom(gamePort);
            AxisTcpTunnel.HostTunnel tunnel = AxisTcpTunnel.startHost(
                    api.websocketUrl(room, "host"), room.getString("hostToken"), gamePort);
            onlineHost = tunnel;
            activeRoomId = room.getString("roomId");
            activeHostToken = room.getString("hostToken");
            activeRoomRelayUrl = relay;
            currentMode = "online-host";
            JSONObject out = result(true, "Room online dan TCP relay host sudah tersambung. Server Minecraft lokal harus tetap aktif.");
            add(out, "mode", "online"); add(out, "code", "AX-" + room.getString("code"));
            add(out, "roomId", activeRoomId); add(out, "relayUrl", relay); add(out, "port", gamePort);
            add(out, "hostActive", true); add(out, "gameReady", true);
            return out;
        } catch (Exception e) {
            if (api != null && room != null) {
                try { api.closeRoom(room.optString("roomId", ""), room.optString("hostToken", "")); }
                catch (Exception ignored) { }
            }
            stopAll();
            JSONObject failure = result(false, "Gagal membuat room online: " + safeMessage(e));
            add(failure, "mode", "online");
            return failure;
        }
    }

    synchronized JSONObject joinOnline(String rawCode, String playerName) {
        try {
            String relay = relayUrl();
            if (relay.isEmpty()) throw new IllegalStateException("Atur URL online relay terlebih dahulu.");
            closeActiveRoomBestEffort();
            stopAll();
            AxisOnlineInvite api = new AxisOnlineInvite(relay);
            JSONObject room = api.joinRoom(rawCode, playerName);
            AxisTcpTunnel.GuestTunnel tunnel = AxisTcpTunnel.startGuest(
                    api.websocketUrl(room, "guest"), room.getString("guestToken"));
            onlineGuest = tunnel;
            currentMode = "online-guest";
            JSONObject out = result(true, "Kode online valid dan proxy TCP lokal sudah dibuka. Tunnel ke host dimulai saat client Minecraft mengakses alamat proxy ini.");
            add(out, "mode", "online"); add(out, "code", "AX-" + room.getString("code"));
            add(out, "host", "127.0.0.1"); add(out, "port", tunnel.getLocalPort());
            add(out, "serverAddress", "127.0.0.1:" + tunnel.getLocalPort());
            add(out, "targetPort", room.getInt("targetPort")); add(out, "localProxyReady", true);
            return out;
        } catch (Exception e) {
            stopAll();
            JSONObject failure = result(false, "Gagal bergabung ke room online: " + safeMessage(e));
            add(failure, "mode", "online");
            return failure;
        }
    }

    synchronized JSONObject stop() {
        boolean relayClosed = closeActiveRoomBestEffort();
        stopAll();
        JSONObject out = result(true, relayClosed
                ? "Invite, room online, dan tunnel AXIS dihentikan."
                : "Tunnel AXIS dihentikan. Room relay akan kedaluwarsa otomatis jika permintaan penutupan tidak tersampaikan.");
        add(out, "mode", "online");
        return out;
    }

    synchronized JSONObject status() {
        JSONObject status = result(true, "Status jaringan invite AXIS.");
        add(status, "mode", currentMode); add(status, "relayUrl", relayUrl());
        add(status, "lanHostActive", lanHost != null);
        add(status, "onlineHostActive", onlineHost != null);
        add(status, "onlineGuestActive", onlineGuest != null);
        return status;
    }

    synchronized void shutdown() { stopAll(); }

    private boolean closeActiveRoomBestEffort() {
        if (activeRoomId.isEmpty() || activeHostToken.isEmpty()) return true;
        try {
            new AxisOnlineInvite(activeRoomRelayUrl.isEmpty() ? relayUrl() : activeRoomRelayUrl)
                    .closeRoom(activeRoomId, activeHostToken);
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    private void stopAll() {
        if (lanHost != null) { lanHost.close(); lanHost = null; }
        if (onlineHost != null) { onlineHost.close(); onlineHost = null; }
        if (onlineGuest != null) { onlineGuest.close(); onlineGuest = null; }
        activeRoomId = "";
        activeHostToken = "";
        activeRoomRelayUrl = "";
        currentMode = "none";
    }

    private static void verifyLocalGamePort(int port) throws IOException {
        if (port < 1 || port > 65535) throw new IllegalArgumentException("Port Minecraft harus 1–65535.");
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress("127.0.0.1", port), 1500);
        } catch (IOException e) {
            throw new IOException("Tidak ada server Minecraft yang mendengarkan di 127.0.0.1:" + port + ". Buka world ke LAN atau mulai server lebih dulu.", e);
        }
    }

    private static void verifyRemoteGamePort(String host, int port) throws IOException {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, port), 3000);
        }
    }

    private static JSONObject result(boolean ok, String message) {
        JSONObject out = new JSONObject();
        add(out, "ok", ok); add(out, "message", message);
        return out;
    }

    private static JSONObject add(JSONObject target, String key, Object value) {
        try { target.put(key, value); } catch (JSONException ignored) { }
        return target;
    }

    private static String safeMessage(Exception e) {
        return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
    }
}
