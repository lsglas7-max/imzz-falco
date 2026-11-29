package git.artdeell.mojoexec;

/**
 * Java/JNI contract for the pinned MojoExec Android helper.
 *
 * Loading is explicit so the launcher does not change EGL/Vulkan behavior merely
 * by starting. The game runtime must call these methods from the process that
 * owns its graphics stack; this release does not yet route them into the child JVM.
 */
public final class MojoExec {
    private static volatile boolean loaded;

    private MojoExec() {
    }

    public static synchronized boolean load() {
        if (loaded) {
            return true;
        }
        try {
            System.loadLibrary("mojoexec");
            loaded = true;
            return true;
        } catch (UnsatisfiedLinkError error) {
            loaded = false;
            return false;
        }
    }

    public static boolean isLoaded() {
        return loaded;
    }

    public static native boolean prepareEgl(
            String eglPath,
            boolean useNamespaceBypass,
            boolean forceGles,
            int glesMajorVersion);

    public static native void setNativeLibraryDir(String nativeLibraryDirectory);

    public static native void setDisplayParams(int width, int height, float refreshRateHz);

    public static native void configureCustomVulkanDriver(String libraryName, String searchPath);

    public static native void setQglConfigPath(String configPath);

    public static native void preloadVulkan();

    public static native void setUseBigCoreAffinity(boolean enabled);
}
