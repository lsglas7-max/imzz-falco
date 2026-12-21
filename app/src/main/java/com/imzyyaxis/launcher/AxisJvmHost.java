package com.imzyyaxis.launcher;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.Set;

/**
 * Owns the Android-side child-JVM launch boundary. ART remains in the launcher
 * process; the independent Bionic JVM is started as a child through linker64.
 */
final class AxisJvmHost {
    private static final String ANDROID_LINKER64 = "/system/bin/linker64";
    private static final int MAX_LOG_BYTES = 256 * 1024;
    private static final long FORCE_STOP_DELAY_MS = 5000L;
    private static final ScheduledExecutorService STOP_ESCALATOR = Executors.newSingleThreadScheduledExecutor(task -> {
        Thread thread = new Thread(task, "axis-child-stop-escalator");
        thread.setDaemon(true);
        return thread;
    });
    private static final ConcurrentMap<Integer, String> OWNED_CHILDREN = new ConcurrentHashMap<>();
    private static final Set<String> FORCE_STOPS_SCHEDULED = ConcurrentHashMap.newKeySet();
    private ChildSession activeSession;

    static final class ChildSession {
        final int processId;
        final String sessionId;
        final String inputSocketPath;
        private boolean waiting;
        private boolean completed;
        private int exitCode;

        private ChildSession(int processId, String sessionId, String inputSocketPath) {
            this.processId = processId;
            this.sessionId = sessionId;
            this.inputSocketPath = inputSocketPath;
        }
    }

    JSONObject probeRuntime(File runtimeRoot, File nativeLibraryDir, File workDir, File logFile) {
        try {
            if (runtimeRoot == null || nativeLibraryDir == null || workDir == null || logFile == null) {
                return failure("jvm_probe_paths_missing", "Folder runtime, native library, kerja dan log wajib tersedia.");
            }
            File root = runtimeRoot.getCanonicalFile();
            File javaBinary = new File(root, "bin/java").getCanonicalFile();
            if (!javaBinary.isFile() || !javaBinary.getPath().startsWith(root.getPath() + File.separator)) {
                return failure("runtime_java_missing", "bin/java tidak ditemukan di root runtime.");
            }
            if (!javaBinary.canRead() || (!javaBinary.canExecute() && !javaBinary.setExecutable(true, false))
                    || !javaBinary.canExecute()) {
                return failure("runtime_java_not_executable", "bin/java tidak dapat disiapkan untuk dijalankan oleh Android linker.");
            }
            File linker = new File(ANDROID_LINKER64);
            if (!linker.isFile() || !linker.canRead() || !linker.canExecute()) {
                return failure("android_linker_missing", "Android /system/bin/linker64 tidak tersedia atau tidak dapat dieksekusi di perangkat ini.");
            }
            if (!nativeLibraryDir.isDirectory()) {
                return failure("native_library_dir_missing", "Folder nativeLibraryDir aplikasi tidak ditemukan.");
            }
            File engineLibrary = new File(nativeLibraryDir, "libaxisengine.so");
            if (!engineLibrary.isFile() || !engineLibrary.canRead()) {
                return failure("native_engine_library_missing", "libaxisengine.so tidak ditemukan di folder nativeLibraryDir aplikasi.");
            }
            if (!workDir.isDirectory() && !workDir.mkdirs()) {
                return failure("runtime_workdir_failed", "Folder kerja JVM tidak dapat dibuat.");
            }
            File logParent = logFile.getParentFile();
            if (logParent != null && !logParent.isDirectory() && !logParent.mkdirs()) {
                return failure("runtime_logdir_failed", "Folder log JVM tidak dapat dibuat.");
            }
            if (logFile.exists() && !logFile.delete()) {
                return failure("runtime_log_reset_failed", "Log JVM lama tidak dapat dibersihkan.");
            }

            int pid = AxisNativeEngine.spawnJvmProcess(ANDROID_LINKER64, javaBinary.getAbsolutePath(),
                    root.getAbsolutePath(), workDir.getAbsolutePath(), nativeLibraryDir.getAbsolutePath(),
                    logFile.getAbsolutePath(), "", new String[]{"-version"});
            if (pid <= 0) {
                return failure("jvm_spawn_failed", "Native JVM host gagal membuat proses. Kode: " + pid);
            }
            int exitCode = AxisNativeEngine.waitJvmProcess(pid);
            String output = readBounded(logFile);
            boolean verified = exitCode == 0 && (output.contains("version") || output.contains("openjdk"));
            JSONObject result = new JSONObject();
            result.put("ok", verified);
            result.put("runtimeExecutionVerified", verified);
            result.put("processId", pid);
            result.put("exitCode", exitCode);
            result.put("output", output);
            result.put("executionMode", "ANDROID_LINKER64_CHILD_PROCESS");
            result.put("message", verified
                    ? "JVM Android/Bionic berhasil berjalan sebagai proses anak dan mengembalikan versi Java."
                    : "Proses JVM berhenti atau tidak menghasilkan banner versi. Periksa log runtime.");
            return result;
        } catch (Exception exception) {
            return failure("jvm_probe_exception", exception.getClass().getSimpleName() + ": " + exception.getMessage());
        }
    }

    /**
     * Starts a Java main class in the independent Bionic child VM. The bridge JAR
     * is prepended to the supplied Minecraft classpath, and the native input IPC
     * endpoint is prepared before the child is spawned.
     *
     * This does not build Mojang's version classpath or implement the Android
     * GLFW backend; callers must provide a complete, already-resolved launch spec.
     */
    synchronized ChildSession launchMainClass(File runtimeRoot, File jvmLibrary,
            File nativeLibraryDir, File workingDirectory, File logFile,
            File bridgeJar, File ipcDirectory, String gameClasspath,
            String mainClass, String[] jvmOptions, String[] gameArguments) throws Exception {
        if (activeSession != null && !activeSession.completed) {
            throw new IllegalStateException("A child JVM process is already active.");
        }
        if (runtimeRoot == null || jvmLibrary == null || nativeLibraryDir == null
                || workingDirectory == null || logFile == null || bridgeJar == null
                || ipcDirectory == null) {
            throw new IllegalArgumentException("Runtime, native library, working, log, bridge and IPC paths are required.");
        }
        File root = runtimeRoot.getCanonicalFile();
        File javaBinary = new File(root, "bin/java").getCanonicalFile();
        File jvmFile = jvmLibrary.getCanonicalFile();
        if (!javaBinary.isFile() || !javaBinary.getPath().startsWith(root.getPath() + File.separator)) {
            throw new IllegalArgumentException("Runtime bin/java is missing or escapes its runtime root.");
        }
        if (!jvmFile.isFile() || !jvmFile.getPath().startsWith(root.getPath() + File.separator)) {
            throw new IllegalArgumentException("Runtime libjvm.so is missing or escapes its runtime root.");
        }
        if (!javaBinary.canRead() || (!javaBinary.canExecute() && !javaBinary.setExecutable(true, false))
                || !javaBinary.canExecute()) {
            throw new IllegalArgumentException("Runtime bin/java is not executable through linker64.");
        }
        File linker = new File(ANDROID_LINKER64);
        if (!linker.isFile() || !linker.canRead() || !linker.canExecute()) {
            throw new IllegalStateException("Android /system/bin/linker64 is unavailable.");
        }
        if (!nativeLibraryDir.isDirectory() || !new File(nativeLibraryDir, "libaxisengine.so").isFile()) {
            throw new IllegalStateException("AXIS native engine is missing from nativeLibraryDir.");
        }
        if (!bridgeJar.isFile() || !bridgeJar.canRead()) {
            throw new IllegalArgumentException("The AXIS runtime bridge JAR has not been extracted from APK assets.");
        }
        validateProcessArgument(gameClasspath, "Minecraft classpath");
        if (gameClasspath.trim().isEmpty()) {
            throw new IllegalArgumentException("Minecraft classpath is empty.");
        }
        if (mainClass == null || !mainClass.matches("[A-Za-z_$][A-Za-z0-9_$]*(\\.[A-Za-z_$][A-Za-z0-9_$]*)*")) {
            throw new IllegalArgumentException("Minecraft main class name is invalid.");
        }
        if (!workingDirectory.isDirectory() && !workingDirectory.mkdirs()) {
            throw new IllegalStateException("Game working directory cannot be created.");
        }
        if (!ipcDirectory.isDirectory() && !ipcDirectory.mkdirs()) {
            throw new IllegalStateException("Game IPC directory cannot be created.");
        }
        File logParent = logFile.getParentFile();
        if (logParent != null && !logParent.isDirectory() && !logParent.mkdirs()) {
            throw new IllegalStateException("Game log directory cannot be created.");
        }
        if (logFile.exists() && !logFile.delete()) {
            throw new IllegalStateException("Previous game log cannot be cleared.");
        }

        JSONObject javaElf = AxisNativeEngine.inspectElf(javaBinary.getAbsolutePath(), false);
        JSONObject jvmElf = AxisNativeEngine.inspectElf(jvmFile.getAbsolutePath(), true);
        if (!javaElf.optBoolean("ok", false)
                || !ANDROID_LINKER64.equals(javaElf.optString("interpreter", ""))) {
            throw new IllegalArgumentException("Runtime bin/java is not a Bionic ARM64 executable.");
        }
        if (!jvmElf.optBoolean("ok", false) || !jvmElf.optBoolean("jniCreateJavaVmExport", false)) {
            throw new IllegalArgumentException("Runtime libjvm.so does not export JNI_CreateJavaVM or is invalid.");
        }

        String id = UUID.randomUUID().toString().replace("-", "");
        File socketFile = new File(ipcDirectory, "axis-" + id.substring(0, 12) + ".sock");
        String socketPath = socketFile.getAbsolutePath();
        if (socketPath.getBytes(StandardCharsets.UTF_8).length >= 100) {
            throw new IllegalArgumentException("Game input socket path is too long for Android Unix sockets.");
        }
        String[] command = buildJavaArguments(bridgeJar, nativeLibraryDir, gameClasspath,
                mainClass, jvmOptions, gameArguments);

        if (!AxisNativeEngine.attachGameHost(id)) {
            throw new IllegalStateException("Native input router could not attach the game session.");
        }
        if (!AxisNativeEngine.startGameInputIpc(socketPath)) {
            AxisNativeEngine.detachGameHost();
            throw new IllegalStateException("Native child-JVM input IPC socket could not start.");
        }
        int pid = AxisNativeEngine.spawnJvmProcess(ANDROID_LINKER64, javaBinary.getAbsolutePath(),
                root.getAbsolutePath(), workingDirectory.getCanonicalPath(),
                nativeLibraryDir.getCanonicalPath(), logFile.getCanonicalPath(), socketPath, command);
        if (pid <= 0) {
            AxisNativeEngine.stopGameInputIpc();
            AxisNativeEngine.detachGameHost();
            throw new IllegalStateException("Native child JVM spawn failed with code " + pid + ".");
        }
        activeSession = new ChildSession(pid, id, socketPath);
        OWNED_CHILDREN.put(pid, id);
        return activeSession;
    }

    static String resolveRenderer(String preference, File nativeLibraryDir,
            boolean supportsGles3, boolean supportsGles2) throws java.io.IOException {
        if (nativeLibraryDir == null || !nativeLibraryDir.isDirectory()) {
            throw new IllegalArgumentException("Android child native directory is missing.");
        }
        String requested = preference == null ? "auto" : preference.trim().toLowerCase(java.util.Locale.ROOT);
        if (requested.isEmpty()) requested = "auto";
        if (!"auto".equals(requested) && !"mobileglues".equals(requested) && !"gl4es".equals(requested)) {
            throw new IllegalArgumentException("Renderer " + requested + " is not a connected Android Minecraft backend.");
        }
        if ("auto".equals(requested)) {
            if (supportsGles3 && hasNativeRenderer(nativeLibraryDir, "libmobileglues.so")) return "mobileglues";
            if (supportsGles2 && hasNativeRenderer(nativeLibraryDir, "libng_gl4es.so")) return "gl4es";
            throw new IllegalStateException("Tidak ada renderer Minecraft Android yang cocok: MobileGlues GLES3 atau GL4ES GLES2 harus terpasang.");
        }
        if ("mobileglues".equals(requested) && !supportsGles3) {
            throw new IllegalStateException("MobileGlues membutuhkan OpenGL ES 3.0 atau lebih baru.");
        }
        if ("gl4es".equals(requested) && !supportsGles2) {
            throw new IllegalStateException("GL4ES membutuhkan OpenGL ES 2.0 atau lebih baru.");
        }
        String library = rendererLibraryName(requested);
        if (!hasNativeRenderer(nativeLibraryDir, library)) {
            throw new IllegalStateException("Native renderer " + library + " tidak ditemukan di direktori game.");
        }
        return requested;
    }

    static String rendererLibraryName(String renderer) {
        if ("mobileglues".equals(renderer)) return "libmobileglues.so";
        if ("gl4es".equals(renderer)) return "libng_gl4es.so";
        throw new IllegalArgumentException("Renderer Android Minecraft tidak dikenal: " + renderer);
    }

    private static boolean hasNativeRenderer(File nativeLibraryDir, String libraryName) throws java.io.IOException {
        File root = nativeLibraryDir.getCanonicalFile();
        File library = new File(root, libraryName).getCanonicalFile();
        return library.getParentFile().equals(root) && library.isFile() && library.canRead() && library.length() >= 4096L;
    }

    static String[] buildEmbeddedGameArguments(File bridgeJar, File nativeLibraryDir,
            String gameClasspath, String mainClass, String[] jvmOptions, String[] gameArguments,
            File statusFile, String renderer) throws java.io.IOException {
        if (statusFile == null || !statusFile.isAbsolute()) {
            throw new IllegalArgumentException("AXIS game status path must be absolute.");
        }
        String rendererLibrary = rendererLibraryName(renderer);
        File nativeRoot = nativeLibraryDir.getCanonicalFile();
        File rendererFile = requireNativeLibrary(nativeRoot, rendererLibrary);
        File lwjglOpenGlBinding = requireNativeLibrary(nativeRoot, "liblwjgl_opengl.so");
        File openAlBinding = requireNativeLibrary(nativeRoot, "libopenal.so");
        List<String> options = new ArrayList<>();
        if (jvmOptions != null) {
            for (String option : jvmOptions) {
                if (option != null && (option.startsWith("-Daxis.game.statusFile=")
                        || option.startsWith("-Daxis.game.rendererLibrary=")
                        || option.startsWith("-Daxis.game.rendererPath=")
                        || option.startsWith("-Dorg.lwjgl.opengl.libname=")
                        || option.startsWith("-Dorg.lwjgl.openal.libname=")
                        || option.startsWith("-Dorg.lwjgl.librarypath="))) {
                    throw new IllegalArgumentException("Minecraft metadata cannot override AXIS-owned bootstrap properties.");
                }
                options.add(option);
            }
        }
        options.add("-Daxis.game.statusFile=" + statusFile.getCanonicalPath());
        options.add("-Daxis.game.rendererLibrary=" + rendererLibrary);
        options.add("-Daxis.game.rendererPath=" + rendererFile.getCanonicalPath());
        // LWJGL library-name properties select the LWJGL JNI libraries. They
        // must never point at GL4ES/MobileGlues; those are EGL/GLES renderers
        // selected separately through the Amethyst environment variables.
        options.add("-Dorg.lwjgl.opengl.libname=" + lwjglOpenGlBinding.getCanonicalPath());
        options.add("-Dorg.lwjgl.openal.libname=" + openAlBinding.getCanonicalPath());
        options.add("-Dorg.lwjgl.librarypath=" + nativeRoot.getCanonicalPath());
        String[] wrapperArguments = new String[(gameArguments == null ? 0 : gameArguments.length) + 1];
        wrapperArguments[0] = mainClass;
        if (gameArguments != null) System.arraycopy(gameArguments, 0, wrapperArguments, 1, gameArguments.length);
        return buildJavaArguments(bridgeJar, nativeRoot, gameClasspath,
                "com.imzyyaxis.runtime.AxisGameBootstrap", options.toArray(new String[0]), wrapperArguments);
    }

    private static File requireNativeLibrary(File nativeRoot, String libraryName) throws java.io.IOException {
        File root = nativeRoot.getCanonicalFile();
        File library = new File(root, libraryName).getCanonicalFile();
        if (!library.getParentFile().equals(root) || !library.isFile() || !library.canRead()
                || library.length() < 4096L) {
            throw new IllegalStateException("Required Android LWJGL native library is missing or incomplete: " + libraryName);
        }
        return library;
    }

    static String[] buildJavaArguments(File bridgeJar, File nativeLibraryDir,
            String gameClasspath, String mainClass, String[] jvmOptions, String[] gameArguments)
            throws java.io.IOException {
        if (bridgeJar == null || nativeLibraryDir == null) {
            throw new IllegalArgumentException("AXIS bridge JAR and native library directory are required.");
        }
        if (!bridgeJar.isFile() || !bridgeJar.canRead()) {
            throw new IllegalArgumentException("AXIS runtime bridge JAR is missing or unreadable.");
        }
        if (!nativeLibraryDir.isDirectory()) {
            throw new IllegalArgumentException("Native library directory is missing.");
        }
        validateProcessArgument(gameClasspath, "Minecraft classpath");
        if (gameClasspath.trim().isEmpty()) {
            throw new IllegalArgumentException("Minecraft classpath is empty.");
        }
        if (mainClass == null || !mainClass.matches("[A-Za-z_$][A-Za-z0-9_$]*(\\.[A-Za-z_$][A-Za-z0-9_$]*)*")) {
            throw new IllegalArgumentException("Minecraft main class name is invalid.");
        }

        String fullClasspath = bridgeJar.getCanonicalPath() + File.pathSeparator + gameClasspath;
        List<String> arguments = new ArrayList<>();
        if (jvmOptions != null) {
            for (String option : jvmOptions) {
                validateProcessArgument(option, "JVM option");
                if (option.equals("-cp") || option.equals("-classpath") || option.startsWith("--class-path")
                        || option.equals("-jar") || option.equals("-m") || option.equals("--module")
                        || option.equals("--module-path") || option.startsWith("-Djava.library.path=")) {
                    throw new IllegalArgumentException("Classpath, entry-point and native-library options are managed by the AXIS host.");
                }
                arguments.add(option);
            }
        }
        arguments.add("-Djava.library.path=" + nativeLibraryDir.getCanonicalPath());
        arguments.add("-cp");
        arguments.add(fullClasspath);
        arguments.add(mainClass);
        if (gameArguments != null) {
            for (String argument : gameArguments) {
                validateProcessArgument(argument, "Game argument");
                arguments.add(argument);
            }
        }
        if (arguments.size() > 1024) throw new IllegalArgumentException("Too many JVM/game arguments.");
        return arguments.toArray(new String[0]);
    }

    int waitForExit(ChildSession session) {
        synchronized (this) {
            if (session == null) throw new IllegalArgumentException("Child JVM session is required.");
            if (session.completed) return session.exitCode;
            requireActiveSession(session);
            if (session.waiting) throw new IllegalStateException("This child JVM session is already being waited on.");
            session.waiting = true;
        }
        int exitCode;
        try {
            exitCode = AxisNativeEngine.waitJvmProcess(session.processId);
        } catch (RuntimeException exception) {
            exitCode = -5;
        }
        synchronized (this) {
            session.completed = true;
            session.exitCode = exitCode;
            cleanupSession(session);
            return exitCode;
        }
    }

    synchronized boolean hasActiveSession() {
        return activeSession != null && !activeSession.completed;
    }

    synchronized void stopActive(boolean force) {
        ChildSession session = activeSession;
        if (session == null || session.completed) return;
        signalWithEscalation(session, force);
    }

    synchronized boolean stop(ChildSession session, boolean force) {
        requireActiveSession(session);
        if (session.completed) return true;
        return signalWithEscalation(session, force);
    }

    private boolean signalWithEscalation(ChildSession session, boolean force) {
        if (force) return AxisNativeEngine.signalJvmProcess(session.processId, true);
        return signalProcessWithEscalation(session.processId);
    }

    static boolean signalProcessWithEscalation(int processId) {
        String sessionId = OWNED_CHILDREN.get(processId);
        if (sessionId == null) return false;
        boolean delivered = AxisNativeEngine.signalJvmProcess(processId, false);
        if (delivered && FORCE_STOPS_SCHEDULED.add(sessionId)) {
            STOP_ESCALATOR.schedule(() -> {
                try {
                    if (sessionId.equals(OWNED_CHILDREN.get(processId))) {
                        AxisNativeEngine.signalJvmProcess(processId, true);
                    }
                } finally {
                    FORCE_STOPS_SCHEDULED.remove(sessionId);
                }
            }, FORCE_STOP_DELAY_MS, TimeUnit.MILLISECONDS);
        }
        return delivered;
    }

    private void requireActiveSession(ChildSession session) {
        if (session == null || session != activeSession) {
            throw new IllegalArgumentException("Child JVM session does not belong to this host.");
        }
    }

    private void cleanupSession(ChildSession session) {
        OWNED_CHILDREN.remove(session.processId, session.sessionId);
        FORCE_STOPS_SCHEDULED.remove(session.sessionId);
        AxisNativeEngine.releaseAllGameInput();
        AxisNativeEngine.stopGameInputIpc();
        AxisNativeEngine.detachGameHost();
        if (activeSession == session) activeSession = null;
    }

    private static void validateProcessArgument(String value, String label) {
        if (value == null || value.indexOf('\0') >= 0 || value.length() > 32768) {
            throw new IllegalArgumentException(label + " is null, too long or contains a NUL character.");
        }
    }

    private static String readBounded(File file) {
        if (file == null || !file.isFile()) return "";
        try (FileInputStream input = new FileInputStream(file);
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[4096];
            int read;
            while ((read = input.read(buffer)) != -1 && output.size() < MAX_LOG_BYTES) {
                int permitted = Math.min(read, MAX_LOG_BYTES - output.size());
                output.write(buffer, 0, permitted);
            }
            return new String(output.toByteArray(), StandardCharsets.UTF_8);
        } catch (Exception ignored) {
            return "Tidak dapat membaca log proses JVM.";
        }
    }

    private static JSONObject failure(String code, String message) {
        try {
            return new JSONObject().put("ok", false).put("runtimeExecutionVerified", false)
                    .put("error", code).put("message", message);
        } catch (JSONException ignored) {
            return new JSONObject();
        }
    }
}
