package com.imzyyaxis.launcher;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Resolves the Java major version declared by Mojang metadata for a Minecraft version. */
final class MinecraftRuntimeProfile {
    private static final Pattern NUMERIC_VERSION = Pattern.compile("^(\\d+)\\.(\\d+)(?:\\.(\\d+))?.*$");
    private static final Pattern SNAPSHOT_VERSION = Pattern.compile("^(\\d{2})w\\d{2}[a-z].*$", Pattern.CASE_INSENSITIVE);

    private MinecraftRuntimeProfile() { }

    static int requiredJavaMajor(String minecraftVersion, JSONObject versionMetadata) {
        JSONObject javaVersion = versionMetadata == null ? null : versionMetadata.optJSONObject("javaVersion");
        int declared = javaVersion == null ? 0 : javaVersion.optInt("majorVersion", 0);
        if (declared >= 8 && declared <= 99) return declared;
        return fallbackJavaMajor(minecraftVersion);
    }

    static int fallbackJavaMajor(String minecraftVersion) {
        if (minecraftVersion == null) return 8;
        String normalized = minecraftVersion.trim();
        Matcher snapshot = SNAPSHOT_VERSION.matcher(normalized);
        if (snapshot.matches()) {
            int year = parseInt(snapshot.group(1), 0);
            if (year == 26) return 25;
            if (year > 26) return 0; // Future snapshots must declare their Java requirement in Mojang metadata.
            if (year == 24 || year == 25) return 21;
            if (year == 22 || year == 23) return 17;
            if (year == 21) return 0; // 2021 snapshots crossed the Java 16/17 boundary; use Mojang metadata.
            return 8;
        }
        Matcher matcher = NUMERIC_VERSION.matcher(normalized);
        if (!matcher.matches()) return 8; // Legacy alpha/beta identifiers use Java 8-era compatibility.
        int first = parseInt(matcher.group(1), 1);
        int second = parseInt(matcher.group(2), 0);
        int patch = parseInt(matcher.group(3), 0);
        if (first == 26) return 25;
        if (first > 26) return 0; // Never guess the Java requirement of a future release.
        if (first != 1) return 0;
        if (second == 21) return 21;
        if (second == 20) return patch >= 5 ? 21 : 17;
        if (second >= 18) return 17;
        if (second == 17) return 16;
        if (second >= 0 && second < 17) return 8;
        return 0;
    }

    static int parseRuntimeMajor(String version) {
        if (version == null) return 0;
        String value = version.trim();
        if (value.isEmpty()) return 0;
        if (value.startsWith("1.")) {
            int end = value.indexOf('.', 2);
            String legacy = end >= 0 ? value.substring(2, end) : value.substring(2);
            return parseInt(legacy, 0);
        }
        Matcher matcher = Pattern.compile("^(\\d+)(?:[.+_-].*)?$").matcher(value);
        return matcher.matches() ? parseInt(matcher.group(1), 0) : 0;
    }

    static JSONObject findExactRuntime(JSONArray runtimes, int requiredMajor) {
        if (runtimes == null || requiredMajor < 8) return null;
        for (int index = 0; index < runtimes.length(); index++) {
            JSONObject runtime = runtimes.optJSONObject(index);
            if (runtime == null) continue;
            int major = runtime.optInt("javaMajor", 0);
            if (major == 0) major = parseRuntimeMajor(runtime.optString("version", ""));
            if (major == requiredMajor) return runtime;
        }
        return null;
    }

    static JSONObject findExactBionicRuntime(JSONArray runtimes, int requiredMajor, boolean requireExecutionVerified) {
        if (runtimes == null || requiredMajor < 8) return null;
        for (int index = 0; index < runtimes.length(); index++) {
            JSONObject runtime = runtimes.optJSONObject(index);
            if (runtime == null || !runtime.optBoolean("bionicCompatible", false)) continue;
            if (!"/system/bin/linker64".equals(runtime.optString("bionicInterpreter", ""))) continue;
            if (requireExecutionVerified && !runtime.optBoolean("executionVerified", false)) continue;
            int major = runtime.optInt("javaMajor", 0);
            if (major == 0) major = parseRuntimeMajor(runtime.optString("version", ""));
            if (major == requiredMajor) return runtime;
        }
        return null;
    }

    private static int parseInt(String text, int fallback) {
        try { return Integer.parseInt(text); }
        catch (Exception ignored) { return fallback; }
    }
}
