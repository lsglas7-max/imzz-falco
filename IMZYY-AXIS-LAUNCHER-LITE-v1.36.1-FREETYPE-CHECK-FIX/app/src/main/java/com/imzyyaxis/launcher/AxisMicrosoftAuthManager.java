package com.imzyyaxis.launcher;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/** Official Microsoft device-code -> Xbox Live -> XSTS -> Minecraft Services flow. */
final class AxisMicrosoftAuthManager {
    interface DeviceCodeListener { void onDeviceCode(JSONObject safeCodePayload); }

    private static final String DEVICE_CODE_URL = "https://login.microsoftonline.com/consumers/oauth2/v2.0/devicecode";
    private static final String TOKEN_URL = "https://login.microsoftonline.com/consumers/oauth2/v2.0/token";
    private static final String XBOX_AUTH_URL = "https://user.auth.xboxlive.com/user/authenticate";
    private static final String XSTS_URL = "https://xsts.auth.xboxlive.com/xsts/authorize";
    private static final String MC_LOGIN_URL = "https://api.minecraftservices.com/authentication/login_with_xbox";
    private static final String MC_ENTITLEMENTS_URL = "https://api.minecraftservices.com/entitlements/mcstore";
    private static final String MC_PROFILE_URL = "https://api.minecraftservices.com/minecraft/profile";

    private final AxisSecureTokenStore tokenStore;

    AxisMicrosoftAuthManager(Context context) { tokenStore = new AxisSecureTokenStore(context); }

    JSONObject login(String clientId, DeviceCodeListener listener) throws Exception {
        requireClientId(clientId);
        JSONObject device = postForm(DEVICE_CODE_URL, form("client_id", clientId,
                "scope", "XboxLive.signin offline_access"));
        String deviceCode = required(device, "device_code");
        String userCode = required(device, "user_code");
        String verificationUri = device.optString("verification_uri", "https://microsoft.com/devicelogin");
        int expiresIn = Math.max(60, device.optInt("expires_in", 900));
        int interval = Math.max(5, device.optInt("interval", 5));
        if (listener != null) {
            JSONObject safe = new JSONObject();
            safe.put("userCode", userCode);
            safe.put("verificationUri", verificationUri);
            safe.put("message", device.optString("message", "Buka halaman Microsoft dan masukkan kode ini."));
            safe.put("expiresInSeconds", expiresIn);
            listener.onDeviceCode(safe);
        }

        long deadline = System.currentTimeMillis() + expiresIn * 1000L;
        JSONObject microsoftToken = null;
        while (System.currentTimeMillis() < deadline) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedException("Microsoft sign-in was cancelled.");
            Thread.sleep(interval * 1000L);
            try {
                microsoftToken = postForm(TOKEN_URL, form(
                        "grant_type", "urn:ietf:params:oauth:grant-type:device_code",
                        "client_id", clientId,
                        "device_code", deviceCode), true);
                break;
            } catch (OAuthPendingException pending) {
                continue;
            } catch (OAuthSlowDownException slowDown) {
                interval += 5;
            }
        }
        if (microsoftToken == null) throw new IOException("Microsoft device-code login expired before approval.");
        JSONObject account = completeMinecraftLogin(clientId, microsoftToken, "");
        tokenStore.save(account);
        return publicAccount(account);
    }

    JSONObject getSavedAccount() {
        JSONObject stored = tokenStore.load();
        if (stored == null) return new JSONObject();
        return publicAccount(stored);
    }

    void logout() throws IOException { tokenStore.clear(); }

    /** Refreshes an expiring Minecraft session with the stored Microsoft refresh token. */
    JSONObject getAccountForLaunch() throws Exception {
        JSONObject stored = tokenStore.load();
        if (stored == null || !stored.has("accessToken")) return new JSONObject();
        long expiresAt = stored.optLong("minecraftExpiresAt", 0L);
        if (expiresAt > System.currentTimeMillis() + 120_000L) return stored;
        String clientId = required(stored, "clientId");
        String refreshToken = required(stored, "refreshToken");
        JSONObject refreshedMicrosoft = postForm(TOKEN_URL, form(
                "client_id", clientId,
                "grant_type", "refresh_token",
                "refresh_token", refreshToken,
                "scope", "XboxLive.signin offline_access"));
        JSONObject refreshed = completeMinecraftLogin(clientId, refreshedMicrosoft, refreshToken);
        tokenStore.save(refreshed);
        return refreshed;
    }

    private JSONObject completeMinecraftLogin(String clientId, JSONObject microsoftToken,
            String previousRefreshToken) throws Exception {
        String microsoftAccess = required(microsoftToken, "access_token");
        JSONObject xboxRequest = new JSONObject();
        xboxRequest.put("Properties", new JSONObject()
                .put("AuthMethod", "RPS")
                .put("SiteName", "user.auth.xboxlive.com")
                .put("RpsTicket", "d=" + microsoftAccess));
        xboxRequest.put("RelyingParty", "http://auth.xboxlive.com");
        xboxRequest.put("TokenType", "JWT");
        JSONObject xbox = postJson(XBOX_AUTH_URL, xboxRequest, null);
        String xboxToken = required(xbox, "Token");
        String userHash = firstClaim(xbox, "uhs");

        JSONObject xstsRequest = new JSONObject();
        xstsRequest.put("Properties", new JSONObject()
                .put("SandboxId", "RETAIL")
                .put("UserTokens", new JSONArray().put(xboxToken)));
        xstsRequest.put("RelyingParty", "rp://api.minecraftservices.com/");
        xstsRequest.put("TokenType", "JWT");
        JSONObject xsts = postJson(XSTS_URL, xstsRequest, null);
        String xstsToken = required(xsts, "Token");
        String xstsHash = firstClaim(xsts, "uhs");
        if (!xstsHash.isEmpty()) userHash = xstsHash;

        JSONObject minecraftLogin = postJson(MC_LOGIN_URL,
                new JSONObject().put("identityToken", "XBL3.0 x=" + userHash + ";" + xstsToken), null);
        String minecraftAccess = required(minecraftLogin, "access_token");
        JSONObject entitlements = getJson(MC_ENTITLEMENTS_URL, minecraftAccess);
        if (!hasMinecraftOwnership(entitlements.optJSONArray("items"))) {
            throw new IOException("Minecraft Java entitlement was not found on this Microsoft account.");
        }
        JSONObject profile = getJson(MC_PROFILE_URL, minecraftAccess);
        String id = required(profile, "id");
        String name = required(profile, "name");
        if (!id.matches("(?i)[0-9a-f]{32}")) throw new IOException("Minecraft profile UUID is invalid.");

        JSONObject stored = new JSONObject();
        stored.put("name", name);
        stored.put("id", id);
        stored.put("accessToken", minecraftAccess);
        stored.put("userType", "msa");
        stored.put("xuid", firstClaim(xsts, "xid"));
        stored.put("clientId", clientId);
        stored.put("refreshToken", microsoftToken.optString("refresh_token", previousRefreshToken));
        stored.put("minecraftExpiresAt", System.currentTimeMillis() + Math.max(60, minecraftLogin.optInt("expires_in", 3600)) * 1000L);
        stored.put("microsoftExpiresAt", System.currentTimeMillis() + Math.max(60, microsoftToken.optInt("expires_in", 3600)) * 1000L);
        return stored;
    }

    private static JSONObject publicAccount(JSONObject account) {
        JSONObject result = new JSONObject();
        try {
            result.put("signedIn", account != null && account.has("accessToken"));
            if (account != null) {
                result.put("name", account.optString("name", ""));
                result.put("id", account.optString("id", ""));
                result.put("userType", account.optString("userType", "msa"));
                result.put("minecraftExpiresAt", account.optLong("minecraftExpiresAt", 0));
            }
        } catch (Exception ignored) { }
        return result;
    }

    private static boolean hasMinecraftOwnership(JSONArray items) {
        if (items == null) return false;
        for (int i = 0; i < items.length(); i++) {
            JSONObject item = items.optJSONObject(i);
            if (item == null) continue;
            String name = item.optString("name", "").toLowerCase(java.util.Locale.ROOT);
            String id = item.optString("id", "").toLowerCase(java.util.Locale.ROOT);
            if (name.contains("minecraft") || id.contains("minecraft")) return true;
        }
        return false;
    }

    private static String firstClaim(JSONObject response, String key) {
        JSONObject claims = response.optJSONObject("DisplayClaims");
        JSONArray xui = claims == null ? null : claims.optJSONArray("xui");
        JSONObject first = xui == null || xui.length() == 0 ? null : xui.optJSONObject(0);
        return first == null ? "" : first.optString(key, "");
    }

    private static JSONObject postForm(String endpoint, String body) throws Exception {
        return postForm(endpoint, body, false);
    }

    private static JSONObject postForm(String endpoint, String body, boolean allowPollingErrors) throws Exception {
        HttpURLConnection connection = open(endpoint, "application/x-www-form-urlencoded");
        try {
            connection.setRequestMethod("POST");
            write(connection, body);
            JSONObject response = readResponse(connection, allowPollingErrors);
            String error = response.optString("error", "");
            if ("authorization_pending".equals(error)) throw new OAuthPendingException();
            if ("slow_down".equals(error)) throw new OAuthSlowDownException();
            if (!error.isEmpty()) throw new IOException("Microsoft OAuth error: " + error + " " + response.optString("error_description", ""));
            return response;
        } finally { connection.disconnect(); }
    }

    private static JSONObject postJson(String endpoint, JSONObject body, String bearer) throws Exception {
        HttpURLConnection connection = open(endpoint, "application/json; charset=utf-8");
        try {
            connection.setRequestMethod("POST");
            if (bearer != null && !bearer.isEmpty()) connection.setRequestProperty("Authorization", "Bearer " + bearer);
            write(connection, body.toString());
            return readResponse(connection);
        } finally { connection.disconnect(); }
    }

    private static JSONObject getJson(String endpoint, String bearer) throws Exception {
        HttpURLConnection connection = open(endpoint, "application/json");
        try {
            connection.setRequestMethod("GET");
            if (bearer != null && !bearer.isEmpty()) connection.setRequestProperty("Authorization", "Bearer " + bearer);
            return readResponse(connection);
        } finally { connection.disconnect(); }
    }

    private static HttpURLConnection open(String endpoint, String contentType) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(endpoint).openConnection();
        connection.setConnectTimeout(15000);
        connection.setReadTimeout(20000);
        connection.setUseCaches(false);
        connection.setInstanceFollowRedirects(false);
        connection.setRequestProperty("Accept", "application/json");
        connection.setRequestProperty("Content-Type", contentType);
        connection.setRequestProperty("User-Agent", "IMZYY-AXIS-Launcher/" + BuildConfig.VERSION_NAME);
        return connection;
    }

    private static void write(HttpURLConnection connection, String body) throws Exception {
        connection.setDoOutput(true);
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        connection.setFixedLengthStreamingMode(bytes.length);
        try (OutputStream output = connection.getOutputStream()) { output.write(bytes); }
    }

    private static JSONObject readResponse(HttpURLConnection connection) throws Exception {
        return readResponse(connection, false);
    }

    private static JSONObject readResponse(HttpURLConnection connection, boolean allowPollingErrors) throws Exception {
        int code = connection.getResponseCode();
        InputStream stream = code >= 200 && code < 300 ? connection.getInputStream() : connection.getErrorStream();
        String text = readBounded(stream, 1024 * 1024);
        JSONObject response;
        try { response = new JSONObject(text); }
        catch (Exception error) { throw new IOException("Authentication service returned invalid JSON (HTTP " + code + ")."); }
        if (code < 200 || code >= 300) {
            String oauthError = response.optString("error", "");
            if (allowPollingErrors && ("authorization_pending".equals(oauthError) || "slow_down".equals(oauthError))) {
                return response;
            }
            String message = response.optString("error_description", response.optString("message", oauthError.isEmpty() ? "HTTP " + code : oauthError));
            throw new IOException("Authentication request failed (HTTP " + code + "): " + message);
        }
        return response;
    }

    private static String readBounded(InputStream stream, int maximum) throws Exception {
        if (stream == null) return "{}";
        try (InputStream input = stream; ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[4096];
            int read;
            while ((read = input.read(buffer)) != -1) {
                if (output.size() + read > maximum) throw new IOException("Authentication response exceeded the size limit.");
                output.write(buffer, 0, read);
            }
            return new String(output.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private static String form(String... values) throws Exception {
        if (values.length % 2 != 0) throw new IllegalArgumentException("Form key/value count is invalid.");
        StringBuilder output = new StringBuilder();
        for (int i = 0; i < values.length; i += 2) {
            if (output.length() > 0) output.append('&');
            output.append(URLEncoder.encode(values[i], "UTF-8"));
            output.append('=');
            output.append(URLEncoder.encode(values[i + 1], "UTF-8"));
        }
        return output.toString();
    }

    private static String required(JSONObject value, String key) throws IOException {
        String result = value == null ? "" : value.optString(key, "").trim();
        if (result.isEmpty()) throw new IOException("Authentication response is missing " + key + ".");
        return result;
    }

    private static void requireClientId(String clientId) {
        if (clientId == null || !clientId.matches("(?i)[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")) {
            throw new IllegalStateException("Set AXIS_MICROSOFT_CLIENT_ID to your registered Microsoft application client ID before signing in.");
        }
    }

    private static final class OAuthPendingException extends IOException { private static final long serialVersionUID = 1L; }
    private static final class OAuthSlowDownException extends IOException { private static final long serialVersionUID = 1L; }
}
