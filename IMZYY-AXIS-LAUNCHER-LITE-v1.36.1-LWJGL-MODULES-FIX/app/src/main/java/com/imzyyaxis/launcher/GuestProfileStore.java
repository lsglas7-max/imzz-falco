package com.imzyyaxis.launcher;

import android.content.SharedPreferences;

import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Locale;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/** Device-local launcher profile. Credentials never leave this device. */
final class GuestProfileStore {
    private static final String USER = "guest_username";
    private static final String SALT = "guest_salt";
    private static final String HASH = "guest_password_hash";
    private static final String SESSION = "guest_session";
    private static final int ITERATIONS = 160_000;

    private final SharedPreferences prefs;

    GuestProfileStore(SharedPreferences prefs) {
        this.prefs = prefs;
    }

    synchronized JSONObject register(String username, String password) {
        String clean = normalizeUsername(username);
        if (clean.isEmpty()) return result(false, "Username harus 3–16 karakter: huruf, angka, atau underscore.");
        if (password == null || password.length() < 6 || password.length() > 128) {
            return result(false, "Password lokal minimal 6 karakter dan maksimal 128 karakter.");
        }
        if (!prefs.getString(USER, "").isEmpty()) return result(false, "Guest profile sudah dibuat di perangkat ini. Gunakan Login.");
        try {
            byte[] salt = new byte[16];
            new SecureRandom().nextBytes(salt);
            byte[] hash = derive(password.toCharArray(), salt);
            prefs.edit()
                    .putString(USER, clean)
                    .putString(SALT, toHex(salt))
                    .putString(HASH, toHex(hash))
                    .putBoolean(SESSION, true)
                    .apply();
            return result(true, "Guest profile lokal berhasil dibuat. Username dan password ini hanya berlaku di perangkat ini, bukan akun Minecraft.");
        } catch (Exception e) {
            return result(false, "Tidak dapat membuat profil: " + safeMessage(e));
        }
    }

    synchronized JSONObject login(String username, String password) {
        String savedUser = prefs.getString(USER, "");
        String clean = normalizeUsername(username);
        if (savedUser.isEmpty()) return result(false, "Belum ada guest profile. Buat profil lokal terlebih dahulu.");
        if (!savedUser.equalsIgnoreCase(clean)) return result(false, "Username tidak cocok.");
        if (password == null || password.isEmpty()) return result(false, "Masukkan password.");
        try {
            byte[] salt = fromHex(prefs.getString(SALT, ""));
            byte[] expected = fromHex(prefs.getString(HASH, ""));
            byte[] actual = derive(password.toCharArray(), salt);
            if (!MessageDigest.isEqual(expected, actual)) return result(false, "Password salah.");
            prefs.edit().putBoolean(SESSION, true).apply();
            return result(true, "Berhasil masuk ke profil guest lokal.");
        } catch (Exception e) {
            return result(false, "Login gagal: " + safeMessage(e));
        }
    }

    synchronized void logout() {
        prefs.edit().putBoolean(SESSION, false).apply();
    }

    boolean isLoggedIn() {
        return prefs.getBoolean(SESSION, false) && !prefs.getString(USER, "").isEmpty();
    }

    String username() {
        return prefs.getString(USER, "");
    }

    boolean hasProfile() {
        return !prefs.getString(USER, "").isEmpty();
    }

    private static String normalizeUsername(String value) {
        if (value == null) return "";
        String clean = value.trim();
        return clean.matches("[A-Za-z0-9_]{3,16}") ? clean : "";
    }

    private static byte[] derive(char[] password, byte[] salt) throws Exception {
        PBEKeySpec spec = new PBEKeySpec(password, salt, ITERATIONS, 256);
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        } finally {
            spec.clearPassword();
            java.util.Arrays.fill(password, '\0');
        }
    }

    private static String toHex(byte[] bytes) {
        StringBuilder out = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) out.append(String.format(Locale.ROOT, "%02x", b & 0xff));
        return out.toString();
    }

    private static byte[] fromHex(String value) {
        if (value == null || value.length() % 2 != 0) throw new IllegalArgumentException("Credential storage is corrupt.");
        byte[] out = new byte[value.length() / 2];
        for (int i = 0; i < out.length; i++) out[i] = (byte) Integer.parseInt(value.substring(i * 2, i * 2 + 2), 16);
        return out;
    }

    private static JSONObject result(boolean ok, String message) {
        try { return new JSONObject().put("ok", ok).put("message", message); }
        catch (Exception ignored) { return new JSONObject(); }
    }

    private static String safeMessage(Exception e) {
        return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
    }
}
