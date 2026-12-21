package com.imzyyaxis.desktop;

import java.util.Locale;
import java.util.Map;

/** Resolves Mojang native classifier names for a real desktop host. */
public final class DesktopPlatform {
    public enum OperatingSystem { WINDOWS, LINUX, MACOS }
    public enum Architecture { X86, X86_64, ARM32, ARM64 }

    private final OperatingSystem operatingSystem;
    private final Architecture architecture;

    private DesktopPlatform(OperatingSystem operatingSystem, Architecture architecture) {
        this.operatingSystem = operatingSystem;
        this.architecture = architecture;
    }

    public static DesktopPlatform current() {
        return from(System.getProperty("os.name", ""), System.getProperty("os.arch", ""));
    }

    public static DesktopPlatform from(String osName, String architectureName) {
        String os = normalize(osName);
        String arch = normalize(architectureName);
        OperatingSystem operatingSystem;
        if (os.contains("win")) operatingSystem = OperatingSystem.WINDOWS;
        else if (os.contains("mac") || os.contains("darwin") || os.contains("osx")) operatingSystem = OperatingSystem.MACOS;
        else if (os.contains("linux") || os.contains("unix")) operatingSystem = OperatingSystem.LINUX;
        else throw new IllegalArgumentException("Unsupported desktop operating system: " + osName);

        Architecture architecture;
        if (arch.equals("x86_64") || arch.equals("amd64") || arch.equals("x64")) architecture = Architecture.X86_64;
        else if (arch.equals("aarch64") || arch.equals("arm64") || arch.equals("armv8")) architecture = Architecture.ARM64;
        else if (arch.equals("x86") || arch.matches("i[3-6]86") || arch.equals("i86pc")) architecture = Architecture.X86;
        else if (arch.startsWith("arm") || arch.equals("armv7l")) architecture = Architecture.ARM32;
        else throw new IllegalArgumentException("Unsupported desktop architecture: " + architectureName);
        return new DesktopPlatform(operatingSystem, architecture);
    }

    public OperatingSystem operatingSystem() { return operatingSystem; }
    public Architecture architecture() { return architecture; }

    public String osKey() {
        switch (operatingSystem) {
            case WINDOWS: return "windows";
            case LINUX: return "linux";
            case MACOS: return "osx";
            default: throw new IllegalStateException("Unknown operating system");
        }
    }

    public String architectureToken() {
        switch (architecture) {
            case X86: case ARM32: return "32";
            case X86_64: case ARM64: return "64";
            default: throw new IllegalStateException("Unknown architecture");
        }
    }

    /**
     * Resolves a Mojang `natives` mapping against available classifier entries.
     * Exact architecture-specific keys are preferred when present.
     */
    public String selectNativeClassifier(Map<String, String> nativePatterns,
            Map<String, ?> availableClassifiers) {
        if (nativePatterns == null || availableClassifiers == null) return null;
        String pattern = nativePatterns.get(osKey());
        if (pattern == null || pattern.trim().isEmpty()) return null;
        String normalized = pattern.replace("${arch}", architectureToken());
        if (availableClassifiers.containsKey(normalized)) return normalized;

        String archSuffix = architecture == Architecture.ARM64 ? "-arm64"
                : architecture == Architecture.ARM32 ? "-arm32"
                : architecture == Architecture.X86_64 ? "-64" : "-32";
        String specific = pattern.replace("${arch}", "") + archSuffix;
        if (availableClassifiers.containsKey(specific)) return specific;
        if (availableClassifiers.containsKey(pattern)) return pattern;
        return null;
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT).replace(' ', '_');
    }
}
