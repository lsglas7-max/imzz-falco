package com.imzyyaxis.runtime;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;

/**
 * Child-JVM entry point for Minecraft. It validates and loads the exact Android
 * LWJGL/Amethyst/renderer stack before handing control to Mojang's launch class.
 */
public final class AxisGameBootstrap {
    private static final String STATUS_PROPERTY = "axis.game.statusFile";
    private static final String RENDERER_PROPERTY = "axis.game.rendererLibrary";
    private static final String RENDERER_PATH_PROPERTY = "axis.game.rendererPath";

    private AxisGameBootstrap() { }

    public static void main(String[] args) throws Exception {
        String statusPath = System.getProperty(STATUS_PROPERTY, "");
        try {
            if (args == null || args.length < 1 || !isClassName(args[0])) {
                throw new IllegalArgumentException("Minecraft main class is missing or invalid.");
            }
            String rendererLibrary = System.getProperty(RENDERER_PROPERTY, "");
            String rendererPath = System.getProperty(RENDERER_PATH_PROPERTY, "");
            String nativePath = System.getProperty("java.library.path", "");
            File nativeDirectory = new File(nativePath).getCanonicalFile();
            if (!nativeDirectory.isDirectory() || !nativeDirectory.canRead()) {
                throw new IllegalStateException("Android child native directory is missing or unreadable.");
            }
            requireEnvironment("DALVIK_APPLICATION");
            requireEnvironment("DALVIK_JAVAVM");
            if (rendererPath == null || rendererPath.length() == 0 || !new File(rendererPath).isAbsolute()) {
                throw new IllegalArgumentException("Selected renderer path is missing or not absolute.");
            }
            File expectedRenderer = rendererFile(nativeDirectory, rendererLibrary);
            if (!expectedRenderer.getCanonicalPath().equals(new File(rendererPath).getCanonicalPath())) {
                throw new SecurityException("Renderer library path does not match the selected native backend.");
            }

            // Android GLFW is a separate platform library from LWJGL's OpenGL JNI binding.
            // Require it before initializing CallbackBridge/GLFW to avoid late UnsatisfiedLinkError.
            requireNative(nativeDirectory, "libglfw.so");
            File lwjglCore = requireNative(nativeDirectory, "liblwjgl.so");
            File lwjglOpenGl = requireNative(nativeDirectory, "liblwjgl_opengl.so");
            File openAl = requireNative(nativeDirectory, "libopenal.so");
            requireNative(nativeDirectory, "libpojavexec.so");
            requireNative(nativeDirectory, "libandroidnsbypass.so");
            requireNative(nativeDirectory, "libbytehook.so");
            requireNative(nativeDirectory, "libexithook.so");
            requireNative(nativeDirectory, "libmojoexec.so");
            requireNative(nativeDirectory, "liblinkerhook.so");
            requireNative(nativeDirectory, "libfopenhook.so");
            requireNative(nativeDirectory, "libc++_shared.so");
            requireNative(nativeDirectory, rendererLibrary);

            // LWJGL's *_library_name properties select the JNI implementation
            // loaded by GL/ALC, not the GLES renderer. The renderer is selected
            // independently by the Amethyst EGL bridge environment. Supplying
            // the absolute APK-native paths avoids accidental desktop libGL/libopenal
            // lookup and must happen before any LWJGL class is initialized.
            configureLwjglNativeProperties(nativeDirectory);
            System.load(lwjglCore.getCanonicalPath());
            System.load(lwjglOpenGl.getCanonicalPath());
            System.load(openAl.getCanonicalPath());
            System.load(expectedRenderer.getCanonicalPath());

            // These classes belong to Amethyst's merged Android GLFW stub and
            // Mojang's matching LWJGL modules. Initializing CallbackBridge is
            // important: its static initializer loads PojavExec in this JLI VM and
            // registers the Surface/input JNI bridge, not merely the ART copy.
            ClassLoader loader = Thread.currentThread().getContextClassLoader();
            if (loader == null) loader = AxisGameBootstrap.class.getClassLoader();
            Class.forName("org.lwjgl.glfw.CallbackBridge", true, loader);
            Class.forName("org.lwjgl.glfw.GLFW", true, loader);
            Class.forName("org.lwjgl.opengl.GL", false, loader);
            Class.forName("org.lwjgl.openal.AL", false, loader);

            String pid = System.getenv("AXIS_GAME_PROCESS_PID");
            String[] gameArguments = new String[args.length - 1];
            System.arraycopy(args, 1, gameArguments, 0, gameArguments.length);
            Class<?> mainType = Class.forName(args[0], true, loader);
            Method main = mainType.getMethod("main", String[].class);
            if (!java.lang.reflect.Modifier.isStatic(main.getModifiers())
                    || !java.lang.reflect.Modifier.isPublic(main.getModifiers())) {
                throw new NoSuchMethodException("Minecraft main(String[]) must be public and static.");
            }
            writeStatus(statusPath, true, "minecraft-main-invoked", parsePid(pid),
                    "Android/Bionic JVM/native preflight passed and Minecraft main(String[]) is being invoked. "
                            + "This stage does NOT prove that the main menu, world renderer, mods, shaders or stable frame-time are working.");
            try {
                main.invoke(null, new Object[]{gameArguments});
            } catch (InvocationTargetException invocation) {
                Throwable cause = invocation.getCause();
                if (cause instanceof Error) throw (Error) cause;
                if (cause instanceof Exception) throw (Exception) cause;
                throw new RuntimeException(cause);
            }
        } catch (Throwable error) {
            String message = error.getClass().getSimpleName() + ": " + String.valueOf(error.getMessage());
            writeStatus(statusPath, false, "failed", parsePid(System.getenv("AXIS_GAME_PROCESS_PID")), message);
            if (error instanceof Error) throw (Error) error;
            if (error instanceof Exception) throw (Exception) error;
            throw new RuntimeException(error);
        }
    }

    static void configureLwjglNativeProperties(File nativeDirectory) throws Exception {
        if (nativeDirectory == null) {
            throw new IllegalArgumentException("LWJGL native directory is required.");
        }
        File root = nativeDirectory.getCanonicalFile();
        if (!root.isDirectory() || !root.canRead()) {
            throw new IllegalStateException("LWJGL native directory is missing or unreadable.");
        }
        File openGlBinding = requireNative(root, "liblwjgl_opengl.so");
        File openAlBinding = requireNative(root, "libopenal.so");
        System.setProperty("org.lwjgl.opengl.libname", openGlBinding.getCanonicalPath());
        System.setProperty("org.lwjgl.openal.libname", openAlBinding.getCanonicalPath());
        System.setProperty("org.lwjgl.librarypath", root.getCanonicalPath());
    }

    static File rendererFile(File nativeDirectory, String library) throws Exception {
        if (!"libmobileglues.so".equals(library) && !"libng_gl4es.so".equals(library)) {
            throw new IllegalArgumentException("Selected renderer is not an integrated AXIS backend: " + library);
        }
        return requireNative(nativeDirectory, library);
    }

    private static void requireEnvironment(String name) {
        String value = System.getenv(name);
        if (value == null || value.trim().isEmpty() || "-1".equals(value)) {
            throw new IllegalStateException("Required Android ART bridge environment is missing: " + name);
        }
    }

    private static File requireNative(File directory, String name) throws Exception {
        if (name == null || !name.matches("lib[A-Za-z0-9_.-]+\\.so")) {
            throw new SecurityException("Invalid native library name: " + name);
        }
        File file = new File(directory, name).getCanonicalFile();
        if (!file.getParentFile().equals(directory.getCanonicalFile()) || !file.isFile()
                || !file.canRead() || file.length() < 4096L) {
            throw new IllegalStateException("Required Android/Bionic native library is missing or incomplete: " + name);
        }
        return file;
    }

    private static boolean isClassName(String value) {
        return value != null && value.matches("[A-Za-z_$][A-Za-z0-9_$]*(\\.[A-Za-z_$][A-Za-z0-9_$]*)*");
    }

    private static int parsePid(String value) {
        try {
            int pid = Integer.parseInt(value == null ? "" : value);
            return pid > 0 ? pid : -1;
        } catch (NumberFormatException ignored) {
            return -1;
        }
    }

    private static void writeStatus(String path, boolean ok, String stage, int pid, String message) {
        if (path == null || path.length() == 0) return;
        File destination = new File(path);
        if (!destination.isAbsolute() || destination.getPath().length() > 4096) return;
        File temporary = new File(destination.getParentFile(), destination.getName() + ".bootstrap-part");
        String json = "{\"ok\":" + (ok ? "true" : "false") + ",\"stage\":\"" + escape(stage)
                + "\",\"pid\":" + pid + ",\"message\":\"" + escape(message)
                + "\",\"updatedAt\":" + System.currentTimeMillis() + "}";
        try {
            File parent = destination.getParentFile();
            if (parent == null || (!parent.isDirectory() && !parent.mkdirs())) return;
            try (FileOutputStream output = new FileOutputStream(temporary)) {
                output.write(json.getBytes(StandardCharsets.UTF_8));
                output.getFD().sync();
            }
            if (destination.exists() && !destination.delete()) return;
            if (!temporary.renameTo(destination)) temporary.delete();
        } catch (Exception ignored) {
            temporary.delete();
        }
    }

    private static String escape(String value) {
        if (value == null) return "";
        return value.replace("\\", "\\\\").replace("\"", "\\\"")
                .replace("\r", " ").replace("\n", " ");
    }
}
