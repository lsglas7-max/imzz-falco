package com.imzyyaxis.launcher;

import android.content.ContentResolver;
import android.content.Context;
import android.net.Uri;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Imports and validates Android/Bionic ARM64 LWJGL native bundles. Mojang's
 * desktop native classifiers are deliberately never treated as Android files.
 */
final class AndroidLwjglNativeBundleManager {
    static final String MANIFEST_NAME = "axis-lwjgl-android.json";
    private static final String FORMAT = "AXIS_ANDROID_LWJGL_NATIVE_BUNDLE";
    private static final long MAX_ARCHIVE_BYTES = 512L * 1024L * 1024L;
    private static final long MAX_EXPANDED_BYTES = 768L * 1024L * 1024L;
    private static final long MAX_FILE_BYTES = 128L * 1024L * 1024L;
    private static final int MAX_ENTRIES = 10_000;
    private static final int MAX_MANIFEST_BYTES = 1024 * 1024;

    private final Context context;
    private final File bundleRoot;
    private final File childNativeRoot;

    AndroidLwjglNativeBundleManager(Context context, File rootDir, File cacheDir) {
        this.context = context.getApplicationContext();
        this.bundleRoot = new File(rootDir, "android-lwjgl-bundles");
        this.childNativeRoot = new File(cacheDir, "child-native");
        if (!bundleRoot.isDirectory()) bundleRoot.mkdirs();
        if (!childNativeRoot.isDirectory()) childNativeRoot.mkdirs();
    }

    JSONObject importBundle(Uri source) {
        try {
            ContentResolver resolver = context.getContentResolver();
            InputStream raw = resolver.openInputStream(source);
            if (raw == null) throw new IllegalArgumentException("File bundle tidak dapat dibuka.");
            return importBundleStream(raw);
        } catch (Exception exception) {
            return failure("Import native LWJGL gagal: " + safeMessage(exception));
        }
    }

    private JSONObject importBundleStream(InputStream raw) {
        File staging = new File(bundleRoot, ".import-" + UUID.randomUUID().toString().replace("-", ""));
        Set<String> extracted = new HashSet<>();
        long expanded = 0L;
        long compressed = 0L;
        int entries = 0;
        try {
            CountingInputStream counted = new CountingInputStream(raw, MAX_ARCHIVE_BYTES);
            if (!staging.mkdirs()) throw new IllegalStateException("Folder staging bundle tidak dapat dibuat.");
            try (ZipInputStream zip = new ZipInputStream(new BufferedInputStream(counted))) {
                ZipEntry entry;
                byte[] buffer = new byte[64 * 1024];
                while ((entry = zip.getNextEntry()) != null) {
                    if (++entries > MAX_ENTRIES) throw new IllegalArgumentException("Bundle memiliki terlalu banyak file.");
                    String relative = safeZipPath(entry.getName());
                    if (relative.isEmpty()) continue;
                    if (!extracted.add(relative)) throw new SecurityException("Bundle memiliki path file duplikat: " + relative);
                    File output = new File(staging, relative);
                    String rootPath = staging.getCanonicalPath() + File.separator;
                    if (!output.getCanonicalPath().startsWith(rootPath)) throw new SecurityException("Path ZIP keluar dari folder staging.");
                    if (entry.isDirectory()) {
                        if (!output.isDirectory() && !output.mkdirs()) throw new IllegalStateException("Folder bundle tidak dapat dibuat.");
                    } else {
                        File parent = output.getParentFile();
                        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) throw new IllegalStateException("Folder file bundle tidak dapat dibuat.");
                        long fileBytes = 0L;
                        try (FileOutputStream file = new FileOutputStream(output)) {
                            int count;
                            while ((count = zip.read(buffer)) != -1) {
                                fileBytes += count;
                                expanded += count;
                                if (fileBytes > MAX_FILE_BYTES || expanded > MAX_EXPANDED_BYTES) {
                                    throw new IllegalArgumentException("Bundle melewati batas ukuran ekstraksi.");
                                }
                                file.write(buffer, 0, count);
                            }
                            file.getFD().sync();
                        }
                        if (MANIFEST_NAME.equals(relative) && fileBytes > MAX_MANIFEST_BYTES) {
                            throw new IllegalArgumentException("Manifest bundle terlalu besar.");
                        }
                    }
                    zip.closeEntry();
                }
                compressed = counted.getCount();
            }
            if (compressed <= 0L || compressed > MAX_ARCHIVE_BYTES || expanded <= 0L) {
                throw new IllegalArgumentException("Arsip bundle kosong atau melewati batas ukuran.");
            }

            File manifestFile = new File(staging, MANIFEST_NAME);
            if (!manifestFile.isFile() || manifestFile.length() > MAX_MANIFEST_BYTES) {
                throw new IllegalArgumentException("Manifest " + MANIFEST_NAME + " tidak ditemukan di root ZIP.");
            }
            JSONObject manifest = new JSONObject(readText(manifestFile));
            int lwjglMajor = validateManifest(manifest);
            JSONArray libraries = manifest.getJSONArray("libraries");
            JSONArray verifiedFiles = new JSONArray();
            JSONArray verifiedPlatformLibraries = new JSONArray();
            Set<String> moduleSet = new LinkedHashSet<>();
            Set<String> libraryNames = new HashSet<>();
            Set<String> platformLibraryNames = new HashSet<>();
            for (int i = 0; i < libraries.length(); i++) {
                JSONObject library = libraries.getJSONObject(i);
                String module = cleanModule(library.optString("module", ""));
                String relative = safeBundlePath(library.optString("path", ""));
                String sha256 = library.optString("sha256", "").toLowerCase(Locale.ROOT);
                long expectedSize = library.optLong("size", -1L);
                if (module.isEmpty() || !sha256.matches("[0-9a-f]{64}") || expectedSize < 1L || expectedSize > MAX_FILE_BYTES) {
                    throw new IllegalArgumentException("Metadata library native tidak valid pada indeks " + i + ".");
                }
                if (!relative.startsWith("lib/arm64-v8a/") || !relative.endsWith(".so")) {
                    throw new SecurityException("Library harus berada di lib/arm64-v8a dan berekstensi .so: " + relative);
                }
                File libraryFile = new File(staging, relative).getCanonicalFile();
                if (!isChild(libraryFile, staging.getCanonicalFile()) || !libraryFile.isFile()) {
                    throw new IllegalArgumentException("Library bundle tidak ditemukan: " + relative);
                }
                if (libraryFile.length() != expectedSize) throw new IllegalArgumentException("Ukuran library tidak cocok: " + relative);
                if (!sha256.equals(sha256(libraryFile))) throw new SecurityException("SHA-256 library tidak cocok: " + relative);
                validateArm64SharedObject(libraryFile);
                String basename = libraryFile.getName();
                if (!libraryNames.add(basename)) throw new IllegalArgumentException("Nama .so duplikat dalam bundle: " + basename);
                if (lwjglMajor == 3) {
                    if ("openal".equals(module)) {
                        throw new IllegalArgumentException("OpenAL Soft harus disediakan APK sebagai libopenal.so, bukan module liblwjgl_openal.so.");
                    }
                    String expectedName = expectedLwjgl3FileName(module);
                    if (expectedName == null || !expectedName.equals(basename)) {
                        throw new IllegalArgumentException("File native untuk module " + module + " harus bernama " + expectedName + ", ditemukan " + basename);
                    }
                }
                moduleSet.add(module);
                verifiedFiles.put(new JSONObject()
                        .put("module", module)
                        .put("path", relative)
                        .put("fileName", basename)
                        .put("size", expectedSize)
                        .put("sha256", sha256));
            }

            JSONArray platformLibraries = manifest.optJSONArray("platformLibraries");
            if (platformLibraries != null) {
                if (platformLibraries.length() > 64) {
                    throw new IllegalArgumentException("Platform dependency terlalu banyak.");
                }
                for (int i = 0; i < platformLibraries.length(); i++) {
                    JSONObject dependency = platformLibraries.optJSONObject(i);
                    if (dependency == null) throw new IllegalArgumentException("Platform dependency tidak valid pada indeks " + i + ".");
                    String name = dependency.optString("name", "");
                    String relative = safeBundlePath(dependency.optString("path", ""));
                    String sha256 = dependency.optString("sha256", "").toLowerCase(Locale.ROOT);
                    long expectedSize = dependency.optLong("size", -1L);
                    validatePlatformLibraryName(name);
                    if (!platformLibraryNames.add(name)) {
                        throw new IllegalArgumentException("Platform dependency diduplikasi: " + name);
                    }
                    if (!relative.equals("lib/arm64-v8a/" + name)) {
                        throw new SecurityException("Platform dependency harus berada langsung di lib/arm64-v8a: " + relative);
                    }
                    if (!sha256.matches("[0-9a-f]{64}") || expectedSize < 1L || expectedSize > MAX_FILE_BYTES) {
                        throw new IllegalArgumentException("Metadata platform dependency tidak valid: " + name);
                    }
                    File dependencyFile = new File(staging, relative).getCanonicalFile();
                    if (!isChild(dependencyFile, staging.getCanonicalFile()) || !dependencyFile.isFile()) {
                        throw new IllegalArgumentException("Platform dependency tidak ditemukan: " + relative);
                    }
                    if (dependencyFile.length() != expectedSize || !sha256.equals(sha256(dependencyFile))) {
                        throw new SecurityException("Ukuran atau SHA-256 platform dependency tidak cocok: " + name);
                    }
                    validateArm64SharedObject(dependencyFile);
                    if (!libraryNames.add(name)) throw new IllegalArgumentException("Nama .so bentrok atau duplikat: " + name);
                    verifiedPlatformLibraries.put(new JSONObject()
                            .put("name", name)
                            .put("path", relative)
                            .put("fileName", name)
                            .put("size", expectedSize)
                            .put("sha256", sha256));
                }
            }
            Set<String> required = requiredModules(lwjglMajor);
            if (!moduleSet.containsAll(required)) {
                Set<String> missing = new LinkedHashSet<>(required);
                missing.removeAll(moduleSet);
                throw new IllegalArgumentException("Bundle LWJGL " + lwjglMajor + " tidak lengkap. Modul wajib tidak ada: " + missing);
            }
            JSONArray moduleArray = new JSONArray();
            for (String module : moduleSet) moduleArray.put(module);

            String version = manifest.getString("lwjglVersion");
            if ((lwjglMajor == 2) != version.startsWith("2.")) {
                throw new IllegalArgumentException("LWJGL major dan lwjglVersion di manifest tidak cocok.");
            }
            Set<String> requiredPlatform = requiredPlatformLibraries(lwjglMajor, version);
            if (!platformLibraryNames.containsAll(requiredPlatform)) {
                Set<String> missingPlatform = new LinkedHashSet<>(requiredPlatform);
                missingPlatform.removeAll(platformLibraryNames);
                throw new IllegalArgumentException("Bundle Android/Bionic LWJGL " + version
                        + " kehilangan platform dependency wajib: " + missingPlatform);
            }
            JSONArray declaredModules = manifest.optJSONArray("modules");
            if (declaredModules == null || declaredModules.length() != moduleSet.size()) {
                throw new IllegalArgumentException("Daftar modules pada manifest tidak cocok dengan file native.");
            }
            Set<String> declaredModuleSet = new LinkedHashSet<>();
            for (int i = 0; i < declaredModules.length(); i++) {
                String declared = cleanModule(declaredModules.optString(i, ""));
                if (declared.isEmpty() || !declaredModuleSet.add(declared)) {
                    throw new IllegalArgumentException("Manifest memiliki module role kosong atau duplikat.");
                }
            }
            if (!declaredModuleSet.equals(moduleSet)) {
                throw new IllegalArgumentException("Module role manifest tidak sesuai dengan file native yang disertakan.");
            }
            String id = "lwjgl" + lwjglMajor + "-" + version.replaceAll("[^A-Za-z0-9._-]", "_")
                    + "-" + UUID.randomUUID().toString().substring(0, 8);
            JSONObject installed = new JSONObject();
            installed.put("id", id);
            installed.put("format", FORMAT);
            installed.put("schemaVersion", 1);
            installed.put("platform", "android-bionic");
            installed.put("abi", "arm64-v8a");
            installed.put("lwjglMajor", lwjglMajor);
            installed.put("lwjglVersion", version);
            installed.put("minAndroidApi", manifest.getInt("minAndroidApi"));
            installed.put("modules", moduleArray);
            installed.put("libraries", verifiedFiles);
            installed.put("platformLibraries", verifiedPlatformLibraries);
            installed.put("architectureVerified", true);
            installed.put("sha256Verified", true);
            installed.put("deviceLoadVerified", false);
            installed.put("gameLaunchTested", false);
            installed.put("importedAt", System.currentTimeMillis());
            installed.put("archiveBytes", compressed);
            installed.put("expandedBytes", expanded);
            installed.put("notes", "ELF64/AArch64, ET_DYN dan SHA-256 diverifikasi. Keberhasilan dlopen, kecocokan JNI GLFW/LWJGL, Surface/EGL, dan boot Minecraft harus dibuktikan di perangkat.");
            writeText(new File(staging, "axis-installed-native-bundle.json"), installed.toString(2));
            File destination = new File(bundleRoot, id);
            if (!staging.renameTo(destination)) throw new IllegalStateException("Bundle tervalidasi tetapi gagal dipindahkan ke penyimpanan permanen.");
            return new JSONObject().put("ok", true)
                    .put("message", "Bundle Android/Bionic ARM64 berhasil diimpor dan checksum/ELF diverifikasi. Pengujian pemuatan library serta gameplay masih perlu dilakukan di perangkat.")
                    .put("bundle", installed);
        } catch (Exception exception) {
            deleteRecursively(staging);
            return failure("Import native LWJGL gagal: " + safeMessage(exception));
        }
    }

    JSONArray listBundles() {
        JSONArray result = new JSONArray();
        File[] children = bundleRoot.listFiles();
        if (children == null) return result;
        Arrays.sort(children, Comparator.comparingLong(File::lastModified).reversed());
        for (File child : children) {
            if (!child.isDirectory() || child.getName().startsWith(".import-")) continue;
            File metadata = new File(child, "axis-installed-native-bundle.json");
            if (!metadata.isFile() || metadata.length() > MAX_MANIFEST_BYTES) continue;
            try {
                JSONObject item = new JSONObject(readText(metadata));
                if (child.getName().equals(item.optString("id")) && FORMAT.equals(item.optString("format"))) {
                    item.put("filesPresent", nativeFilesPresent(child,
                            item.optJSONArray("libraries"), item.optJSONArray("platformLibraries"),
                            item.optInt("lwjglMajor", 0), item.optString("lwjglVersion", "")));
                    result.put(item);
                }
            } catch (Exception ignored) { }
        }
        return result;
    }

    File prepareChildNativeDirectory(File appNativeLibraryDir, int lwjglMajor, String lwjglVersion,
            Set<String> requiredModules) throws Exception {
        if (lwjglVersion == null || !lwjglVersion.matches("[0-9]+\\.[0-9]+(?:\\.[0-9]+)?(?:[-+][A-Za-z0-9.-]+)?")) {
            throw new IllegalArgumentException("Versi LWJGL dari metadata Minecraft tidak valid.");
        }
        if (requiredModules == null || !requiredModules.containsAll(requiredModules(lwjglMajor))) {
            throw new IllegalArgumentException("Daftar modul wajib LWJGL dari metadata Mojang tidak lengkap.");
        }
        boolean builtinBundleAssetAvailable = true;
        if (lwjglMajor == 3 && "3.3.3".equals(lwjglVersion)) {
            builtinBundleAssetAvailable = ensureBundledLwjgl333();
        }
        Set<String> requiredNativeModules = nativeBundleRequiredModules(lwjglMajor, requiredModules);
        JSONObject bundle = findCompatibleBundle(lwjglMajor, lwjglVersion, requiredNativeModules);
        if (bundle == null) {
            Set<String> missingModules = missingModulesForVersion(lwjglMajor, lwjglVersion, requiredNativeModules);
            if (lwjglMajor == 3 && "3.3.3".equals(lwjglVersion) && !builtinBundleAssetAvailable) {
                throw new IllegalStateException(
                        "APK ini tidak membawa bundle Android/Bionic LWJGL 3.3.3 ARM64 di "
                        + "assets/runtime/axis-lwjgl-android-3.3.3-arm64.zip. "
                        + "Ini masalah packaging APK, bukan kebutuhan import manual. "
                        + "Build ulang lewat GitHub Actions dengan workflow AXIS v1.36.2; "
                        + "workflow sekarang wajib memverifikasi bundle benar-benar tertanam di APK.");
            }
            if (!missingModules.isEmpty()) {
                throw new IllegalStateException("Bundle Android/Bionic ARM64 LWJGL " + lwjglVersion
                        + " ditemukan tetapi tidak lengkap untuk metadata Minecraft. Modul native yang kurang: "
                        + missingModules + ". Build APK harus membawa seluruh modul yang diminta metadata.");
            }
            Set<String> missingPlatform = requiredPlatformLibraries(lwjglMajor, lwjglVersion);
            throw new IllegalStateException("Bundle Android/Bionic ARM64 LWJGL " + lwjglVersion
                    + " tidak lengkap atau file native-nya rusak. Platform dependency wajib untuk build Amethyst/AXIS: "
                    + missingPlatform + ". APK harus menyertakan bundle bawaan yang lolos validasi SHA-256.");
        }
        String id = bundle.getString("id");
        File bundleDir = new File(bundleRoot, id).getCanonicalFile();
        File bundleLibs = new File(bundleDir, "lib/arm64-v8a").getCanonicalFile();
        if (!isChild(bundleLibs, bundleDir) || !bundleLibs.isDirectory()) {
            throw new IllegalStateException("Folder native bundle tidak valid atau hilang.");
        }
        File appLibs = appNativeLibraryDir.getCanonicalFile();
        if (!appLibs.isDirectory() || !new File(appLibs, "libaxisengine.so").isFile()) {
            throw new IllegalStateException("Native engine AXIS tidak ditemukan dalam APK.");
        }
        File output = new File(childNativeRoot, id).getCanonicalFile();
        if (!isChild(output, childNativeRoot.getCanonicalFile())) throw new SecurityException("Output native library keluar dari cache AXIS.");
        if (output.exists()) deleteRecursively(output);
        if (!output.isDirectory() && !output.mkdirs()) throw new IllegalStateException("Folder native library gabungan tidak dapat dibuat.");
        copySharedObjects(appLibs, output);
        copySharedObjects(bundleLibs, output);
        File marker = new File(output, ".axis-native-bundle-id");
        writeText(marker, id + "\nlwjglMajor=" + lwjglMajor + "\nlwjglVersion=" + lwjglVersion + "\n");
        return output;
    }

    /**
     * Installs the CI-built Android/Bionic bundle from APK assets before the Java & Files
     * screen is rendered. Returns false only when this APK was built without the generated
     * asset (for example, a local source-only debug build).
     */
    synchronized boolean ensureBundledLwjgl333() throws Exception {
        if (findCompatibleBundle(3, "3.3.3", requiredModules(3)) != null) return true;
        try (InputStream builtin = context.getAssets().open("runtime/axis-lwjgl-android-3.3.3-arm64.zip")) {
            JSONObject result = importBundleStream(builtin);
            if (!result.optBoolean("ok", false)) {
                throw new IllegalStateException(result.optString("message", "Bundle LWJGL Android bawaan gagal divalidasi."));
            }
            if (findCompatibleBundle(3, "3.3.3", requiredModules(3)) == null) {
                throw new IllegalStateException("Bundle LWJGL 3.3.3 selesai diimpor tetapi validasi file native belum lolos.");
            }
            return true;
        } catch (java.io.FileNotFoundException notPackaged) {
            // The APK build is now required to embed this asset. Returning false lets the
            // launch preflight report a packaging defect rather than silently relying on manual import.
            return false;
        }
    }

    boolean hasBundledLwjgl333Asset() {
        try (InputStream ignored = context.getAssets().open("runtime/axis-lwjgl-android-3.3.3-arm64.zip")) {
            return true;
        } catch (Exception missing) {
            return false;
        }
    }

    private Set<String> missingModulesForVersion(int major, String version, Set<String> required) throws Exception {
        Set<String> missing = new LinkedHashSet<>(required);
        JSONArray all = listBundles();
        for (int i = 0; i < all.length(); i++) {
            JSONObject item = all.optJSONObject(i);
            if (item == null || item.optInt("lwjglMajor", 0) != major
                    || !version.equals(item.optString("lwjglVersion", ""))
                    || !item.optBoolean("filesPresent", false)) continue;
            JSONArray moduleArray = item.optJSONArray("modules");
            if (moduleArray == null) continue;
            Set<String> present = new HashSet<>();
            for (int j = 0; j < moduleArray.length(); j++) {
                String module = cleanModule(moduleArray.optString(j, ""));
                if (!module.isEmpty()) present.add(module);
            }
            Set<String> candidateMissing = new LinkedHashSet<>(required);
            candidateMissing.removeAll(present);
            if (candidateMissing.size() < missing.size()) missing = candidateMissing;
        }
        return missing;
    }

    private JSONObject findCompatibleBundle(int major, String version, Set<String> required) throws Exception {
        JSONArray all = listBundles();
        for (int i = 0; i < all.length(); i++) {
            JSONObject item = all.optJSONObject(i);
            if (item == null || item.optInt("lwjglMajor", 0) != major
                    || !version.equals(item.optString("lwjglVersion", ""))
                    || !item.optBoolean("filesPresent", false)) continue;
            Set<String> bundledModules = new HashSet<>();
            JSONArray moduleArray = item.optJSONArray("modules");
            if (moduleArray != null) {
                for (int moduleIndex = 0; moduleIndex < moduleArray.length(); moduleIndex++) {
                    String module = cleanModule(moduleArray.optString(moduleIndex, ""));
                    if (!module.isEmpty()) bundledModules.add(module);
                }
            }
            if (!bundledModules.containsAll(required)) continue;
            File root = new File(bundleRoot, item.optString("id", ""));
            if (nativeFilesPresent(root, item.optJSONArray("libraries"), item.optJSONArray("platformLibraries"),
                    major, version)) return item;
        }
        return null;
    }

    private boolean nativeFilesPresent(File bundleDir, JSONArray files, JSONArray platformFiles,
            int major, String version) {
        if (files == null || files.length() == 0) return false;
        if (!verifyFileEntries(bundleDir, files, false)) return false;
        if (platformFiles != null && !verifyFileEntries(bundleDir, platformFiles, true)) return false;
        Set<String> requiredPlatform = requiredPlatformLibraries(major, version);
        if (requiredPlatform.isEmpty()) return true;
        if (platformFiles == null) return false;
        Set<String> present = new HashSet<>();
        for (int index = 0; index < platformFiles.length(); index++) {
            JSONObject item = platformFiles.optJSONObject(index);
            if (item != null) present.add(item.optString("name", ""));
        }
        return present.containsAll(requiredPlatform);
    }

    private boolean verifyFileEntries(File bundleDir, JSONArray files, boolean platformFiles) {
        for (int i = 0; i < files.length(); i++) {
            JSONObject item = files.optJSONObject(i);
            if (item == null) return false;
            String relative;
            try {
                relative = safeBundlePath(item.optString("path", ""));
                if (platformFiles) {
                    String name = item.optString("name", "");
                    validatePlatformLibraryName(name);
                    if (!relative.equals("lib/arm64-v8a/" + name)) return false;
                }
            } catch (Exception invalid) { return false; }
            File file = new File(bundleDir, relative);
            if (!file.isFile() || file.length() != item.optLong("size", -1L)) return false;
            try {
                if (!item.optString("sha256", "").equals(sha256(file))) return false;
            } catch (Exception invalid) { return false; }
        }
        return true;
    }

    private void copySharedObjects(File source, File destination) throws Exception {
        File[] files = source.listFiles();
        if (files == null) throw new IllegalStateException("Folder native library tidak dapat dibaca: " + source.getName());
        for (File input : files) {
            if (!input.isFile() || !input.getName().endsWith(".so")) continue;
            File output = new File(destination, input.getName());
            if (output.isFile()) {
                if (!sha256(output).equals(sha256(input))) {
                    throw new IllegalStateException("Dua paket menyediakan nama library berbeda: " + input.getName());
                }
                continue;
            }
            Files.copy(input.toPath(), output.toPath(), StandardCopyOption.COPY_ATTRIBUTES);
            if (!output.setReadable(true, false) || !output.setExecutable(true, false)) {
                throw new IllegalStateException("Izin baca/eksekusi library tidak dapat disiapkan: " + output.getName());
            }
        }
    }

    private static int validateManifest(JSONObject manifest) throws Exception {
        if (!FORMAT.equals(manifest.optString("format", ""))) throw new IllegalArgumentException("Format manifest bundle bukan AXIS Android LWJGL.");
        if (manifest.optInt("schemaVersion", -1) != 1) throw new IllegalArgumentException("Versi schema bundle tidak didukung.");
        if (!"android-bionic".equals(manifest.optString("platform", ""))) throw new IllegalArgumentException("Native bundle harus dibangun untuk Android/Bionic.");
        if (!"arm64-v8a".equals(manifest.optString("abi", ""))) throw new IllegalArgumentException("Native bundle harus ARM64 arm64-v8a.");
        int minApi = manifest.optInt("minAndroidApi", -1);
        if (minApi < 26 || minApi > Build.VERSION.SDK_INT) throw new IllegalArgumentException("minAndroidApi bundle tidak cocok dengan perangkat (API " + Build.VERSION.SDK_INT + ").");
        int major = manifest.optInt("lwjglMajor", -1);
        if (major != 2 && major != 3) throw new IllegalArgumentException("lwjglMajor hanya boleh 2 atau 3.");
        String version = manifest.optString("lwjglVersion", "");
        if (!version.matches("[0-9]+\\.[0-9]+(?:\\.[0-9]+)?(?:[-+][A-Za-z0-9.-]+)?")
                || ((major == 2) != version.startsWith("2."))) {
            throw new IllegalArgumentException("Versi LWJGL atau major version manifest tidak valid.");
        }
        JSONArray libraries = manifest.optJSONArray("libraries");
        if (libraries == null || libraries.length() < requiredModules(major).size() || libraries.length() > 64) {
            throw new IllegalArgumentException("Daftar native libraries kosong atau terlalu besar.");
        }
        JSONArray platformLibraries = manifest.optJSONArray("platformLibraries");
        if (platformLibraries != null && platformLibraries.length() > 64) {
            throw new IllegalArgumentException("Daftar platform dependency terlalu besar.");
        }
        return major;
    }

    private static void validatePlatformLibraryName(String name) {
        if (name == null || !name.matches("lib[A-Za-z0-9_.+-]{1,88}\\.so")) {
            throw new IllegalArgumentException("Nama platform dependency tidak valid: " + name);
        }
        switch (name) {
            case "libc.so": case "libm.so": case "libdl.so": case "liblog.so":
            case "libandroid.so": case "libEGL.so": case "libGLESv1_CM.so":
            case "libGLESv2.so": case "libvulkan.so":
                throw new SecurityException("Platform dependency tidak boleh menimpa Android system library: " + name);
            default: break;
        }
    }

    private static Set<String> requiredPlatformLibraries(int major, String version) {
        if (major == 3 && "3.3.3".equals(version)) {
            return new LinkedHashSet<>(Arrays.asList("libfreetype.so", "libshaderc.so"));
        }
        return new LinkedHashSet<>();
    }

    private static String expectedLwjgl3FileName(String module) {
        switch (module) {
            case "core": return "liblwjgl.so";
            default:
                return module.matches("[a-z0-9_-]{1,32}") ? "liblwjgl_" + module + ".so" : null;
        }
    }

    private static Set<String> requiredModules(int major) {
        if (major == 3) return new LinkedHashSet<>(Arrays.asList("core", "opengl"));
        return new LinkedHashSet<>(Arrays.asList("core", "lwjgl2-gl", "lwjgl2-input"));
    }

    static Set<String> nativeBundleRequiredModules(int major, Set<String> metadataModules) {
        Set<String> result = new LinkedHashSet<>(metadataModules);
        if (major == 3) {
            // These are not native modules supplied by the pinned Android LWJGL build:
            // OpenAL Soft is APK-owned libopenal.so, Android GLFW is supplied by the
            // Amethyst/AXIS bridge, and jemalloc is disabled upstream in favor of the
            // system allocator (see -Dorg.lwjgl.system.allocator=system at launch).
            result.remove("openal");
            result.remove("glfw");
            result.remove("jemalloc");
        }
        return result;
    }

    private static String cleanModule(String value) {
        String module = value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
        return module.matches("[a-z0-9_-]{1,32}") ? module : "";
    }

    private static void validateArm64SharedObject(File file) throws Exception {
        byte[] header = new byte[64];
        try (InputStream input = new FileInputStream(file)) {
            int offset = 0;
            while (offset < header.length) {
                int count = input.read(header, offset, header.length - offset);
                if (count < 0) throw new IllegalArgumentException("ELF header terpotong: " + file.getName());
                offset += count;
            }
        }
        if (header[0] != 0x7f || header[1] != 'E' || header[2] != 'L' || header[3] != 'F'
                || header[4] != 2 || header[5] != 1) {
            throw new IllegalArgumentException("Library bukan ELF64 little-endian: " + file.getName());
        }
        int type = (header[16] & 0xff) | ((header[17] & 0xff) << 8);
        int machine = (header[18] & 0xff) | ((header[19] & 0xff) << 8);
        if (type != 3 || machine != 183) {
            throw new IllegalArgumentException("Library harus ELF ET_DYN AArch64 (ARM64): " + file.getName());
        }
    }

    private static String safeZipPath(String raw) {
        if (raw == null || raw.trim().isEmpty()) return "";
        String value = raw.replace('\\', '/');
        if (value.startsWith("/") || value.matches("^[A-Za-z]:.*")) throw new SecurityException("ZIP memuat absolute path.");
        List<String> parts = new ArrayList<>();
        for (String part : value.split("/")) {
            if (part.isEmpty() || part.equals(".")) continue;
            if (part.equals("..") || part.indexOf('\0') >= 0) throw new SecurityException("ZIP memuat path traversal.");
            parts.add(part);
        }
        return String.join(File.separator, parts);
    }

    private static String safeBundlePath(String raw) {
        String value = safeZipPath(raw);
        if (value.isEmpty() || value.indexOf(File.separatorChar) < 0) throw new SecurityException("Library path bundle tidak valid.");
        return value;
    }

    private static boolean isChild(File child, File parent) throws Exception {
        String root = parent.getCanonicalPath();
        String path = child.getCanonicalPath();
        return path.startsWith(root + File.separator);
    }

    private static String sha256(File file) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream input = new BufferedInputStream(new FileInputStream(file))) {
            byte[] buffer = new byte[64 * 1024];
            int count;
            while ((count = input.read(buffer)) != -1) digest.update(buffer, 0, count);
        }
        StringBuilder value = new StringBuilder();
        for (byte b : digest.digest()) value.append(String.format(Locale.ROOT, "%02x", b & 0xff));
        return value.toString();
    }

    private static String readText(File file) throws Exception {
        if (file.length() > MAX_MANIFEST_BYTES) throw new IllegalArgumentException("File metadata terlalu besar.");
        try (InputStream input = new FileInputStream(file)) {
            byte[] bytes = new byte[(int) file.length()];
            int offset = 0;
            while (offset < bytes.length) {
                int count = input.read(bytes, offset, bytes.length - offset);
                if (count < 0) break;
                offset += count;
            }
            return new String(bytes, 0, offset, StandardCharsets.UTF_8);
        }
    }

    private static void writeText(File file, String content) throws Exception {
        File parent = file.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) throw new IllegalStateException("Folder metadata tidak dapat dibuat.");
        File temporary = new File(parent, file.getName() + ".tmp");
        try (FileOutputStream output = new FileOutputStream(temporary)) {
            output.write(content.getBytes(StandardCharsets.UTF_8));
            output.getFD().sync();
        }
        try {
            Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (Exception unsupported) {
            Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static void deleteRecursively(File file) {
        if (file == null || !file.exists()) return;
        File[] children = file.listFiles();
        if (children != null) for (File child : children) deleteRecursively(child);
        file.delete();
    }

    private static JSONObject failure(String message) {
        try { return new JSONObject().put("ok", false).put("message", message); }
        catch (JSONException ignored) { return new JSONObject(); }
    }

    private static String safeMessage(Exception exception) {
        return exception.getMessage() == null ? exception.getClass().getSimpleName() : exception.getMessage();
    }

    private static final class CountingInputStream extends java.io.FilterInputStream {
        private final long maximum;
        private long count;
        CountingInputStream(InputStream input, long maximum) { super(input); this.maximum = maximum; }
        long getCount() { return count; }
        @Override public int read() throws java.io.IOException {
            int value = super.read();
            if (value >= 0 && ++count > maximum) throw new java.io.IOException("Compressed native bundle exceeds its size limit.");
            return value;
        }
        @Override public int read(byte[] bytes, int offset, int length) throws java.io.IOException {
            int result = super.read(bytes, offset, length);
            if (result > 0) {
                count += result;
                if (count > maximum) throw new java.io.IOException("Compressed native bundle exceeds its size limit.");
            }
            return result;
        }
    }
}
