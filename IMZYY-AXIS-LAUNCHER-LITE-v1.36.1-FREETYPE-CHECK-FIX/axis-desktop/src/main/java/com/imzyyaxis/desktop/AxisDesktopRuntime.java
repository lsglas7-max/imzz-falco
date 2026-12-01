package com.imzyyaxis.desktop;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Native desktop process backend. The game loads its own desktop LWJGL/GLFW/OpenAL artifacts. */
public final class AxisDesktopRuntime {
    private AxisDesktopRuntime() { }

    public static List<String> buildCommand(DesktopLaunchRequest request) throws IOException {
        validate(request);
        List<String> command = new ArrayList<String>();
        command.add(request.javaExecutable.getCanonicalPath());
        for (String argument : request.jvmArguments) {
            validateArgument(argument, "JVM argument");
            if (isManaged(argument)) throw new IllegalArgumentException("AXIS manages desktop classpath and native-library properties: " + argument);
            command.add(argument);
        }
        String nativePath = request.nativeDirectory.getCanonicalPath();
        command.add("-Djava.library.path=" + nativePath);
        command.add("-Dorg.lwjgl.librarypath=" + nativePath);
        command.add("-Dorg.lwjgl.system.SharedLibraryExtractPath=" + nativePath);
        StringBuilder classpath = new StringBuilder();
        for (File entry : request.classpath) {
            if (entry == null || !entry.isFile() || !entry.getName().endsWith(".jar")) {
                throw new IOException("Desktop classpath entry is missing or is not a JAR: " + entry);
            }
            if (classpath.length() > 0) classpath.append(File.pathSeparatorChar);
            classpath.append(entry.getCanonicalPath());
        }
        if (classpath.length() == 0) throw new IllegalArgumentException("Desktop classpath cannot be empty.");
        command.add("-cp");
        command.add(classpath.toString());
        command.add(request.mainClass);
        for (String argument : request.gameArguments) {
            validateArgument(argument, "Game argument");
            command.add(argument);
        }
        if (command.size() > 2048) throw new IllegalArgumentException("Desktop launch command contains too many arguments.");
        return command;
    }

    public static Process start(DesktopLaunchRequest request, Map<String, String> additionalEnvironment)
            throws IOException {
        List<String> command = buildCommand(request);
        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(request.gameDirectory.getCanonicalFile());
        builder.redirectErrorStream(true);
        Map<String, String> environment = builder.environment();
        prependPath(environment, "PATH", request.nativeDirectory, File.pathSeparator);
        if (isMac()) prependPath(environment, "DYLD_LIBRARY_PATH", request.nativeDirectory, File.pathSeparator);
        else if (!isWindows()) prependPath(environment, "LD_LIBRARY_PATH", request.nativeDirectory, File.pathSeparator);
        if (additionalEnvironment != null) {
            for (Map.Entry<String, String> entry : additionalEnvironment.entrySet()) {
                String key = entry.getKey();
                String value = entry.getValue();
                if (key == null || !key.matches("[A-Za-z_][A-Za-z0-9_]*") || value == null || value.indexOf('\0') >= 0) {
                    throw new IllegalArgumentException("Invalid desktop environment entry.");
                }
                environment.put(key, value);
            }
        }
        return builder.start();
    }

    private static void validate(DesktopLaunchRequest request) throws IOException {
        if (request == null) throw new IllegalArgumentException("Desktop launch request is required.");
        if (request.javaExecutable == null || !request.javaExecutable.isFile()) throw new IOException("Desktop Java executable is missing.");
        if (request.gameDirectory == null || !request.gameDirectory.isDirectory()) throw new IOException("Desktop game directory is missing.");
        if (request.nativeDirectory == null || (!request.nativeDirectory.isDirectory() && !request.nativeDirectory.mkdirs())) {
            throw new IOException("Desktop native directory cannot be created.");
        }
        if (request.mainClass == null || !request.mainClass.matches("[A-Za-z_$][A-Za-z0-9_$]*(\\.[A-Za-z_$][A-Za-z0-9_$]*)*")) {
            throw new IllegalArgumentException("Desktop main class name is invalid.");
        }
    }

    private static boolean isManaged(String argument) {
        return argument.equals("-cp") || argument.equals("-classpath") || argument.startsWith("--class-path")
                || argument.equals("-jar") || argument.startsWith("-Djava.library.path=")
                || argument.startsWith("-Dorg.lwjgl.librarypath=")
                || argument.startsWith("-Dorg.lwjgl.system.SharedLibraryExtractPath=");
    }

    private static void validateArgument(String value, String label) {
        if (value == null || value.indexOf('\0') >= 0 || value.length() > 32768) {
            throw new IllegalArgumentException(label + " is null, too long or contains NUL.");
        }
    }

    private static void prependPath(Map<String, String> environment, String key, File directory, String separator) throws IOException {
        String current = environment.get(key);
        String prefix = directory.getCanonicalPath();
        environment.put(key, current == null || current.isEmpty() ? prefix : prefix + separator + current);
    }

    private static boolean isWindows() { return System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).contains("win"); }
    private static boolean isMac() { return System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).contains("mac"); }
}
