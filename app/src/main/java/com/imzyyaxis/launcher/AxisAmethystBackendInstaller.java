package com.imzyyaxis.launcher;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.zip.ZipFile;

/** Installs/verifies only Amethyst's Android GLFW stub; no Amethyst launcher UI is bundled. */
final class AxisAmethystBackendInstaller {
    private static final String MANIFEST_ASSET = "runtime/axis-amethyst/backend-manifest.json";
    private static final String JAR_ASSET = "runtime/axis-amethyst/lwjgl/3.3.3/lwjgl-3.3.3-merged-modules.jar";
    private static final String[] REQUIRED_NATIVE = {
            "libpojavexec.so", "libandroidnsbypass.so", "libbytehook.so", "libexithook.so"
    };
    private static final String[] REQUIRED_GAME_NATIVE = {
            "libaxisengine.so", "libmojoexec.so", "liblinkerhook.so", "libfopenhook.so",
            "libc++_shared.so", "libglfw.so", "liblwjgl.so", "liblwjgl_opengl.so", "libopenal.so"
    };
    private static final String[] REQUIRED_APK_GAME_NATIVE = {
            "libaxisengine.so", "libmojoexec.so", "liblinkerhook.so", "libfopenhook.so",
            "libc++_shared.so", "libglfw.so", "libopenal.so"
    };

    private AxisAmethystBackendInstaller() { }

    static File installGlfwStub(Context context, String lwjglVersion) throws Exception {
        if (!"3.3.3".equals(lwjglVersion)) {
            throw new IllegalStateException("Backend Android AXIS saat ini dipatok untuk LWJGL 3.3.3; metadata instance memakai " + lwjglVersion + ". Update backend per versi diperlukan sebelum launch.");
        }
        JSONObject manifest = readManifest(context);
        if (!"AXIS_AMETHYST_ANDROID_BACKEND_V1".equals(manifest.optString("format", ""))
                || !manifest.optString("upstream", "").equals("AngelAuraMC/Amethyst-Android")
                || !manifest.optString("upstreamCommit", "").equals("7eea3d49dd1e1e0ac577e5606ab5d95f2e3f42fc")
                || !"arm64-v8a".equals(manifest.optString("abi", ""))
                || !lwjglVersion.equals(manifest.optString("lwjglVersion", ""))) {
            throw new SecurityException("Manifest backend Android Amethyst tidak cocok dengan pin AXIS.");
        }
        JSONObject jarInfo = manifest.optJSONObject("glfwStubJar");
        if (jarInfo == null || !JAR_ASSET.equals(jarInfo.optString("path", ""))) {
            throw new SecurityException("Path GLFW stub JAR tidak valid pada manifest.");
        }
        String expectedHash = jarInfo.optString("sha256", "").toLowerCase(Locale.ROOT);
        long expectedSize = jarInfo.optLong("size", -1L);
        if (!expectedHash.matches("[0-9a-f]{64}") || expectedSize < 1L || expectedSize > 64L * 1024L * 1024L) {
            throw new SecurityException("Ukuran atau SHA-256 GLFW stub JAR tidak valid.");
        }

        File root = new File(context.getFilesDir(), "axis/runtime/amethyst-lwjgl/3.3.3").getCanonicalFile();
        if (!root.isDirectory() && !root.mkdirs()) throw new IllegalStateException("Folder runtime GLFW AXIS gagal dibuat.");
        File target = new File(root, "lwjgl-3.3.3-merged-modules.jar").getCanonicalFile();
        if (!target.getParentFile().equals(root)) throw new SecurityException("Path GLFW stub keluar dari folder runtime.");
        if (!target.isFile() || target.length() != expectedSize || !expectedHash.equals(sha256(target))) {
            File temporary = new File(root, target.getName() + ".part");
            try (InputStream input = context.getAssets().open(JAR_ASSET);
                 FileOutputStream output = new FileOutputStream(temporary)) {
                byte[] buffer = new byte[64 * 1024];
                int read;
                long total = 0L;
                while ((read = input.read(buffer)) != -1) {
                    total += read;
                    if (total > expectedSize) throw new SecurityException("GLFW stub JAR melebihi ukuran manifest.");
                    output.write(buffer, 0, read);
                }
                output.getFD().sync();
                if (total != expectedSize || !expectedHash.equals(sha256(temporary))) {
                    throw new SecurityException("SHA-256 GLFW stub JAR tidak cocok dengan manifest.");
                }
            } catch (Exception error) {
                temporary.delete();
                throw error;
            }
            if (target.exists() && !target.delete()) throw new IllegalStateException("GLFW stub lama tidak dapat diganti.");
            if (!temporary.renameTo(target)) {
                temporary.delete();
                throw new IllegalStateException("GLFW stub JAR tidak dapat dipasang ke runtime AXIS.");
            }
        }
        verifyStubJar(target);
        verifyNativeLibraries(new File(context.getApplicationInfo().nativeLibraryDir));
        return target;
    }

    static void verifyNativeLibraries(File directory) throws Exception {
        if (directory == null || !directory.isDirectory()) throw new IllegalStateException("Direktori native APK tidak ditemukan.");
        for (String name : REQUIRED_NATIVE) {
            File library = new File(directory, name);
            if (!library.isFile() || library.length() < 4096L || !isArm64ElfSharedObject(library)) {
                throw new IllegalStateException("Native Amethyst bridge belum terpaket atau bukan ARM64 ELF: " + name);
            }
        }
    }

    static void verifyGameRuntimeLibraries(File directory, String renderer) throws Exception {
        verifyNativeLibraries(directory);
        if (!"mobileglues".equals(renderer) && !"gl4es".equals(renderer)) {
            throw new IllegalArgumentException("Renderer game AXIS tidak dikenal: " + renderer);
        }
        for (String name : REQUIRED_GAME_NATIVE) verifyRequiredGameLibrary(directory, name);
        verifyRequiredGameLibrary(directory, "mobileglues".equals(renderer)
                ? "libmobileglues.so" : "libng_gl4es.so");
    }

    static boolean isGameBridgePackaged(Context context) {
        if (context == null) return false;
        try {
            JSONObject manifest = readManifest(context);
            if (!"AXIS_AMETHYST_ANDROID_BACKEND_V1".equals(manifest.optString("format", ""))
                    || !"AngelAuraMC/Amethyst-Android".equals(manifest.optString("upstream", ""))
                    || !"7eea3d49dd1e1e0ac577e5606ab5d95f2e3f42fc".equals(manifest.optString("upstreamCommit", ""))
                    || !"arm64-v8a".equals(manifest.optString("abi", ""))
                    || !"3.3.3".equals(manifest.optString("lwjglVersion", ""))) return false;
            JSONObject jarInfo = manifest.optJSONObject("glfwStubJar");
            if (jarInfo == null || !JAR_ASSET.equals(jarInfo.optString("path", ""))
                    || !jarInfo.optString("sha256", "").matches("[0-9a-fA-F]{64}")
                    || jarInfo.optLong("size", -1L) < 1L) return false;
            boolean glfwClass = false;
            boolean callbackClass = false;
            try (java.util.zip.ZipInputStream zip = new java.util.zip.ZipInputStream(
                    context.getAssets().open(JAR_ASSET))) {
                java.util.zip.ZipEntry entry;
                while ((entry = zip.getNextEntry()) != null) {
                    if ("org/lwjgl/glfw/GLFW.class".equals(entry.getName())) glfwClass = true;
                    if ("org/lwjgl/glfw/CallbackBridge.class".equals(entry.getName())) callbackClass = true;
                    if (glfwClass && callbackClass) break;
                }
            }
            if (!glfwClass || !callbackClass) return false;
            File nativeDirectory = new File(context.getApplicationInfo().nativeLibraryDir);
            verifyNativeLibraries(nativeDirectory);
            for (String name : REQUIRED_APK_GAME_NATIVE) verifyRequiredGameLibrary(nativeDirectory, name);
            boolean hasRenderer = false;
            try {
                verifyRequiredGameLibrary(nativeDirectory, "libmobileglues.so");
                hasRenderer = true;
            } catch (Exception unavailable) {
                try {
                    verifyRequiredGameLibrary(nativeDirectory, "libng_gl4es.so");
                    hasRenderer = true;
                } catch (Exception ignored) { }
            }
            if (!hasRenderer) return false;
            return true;
        } catch (Exception unavailable) {
            return false;
        }
    }

    private static void verifyRequiredGameLibrary(File directory, String name) throws Exception {
        if (directory == null || !directory.isDirectory() || !name.matches("lib[A-Za-z0-9_.-]+\\.so")) {
            throw new IllegalArgumentException("Direktori atau nama library game tidak valid.");
        }
        File root = directory.getCanonicalFile();
        File library = new File(root, name).getCanonicalFile();
        if (!library.getParentFile().equals(root) || !library.isFile() || library.length() < 4096L
                || !isArm64ElfSharedObject(library)) {
            throw new IllegalStateException("Library runtime Minecraft tidak tersedia/valid untuk ARM64: " + name);
        }
    }

    private static JSONObject readManifest(Context context) throws Exception {
        try (InputStream input = context.getAssets().open(MANIFEST_ASSET)) {
            byte[] bytes = new byte[64 * 1024];
            int count = input.read(bytes);
            if (count <= 0 || count == bytes.length && input.read() != -1) throw new SecurityException("Manifest backend terlalu besar atau kosong.");
            return new JSONObject(new String(bytes, 0, count, java.nio.charset.StandardCharsets.UTF_8));
        }
    }

    private static void verifyStubJar(File jar) throws Exception {
        try (ZipFile zip = new ZipFile(jar)) {
            if (zip.getEntry("org/lwjgl/glfw/GLFW.class") == null
                    || zip.getEntry("org/lwjgl/glfw/CallbackBridge.class") == null) {
                throw new SecurityException("GLFW stub JAR tidak berisi kelas kompatibilitas yang wajib.");
            }
        }
    }

    private static boolean isArm64ElfSharedObject(File file) throws Exception {
        byte[] header = new byte[64];
        try (InputStream input = new java.io.FileInputStream(file)) {
            int total = 0;
            while (total < header.length) {
                int count = input.read(header, total, header.length - total);
                if (count < 0) break;
                total += count;
            }
            if (total != header.length || header[0] != 0x7f || header[1] != 'E' || header[2] != 'L' || header[3] != 'F'
                    || header[4] != 2 || header[5] != 1) return false;
            int type = (header[16] & 0xff) | ((header[17] & 0xff) << 8);
            int machine = (header[18] & 0xff) | ((header[19] & 0xff) << 8);
            return type == 3 && machine == 183;
        }
    }

    private static String sha256(File file) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream input = new java.io.FileInputStream(file)) {
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = input.read(buffer)) != -1) digest.update(buffer, 0, read);
        }
        StringBuilder output = new StringBuilder(64);
        for (byte value : digest.digest()) output.append(String.format(Locale.ROOT, "%02x", value & 0xff));
        return output.toString();
    }
}
