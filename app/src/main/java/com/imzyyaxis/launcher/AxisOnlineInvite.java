package com.imzyyaxis.launcher;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/** HTTPS rendezvous API. Tokens are opaque room capabilities and are never logged. */
final class AxisOnlineInvite {
    private final String baseUrl;

    AxisOnlineInvite(String value) {
        String clean = value == null ? "" : value.trim().replaceAll("/+$", "");
        if (clean.length() > 250) throw new IllegalArgumentException("Alamat relay terlalu panjang.");
        try {
            URI parsed = URI.create(clean);
            String scheme = parsed.getScheme() == null ? "" : parsed.getScheme().toLowerCase(java.util.Locale.ROOT);
            String host = parsed.getHost() == null ? "" : parsed.getHost().toLowerCase(java.util.Locale.ROOT);
            boolean localHttp = "http".equals(scheme)
                    && ("127.0.0.1".equals(host) || "localhost".equals(host) || "10.0.2.2".equals(host));
            String path = parsed.getPath();
            if (!("https".equals(scheme) || localHttp) || parsed.getHost() == null
                    || (path != null && !path.isEmpty() && !"/".equals(path))
                    || parsed.getUserInfo() != null || parsed.getQuery() != null || parsed.getFragment() != null) {
                throw new IllegalArgumentException("Alamat relay harus HTTPS. HTTP hanya boleh untuk localhost pengujian.");
            }
        } catch (IllegalArgumentException error) {
            throw new IllegalArgumentException("Alamat relay bukan URL yang valid.", error);
        }
        this.baseUrl = clean;
    }

    JSONObject createRoom(int gamePort) throws Exception {
        JSONObject body = new JSONObject().put("targetPort", gamePort);
        JSONObject result = request("POST", "/v1/rooms", body, null);
        validateRoomResult(result, true);
        return result;
    }

    JSONObject joinRoom(String code, String playerName) throws Exception {
        String normalized = AxisInviteCode.normalizeOnline(code);
        if (normalized.isEmpty()) throw new IllegalArgumentException("Kode online harus AX-XXXXXXXX.");
        String name = playerName == null ? "" : playerName.trim();
        if (!name.matches("[A-Za-z0-9_]{3,16}")) throw new IllegalArgumentException("Username offline harus 3–16 karakter.");
        JSONObject body = new JSONObject().put("playerName", name);
        JSONObject result = request("POST", "/v1/rooms/" + normalized + "/join", body, null);
        validateRoomResult(result, false);
        return result;
    }

    void closeRoom(String roomId, String hostToken) throws Exception {
        request("DELETE", "/v1/rooms/" + roomId, null, hostToken);
    }

    String websocketUrl(JSONObject response, String role) throws Exception {
        String relay = response.getString("relayUrl");
        boolean localHttpRelay = baseUrl.startsWith("http://127.0.0.1") || baseUrl.startsWith("http://localhost")
                || baseUrl.startsWith("http://10.0.2.2");
        if (!relay.startsWith("wss://") && !(localHttpRelay && relay.startsWith("ws://"))) {
            throw new IllegalArgumentException("Relay publik wajib menggunakan WSS.");
        }
        return relay + "?room=" + java.net.URLEncoder.encode(response.getString("roomId"), "UTF-8")
                + "&role=" + java.net.URLEncoder.encode(role, "UTF-8");
    }

    private JSONObject request(String method, String path, JSONObject body, String bearer) throws Exception {
        HttpURLConnection connection = null;
        try {
            URL url = URI.create(baseUrl + path).toURL();
            connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod(method);
            connection.setConnectTimeout(8000);
            connection.setReadTimeout(10000);
            connection.setUseCaches(false);
            connection.setRequestProperty("Accept", "application/json");
            if (bearer != null && !bearer.isEmpty()) connection.setRequestProperty("Authorization", "Bearer " + bearer);
            if (body != null) {
                connection.setDoOutput(true);
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                byte[] bytes = body.toString().getBytes(StandardCharsets.UTF_8);
                connection.setFixedLengthStreamingMode(bytes.length);
                try (OutputStream output = connection.getOutputStream()) { output.write(bytes); }
            }
            int status = connection.getResponseCode();
            InputStream stream = status >= 200 && status < 300 ? connection.getInputStream() : connection.getErrorStream();
            StringBuilder text = new StringBuilder();
            if (stream != null) {
                try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        if (text.length() + line.length() > 32 * 1024) throw new IllegalStateException("Respons relay terlalu besar.");
                        text.append(line);
                    }
                }
            }
            JSONObject result = text.length() == 0 ? new JSONObject() : new JSONObject(text.toString());
            if (status < 200 || status >= 300 || !result.optBoolean("ok", false)) {
                throw new IllegalStateException(result.optString("error", "Relay menolak permintaan (HTTP " + status + ")."));
            }
            return result;
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private void validateRoomResult(JSONObject result, boolean host) {
        if (!result.optString("roomId", "").matches("[0-9a-fA-F-]{36}")) throw new IllegalStateException("Room ID relay tidak valid.");
        if (!result.optString("code", "").matches("[A-HJ-NP-Z2-9]{8}")) throw new IllegalStateException("Invite code relay tidak valid.");
        if (result.optInt("targetPort", 0) < 1 || result.optInt("targetPort", 0) > 65535) throw new IllegalStateException("Port target relay tidak valid.");
        if (host && result.optString("hostToken", "").length() < 32) throw new IllegalStateException("Token host relay tidak valid.");
        if (!host && result.optString("guestToken", "").length() < 32) throw new IllegalStateException("Token guest relay tidak valid.");
        String websocket = result.optString("relayUrl", "");
        try {
            URI api = URI.create(baseUrl);
            URI relay = URI.create(websocket);
            boolean localHttpRelay = "http".equalsIgnoreCase(api.getScheme());
            String expectedScheme = localHttpRelay ? "ws" : "wss";
            int apiPort = api.getPort() >= 0 ? api.getPort() : (localHttpRelay ? 80 : 443);
            int relayPort = relay.getPort() >= 0 ? relay.getPort() : ("ws".equalsIgnoreCase(relay.getScheme()) ? 80 : 443);
            if (!expectedScheme.equalsIgnoreCase(relay.getScheme())
                    || api.getHost() == null || relay.getHost() == null
                    || !api.getHost().equalsIgnoreCase(relay.getHost()) || apiPort != relayPort
                    || !"/v1/relay".equals(relay.getPath()) || relay.getQuery() != null
                    || relay.getUserInfo() != null || relay.getFragment() != null) {
                throw new IllegalStateException("URL WebSocket relay tidak cocok dengan origin API yang dikonfigurasi.");
            }
        } catch (IllegalStateException error) {
            throw error;
        } catch (RuntimeException error) {
            throw new IllegalStateException("URL WebSocket relay tidak valid.", error);
        }
    }
}
