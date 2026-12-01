package com.imzyyaxis.launcher;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Verifies and stages the selectively imported Amethyst/Pojav Android LWJGL
 * compatibility JAR. Only the LWJGL 3 GLFW/EGL compatibility layer is used;
 * AXIS continues to own UI, instances, JVM launch, renderer selection and input UI.
 */
final class AxisAndroidGameBridgeAssets {
    private static final String MANIFEST_ASSET = "runtime/axis-game-bridge/manifest.json";
    private static final String FORMAT = "AXIS_ANDROID_LWJGL_GLFW_BRIDGE";
    private static final long MAX_JAR_BYTES = 80L * 1024L * 1024L;

    private AxisAndroidGameBridgeAssets() { }

    static File prepare(Context context, int lwjglMajor, String lwjglVersion,
            File childNativeDir, File runtimeNativeDir) throws Exception {
        if (context == null || childNativeDir == null || runtimeNativeDir == null) {
            throw new IllegalArgumentException("AXIS Android game bridge inputs are incomplete.");
        }
        if (lwjglMajor != 3) {
            throw new IllegalStateException("AXIS Android GLFW bridge currently supports LWJGL 3 only; LWJGL 2 requires a separate legacy input/window ABI.");
        }
        if (lwjglVersion == null || !lwjglVersion.matches("3\\.[0-9]+\\.[0-9]+")) {
            throw new IllegalArgumentException("Minecraft metadata has an invalid LWJGL 3 version.");
        }
        File childNative = childNativeDir.getCanonicalFile();
        if (!childNative.isDirectory()) throw new IllegalStateException("Minecraft child native directory is missing.");
        requireNative(childNative, "libpojavexec.so");
        requireNative(childNative, "libopenal.so");
        if (!new File(childNative, "libmobileglues.so").isFile()
                && !new File(childNative, "libGL.so").isFile()) {
            throw new IllegalStateException("AXIS has no packaged MobileGlues or GL4ES renderer library.");
        }

        JSONObject manifest;
        try (InputStream input = context.getAssets().open(MANIFEST_ASSET)) {
            byte[] bytes = readBounded(input, 1024 * 1024);
            manifest = new JSONObject(new String(bytes, java.nio.charset.StandardCharsets.UTF_8));
        }
        String upstreamCommit = manifest.optString("upstreamCommit", "");
        if (!FORMAT.equals(manifest.optString("format", "")) || manifest.optInt("schemaVersion", -1) != 1
                || !"arm64-v8a".equals(manifest.optString("abi", ""))
                || !"AngelAuraMC/Amethyst-Android".equals(manifest.optString("upstream", ""))
                || !upstreamCommit.matches("[0-9a-f]{40}")
                || !"LGPL-3.0".equals(manifest.optString("upstreamLicense", ""))) {
            throw new IllegalStateException("AXIS Android game bridge manifest/provenance is incompatible.");
        }
        JSONArray nativeLibraries = manifest.optJSONArray("nativeLibraries");
        if (nativeLibraries == null || nativeLibraries.length() == 0 || nativeLibraries.length() > 32) {
            throw new IllegalStateException("AXIS Android game bridge native dependency manifest is empty or invalid.");
        }
        JSONObject nativeHashes = manifest.optJSONObject("nativeSha256");
        if (nativeHashes == null || nativeHashes.length() != nativeLibraries.length()) {
            throw new SecurityException("AXIS Android game bridge native SHA-256 map is incomplete.");
        }
        boolean hasPojavExec = false;
        for (int i = 0; i < nativeLibraries.length(); i++) {
            String name = nativeLibraries.optString(i, "");
            if (!name.matches("lib[A-Za-z0-9_.+-]+\\.so")) throw new SecurityException("Invalid native bridge dependency name.");
            File library = requireNative(childNative, name);
            String expectedNativeSha = nativeHashes.optString(name, "").toLowerCase(Locale.ROOT);
            if (!expectedNativeSha.matches("[0-9a-f]{64}") || !expectedNativeSha.equals(sha256(library))) {
                throw new SecurityException("AXIS Android native bridge SHA-256 verification failed: " + name);
            }
            if ("libpojavexec.so".equals(name)) hasPojavExec = true;
        }
        if (!hasPojavExec) throw new IllegalStateException("The native dependency manifest does not include libpojavexec.so.");

        JSONObject jars = manifest.optJSONObject("jars");
        JSONObject selected = jars == null ? null : jars.optJSONObject(lwjglVersion);
        if (selected == null) {
            throw new IllegalStateException("No Android GLFW compatibility JAR is packaged for LWJGL " + lwjglVersion + ".");
        }
        String assetPath = selected.optString("asset", "");
        String expectedSha = selected.optString("sha256", "").toLowerCase(Locale.ROOT);
        long expectedSize = selected.optLong("size", -1L);
        if (!assetPath.startsWith("runtime/axis-game-bridge/") || assetPath.contains("..")
                || !assetPath.endsWith(".jar") || !expectedSha.matches("[0-9a-f]{64}")
                || expectedSize < 1L || expectedSize > MAX_JAR_BYTES) {
            throw new SecurityException("LWJGL Android bridge JAR metadata is invalid.");
        }

        if (!runtimeNativeDir.isDirectory() && !runtimeNativeDir.mkdirs()) {
            throw new IllegalStateException("AXIS runtime bridge directory cannot be created.");
        }
        File destination = new File(runtimeNativeDir, "axis-lwjgl-" + lwjglVersion + "-android-glfw.jar").getCanonicalFile();
        if (!destination.getParentFile().equals(runtimeNativeDir.getCanonicalFile())) {
            throw new SecurityException("LWJGL bridge JAR output path escaped the runtime directory.");
        }
        File temporary = new File(destination.getParentFile(), destination.getName() + ".part");
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        long copied = 0L;
        try (InputStream input = context.getAssets().open(assetPath);
             FileOutputStream output = new FileOutputStream(temporary)) {
            byte[] buffer = new byte[64 * 1024];
            int count;
            while ((count = input.read(buffer)) != -1) {
                copied += count;
                if (copied > MAX_JAR_BYTES || copied > expectedSize) throw new IllegalStateException("LWJGL bridge JAR exceeds its manifest size.");
                digest.update(buffer, 0, count);
                output.write(buffer, 0, count);
            }
            output.getFD().sync();
        } catch (Throwable failure) {
            temporary.delete();
            throw failure;
        }
        String actualSha = hex(digest.digest());
        if (copied != expectedSize || !expectedSha.equals(actualSha)) {
            temporary.delete();
            throw new SecurityException("LWJGL Android bridge JAR SHA-256/size verification failed.");
        }
        if (destination.exists() && !destination.delete()) {
            temporary.delete();
            throw new IllegalStateException("Previous Android GLFW bridge JAR cannot be replaced.");
        }
        if (!temporary.renameTo(destination)) {
            temporary.delete();
            throw new IllegalStateException("Android GLFW bridge JAR could not be committed.");
        }
        verifyJar(destination);
        return destination;
    }

    private static void verifyJar(File jar) throws Exception {
        try (ZipFile zip = new ZipFile(jar)) {
            requireEntry(zip, "org/lwjgl/glfw/GLFW.class");
            requireEntry(zip, "org/lwjgl/glfw/CallbackBridge.class");
            requireEntry(zip, "org/lwjgl/opengl/GL.class");
            if (zip.getEntry("org/lwjgl/system/MemoryUtil.class") != null) {
                throw new SecurityException("Android bridge JAR unexpectedly contains LWJGL core; AXIS must keep the version-matched core module.");
            }
        }
    }

    private static void requireEntry(ZipFile zip, String name) throws Exception {
        ZipEntry entry = zip.getEntry(name);
        if (entry == null || entry.isDirectory()) throw new IllegalStateException("Patched LWJGL JAR is missing " + name + ".");
    }

    private static File requireNative(File directory, String name) {
        File library = new File(directory, name);
        if (!library.isFile() || library.length() < 1024L || !library.canRead()) {
            throw new IllegalStateException("Required Android native game library is missing: " + name);
        }
        return library;
    }

    private static String sha256(File file) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream input = new java.io.FileInputStream(file)) {
            byte[] buffer = new byte[64 * 1024];
            int count;
            while ((count = input.read(buffer)) != -1) digest.update(buffer, 0, count);
        }
        return hex(digest.digest());
    }

    private static byte[] readBounded(InputStream input, int limit) throws Exception {
        java.io.ByteArrayOutputStream output = new java.io.ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int count;
        while ((count = input.read(buffer)) != -1) {
            if (output.size() + count > limit) throw new IllegalArgumentException("AXIS game bridge manifest is too large.");
            output.write(buffer, 0, count);
        }
        return output.toByteArray();
    }

    private static String hex(byte[] bytes) {
        StringBuilder result = new StringBuilder(bytes.length * 2);
        for (byte value : bytes) result.append(String.format(Locale.ROOT, "%02x", value & 0xff));
        return result.toString();
    }
}
