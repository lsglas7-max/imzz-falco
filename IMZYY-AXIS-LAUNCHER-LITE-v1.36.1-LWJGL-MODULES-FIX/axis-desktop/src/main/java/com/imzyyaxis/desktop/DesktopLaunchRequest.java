package com.imzyyaxis.desktop;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Immutable launch input shared by the AXIS desktop process host. */
public final class DesktopLaunchRequest {
    public final File javaExecutable;
    public final File gameDirectory;
    public final File nativeDirectory;
    public final String mainClass;
    public final List<File> classpath;
    public final List<String> jvmArguments;
    public final List<String> gameArguments;

    public DesktopLaunchRequest(File javaExecutable, File gameDirectory, File nativeDirectory,
            String mainClass, List<File> classpath, List<String> jvmArguments, List<String> gameArguments) {
        this.javaExecutable = javaExecutable;
        this.gameDirectory = gameDirectory;
        this.nativeDirectory = nativeDirectory;
        this.mainClass = mainClass;
        this.classpath = immutable(classpath);
        this.jvmArguments = immutableStrings(jvmArguments);
        this.gameArguments = immutableStrings(gameArguments);
    }

    private static List<File> immutable(List<File> source) {
        if (source == null) return Collections.emptyList();
        return Collections.unmodifiableList(new ArrayList<File>(source));
    }

    private static List<String> immutableStrings(List<String> source) {
        if (source == null) return Collections.emptyList();
        return Collections.unmodifiableList(new ArrayList<String>(source));
    }
}
