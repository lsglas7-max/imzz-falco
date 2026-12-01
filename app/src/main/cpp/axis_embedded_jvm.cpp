#include <jni.h>

#include "axis_renderer_selection.h"

#include <dlfcn.h>
#include <dirent.h>
#include <fcntl.h>
#include <unistd.h>

#include <algorithm>
#include <atomic>
#include <cerrno>
#include <cstdlib>
#include <cstdio>
#include <cstring>
#include <fstream>
#include <mutex>
#include <regex>
#include <string>
#include <vector>
#include <sys/stat.h>

namespace {
using JliLaunch = jint (*)(int, char**, int, const char**, int, const char**,
        const char*, const char*, const char*, const char*, jboolean, jboolean,
        jboolean, jint);

std::mutex gLaunchMutex;
std::atomic<bool> gJvmLaunchStarted{false};
void* gJliHandle = nullptr; // Keep libjli mapped for the life of its embedded JVM.
void* gJvmHandle = nullptr; // Keep libjvm mapped for the life of its embedded JVM.
std::vector<void*> gRuntimeLibraryHandles; // Match Amethyst: keep preloaded JRE modules mapped.

std::string fromJava(JNIEnv* env, jstring value) {
    if (value == nullptr) return {};
    const char* chars = env->GetStringUTFChars(value, nullptr);
    if (chars == nullptr) return {};
    std::string result(chars);
    env->ReleaseStringUTFChars(value, chars);
    return result;
}

bool safeAbsolute(const std::string& value) {
    return !value.empty() && value.front() == '/' && value.size() < 4096
            && value.find('\0') == std::string::npos;
}

std::vector<std::string> readArguments(JNIEnv* env, jobjectArray input, bool* valid) {
    std::vector<std::string> result;
    *valid = input != nullptr;
    if (input == nullptr) return result;
    const jsize length = env->GetArrayLength(input);
    if (length < 1 || length > 1024) { *valid = false; return result; }
    result.reserve(static_cast<size_t>(length));
    for (jsize index = 0; index < length; ++index) {
        auto item = static_cast<jstring>(env->GetObjectArrayElement(input, index));
        if (item == nullptr) { *valid = false; return {}; }
        result.push_back(fromJava(env, item));
        env->DeleteLocalRef(item);
        if (result.back().size() > 32768 || result.back().find('\0') != std::string::npos) {
            *valid = false;
            return {};
        }
    }
    return result;
}

std::string libraryPath(const std::string& nativePath, const std::string& runtimeRoot,
        const std::string& jvmPath) {
    std::vector<std::string> paths;
    const std::string jvmDirectory = jvmPath.substr(0, jvmPath.find_last_of('/'));
    const size_t parentSeparator = jvmDirectory.find_last_of('/');
    const std::string runtimeArchDirectory = parentSeparator == std::string::npos
            ? runtimeRoot + "/lib" : jvmDirectory.substr(0, parentSeparator);
    paths.push_back(jvmDirectory);
    paths.push_back(runtimeArchDirectory + "/jli");
    paths.push_back(runtimeArchDirectory);
    paths.push_back(runtimeRoot + "/lib/jli");
    paths.push_back(runtimeRoot + "/lib");
    paths.push_back(nativePath);
    paths.emplace_back("/system/lib64");
    paths.emplace_back("/vendor/lib64");
    paths.emplace_back("/vendor/lib64/hw");

    std::string result;
    for (const auto& path : paths) {
        if (path.empty() || result.find(path) != std::string::npos) continue;
        if (!result.empty()) result += ':';
        result += path;
    }
    return result;
}

bool updateAndroidLoaderLibraryPath(const std::string& path) {
    using UpdateLoaderPath = void (*)(char*);
    void* libdl = dlopen("libdl.so", RTLD_NOW | RTLD_LOCAL);
    if (libdl == nullptr) libdl = dlopen(nullptr, RTLD_NOW | RTLD_LOCAL);
    if (libdl == nullptr) {
        std::fprintf(stderr, "AXIS JRE loader: libdl handle unavailable; using standard dlopen search path\n");
        return false;
    }
    auto update = reinterpret_cast<UpdateLoaderPath>(dlsym(libdl, "android_update_LD_LIBRARY_PATH"));
    if (update == nullptr) {
        update = reinterpret_cast<UpdateLoaderPath>(dlsym(libdl, "__loader_android_update_LD_LIBRARY_PATH"));
    }
    if (update == nullptr) {
        std::fprintf(stderr, "AXIS JRE loader: Bionic library-path update symbol unavailable; absolute-path loading will be used\n");
        return false;
    }
    std::string mutablePath(path);
    update(mutablePath.data());
    std::fprintf(stderr, "AXIS JRE loader: Bionic library search path updated\n");
    return true;
}

bool hasSharedLibrarySuffix(const std::string& name) {
    return name.size() > 3 && name.compare(name.size() - 3, 3, ".so") == 0;
}

void preloadRuntimeDirectory(const std::string& directory, const std::string& jvmPath,
        const std::string& jliPath, int depth, int* loadedCount) {
    if (depth > 12 || *loadedCount >= 512) return;
    DIR* stream = opendir(directory.c_str());
    if (stream == nullptr) return;
    std::vector<std::string> entries;
    while (dirent* entry = readdir(stream)) {
        const std::string name(entry->d_name);
        if (name != "." && name != "..") entries.push_back(name);
    }
    closedir(stream);
    std::sort(entries.begin(), entries.end());

    for (const auto& name : entries) {
        if (*loadedCount >= 512) break;
        const std::string path = directory + "/" + name;
        struct stat info{};
        if (lstat(path.c_str(), &info) != 0) continue;
        if (S_ISDIR(info.st_mode)) {
            preloadRuntimeDirectory(path, jvmPath, jliPath, depth + 1, loadedCount);
            continue;
        }
        if (!S_ISREG(info.st_mode) || !hasSharedLibrarySuffix(name)
                || path == jvmPath || path == jliPath) continue;
        void* handle = dlopen(path.c_str(), RTLD_NOW | RTLD_GLOBAL);
        if (handle != nullptr) {
            gRuntimeLibraryHandles.push_back(handle);
            ++*loadedCount;
        } else {
            const char* error = dlerror();
            std::fprintf(stderr, "AXIS JRE preload skipped %s: %s\n", path.c_str(),
                    error == nullptr ? "unknown loader error" : error);
        }
    }
}

void preloadJreLibraries(const std::string& runtimeRoot, const std::string& jvmPath,
        const std::string& jliPath) {
    int loadedCount = 0;
    const size_t separator = jvmPath.find_last_of('/');
    const std::string jvmDirectory = separator == std::string::npos
            ? runtimeRoot + "/lib/server" : jvmPath.substr(0, separator);
    const size_t archSeparator = jvmDirectory.find_last_of('/');
    const std::string runtimeArchDirectory = archSeparator == std::string::npos
            ? runtimeRoot + "/lib" : jvmDirectory.substr(0, archSeparator);
    preloadRuntimeDirectory(runtimeArchDirectory, jvmPath, jliPath, 0, &loadedCount);
    std::fprintf(stderr, "AXIS JRE loader: preloaded %d additional runtime libraries\n", loadedCount);
}

bool preloadNativeLibrary(const std::string& path, const char* label, bool required) {
    void* handle = dlopen(path.c_str(), RTLD_NOW | RTLD_GLOBAL);
    if (handle != nullptr) {
        gRuntimeLibraryHandles.push_back(handle);
        std::fprintf(stderr, "AXIS native preload: %s loaded\n", label);
        return true;
    }
    const char* error = dlerror();
    std::fprintf(stderr, "AXIS native preload: %s failed: %s\n", label,
            error == nullptr ? "unknown loader error" : error);
    return !required;
}

std::pair<std::string, std::string> javaVersion(const std::string& runtimeRoot) {
    std::ifstream input(runtimeRoot + "/release");
    std::string line;
    static const std::regex versionPattern(R"axis(^JAVA_VERSION="?([^" ]+)"?$)axis");
    while (std::getline(input, line)) {
        std::smatch match;
        if (std::regex_match(line, match, versionPattern) && match.size() > 1) {
            const std::string full = match[1].str();
            const size_t firstDot = full.find('.');
            std::string dot = firstDot == std::string::npos ? full : full.substr(0, firstDot);
            if (full.rfind("1.", 0) == 0) {
                const size_t secondDot = full.find('.', 2);
                dot = secondDot == std::string::npos ? full : full.substr(0, secondDot);
            }
            return {full, dot};
        }
    }
    return {"21", "21"};
}

void setEnv(const char* name, const std::string& value) {
    if (!value.empty()) setenv(name, value.c_str(), 1);
}

void clearRendererEnv() {
    const char* names[] = {
        "AMETHYST_RENDERER", "POJAV_NATIVEDIR", "POJAVEXEC_EGL", "POJAV_RENDERER",
        "LIBGL_EGL", "LIBGL_ES", "LIBGL_GLES", "SDL_OPENGL_LIBRARY",
        "SDL_EGL_LIBRARY", "AXIS_RENDERER_EGL_LIBRARY", "MG_DIR_PATH", "MG_COUNT_LAUNCH",
        "AXIS_RENDERER_BACKEND", "AXIS_RENDERER_LIBRARY"
    };
    for (const char* name : names) unsetenv(name);
}

bool ensurePrivateDirectory(const std::string& path) {
    if (mkdir(path.c_str(), 0700) == 0 || errno == EEXIST) {
        struct stat info{};
        return stat(path.c_str(), &info) == 0 && S_ISDIR(info.st_mode);
    }
    return false;
}

bool configureEnvironment(const std::string& root, const std::string& work,
        const std::string& nativePath, const std::string& jvmPath,
        const std::string& socket, const std::string& renderer) {
    setEnv("JAVA_HOME", root);
    setEnv("HOME", work);
    setEnv("TMPDIR", work);
    setEnv("PATH", root + "/bin:/system/bin:/system/xbin");
    setEnv("LD_LIBRARY_PATH", libraryPath(nativePath, root, jvmPath));
    setEnv("AXIS_NATIVE_LIBRARY", nativePath + "/libaxisengine.so");
    setEnv("AXIS_INPUT_SOCKET", socket);
    setEnv("ALSOFT_DRIVERS", "opensl");
    setEnv("ALSOFT_LOGLEVEL", "0");
    setEnv("LIBGL_MIPMAP", "3");
    setEnv("LIBGL_NOERROR", "1");
    setEnv("LIBGL_NOINTOVLHACK", "1");
    setEnv("LIBGL_NORMALIZE", "1");
    setEnv("force_glsl_extensions_warn", "true");
    setEnv("allow_higher_compat_version", "true");
    setEnv("allow_glsl_extension_directive", "true");
    setEnv("MESA_GLSL_CACHE_DIR", work);
    clearRendererEnv();
    setEnv("POJAV_NATIVEDIR", nativePath);
    // A JLI-only probe runs in its own Android process and deliberately does not
    // initialize a graphics backend. Gameplay still requires a strict renderer.
    if (renderer != "probe") setEnv("AXIS_RENDERER_BACKEND", renderer);
    if (renderer == "mobileglues") {
        const std::string graphicsLibrary = nativePath + "/libmobileglues.so";
        const std::string configRoot = work + "/.config";
        const std::string configDir = configRoot + "/MobileGlues";
        if (!ensurePrivateDirectory(configRoot) || !ensurePrivateDirectory(configDir)) return false;
        setEnv("AXIS_RENDERER_LIBRARY", graphicsLibrary);
        setEnv("AMETHYST_RENDERER", "opengles_mobileglues");
        setEnv("POJAV_RENDERER", "opengles_mobileglues");
        setEnv("MG_DIR_PATH", configDir);
        setEnv("MG_COUNT_LAUNCH", "1");
        setEnv("POJAVEXEC_EGL", "libmobileglues.so");
        setEnv("LIBGL_ES", "3");
        setEnv("SDL_OPENGL_LIBRARY", graphicsLibrary);
        setEnv("SDL_EGL_LIBRARY", graphicsLibrary);
    } else if (renderer == "gl4es") {
        const std::string graphicsLibrary = nativePath + "/libGL.so";
        setEnv("AXIS_RENDERER_LIBRARY", graphicsLibrary);
        setEnv("AMETHYST_RENDERER", "opengles2");
        setEnv("POJAV_RENDERER", "opengles2");
        setEnv("LIBGL_ES", "2");
        setEnv("SDL_OPENGL_LIBRARY", graphicsLibrary);
        // GL4ES does not provide EGL. Let libpojavexec use the system EGL bridge.
    } else if (renderer != "probe") {
        return false;
    }
    return true;
}

struct FdRedirect {
    int stdoutBackup = -1;
    int stderrBackup = -1;
    bool active = false;
    explicit FdRedirect(const std::string& logPath) {
        if (!safeAbsolute(logPath)) return;
        const int logFd = open(logPath.c_str(), O_WRONLY | O_CREAT | O_APPEND | O_CLOEXEC, 0600);
        if (logFd < 0) return;
        stdoutBackup = dup(STDOUT_FILENO);
        stderrBackup = dup(STDERR_FILENO);
        if (stdoutBackup >= 0 && stderrBackup >= 0
                && dup2(logFd, STDOUT_FILENO) >= 0 && dup2(logFd, STDERR_FILENO) >= 0) {
            active = true;
        }
        close(logFd);
    }
    ~FdRedirect() {
        if (active) {
            dup2(stdoutBackup, STDOUT_FILENO);
            dup2(stderrBackup, STDERR_FILENO);
        }
        if (stdoutBackup >= 0) close(stdoutBackup);
        if (stderrBackup >= 0) close(stderrBackup);
    }
};
}

extern "C" JNIEXPORT jint JNICALL
Java_com_imzyyaxis_launcher_AxisNativeEngine_nativeLaunchEmbeddedJvm(
        JNIEnv* env, jclass, jstring jliPathValue, jstring runtimeRootValue,
        jstring workDirValue, jstring nativePathValue, jstring logPathValue,
        jstring inputSocketValue, jstring rendererNameValue, jobjectArray argumentsValue) {
    std::lock_guard<std::mutex> lock(gLaunchMutex);
    if (gJvmLaunchStarted.exchange(true)) return -80; // OpenJDK VM cannot safely be re-created in this app process.

    const std::string jliPath = fromJava(env, jliPathValue);
    const std::string runtimeRoot = fromJava(env, runtimeRootValue);
    const std::string workDir = fromJava(env, workDirValue);
    const std::string nativePath = fromJava(env, nativePathValue);
    const std::string logPath = fromJava(env, logPathValue);
    const std::string socketPath = fromJava(env, inputSocketValue);
    const std::string requestedRenderer = fromJava(env, rendererNameValue);
    bool argumentsValid = false;
    std::vector<std::string> arguments = readArguments(env, argumentsValue, &argumentsValid);
    if (!argumentsValid || !safeAbsolute(jliPath) || !safeAbsolute(runtimeRoot)
            || !safeAbsolute(workDir) || !safeAbsolute(nativePath)
            || !safeAbsolute(logPath) || !safeAbsolute(socketPath)
            || arguments.empty() || access(jliPath.c_str(), R_OK) != 0
            || (access((runtimeRoot + "/lib/server/libjvm.so").c_str(), R_OK) != 0
                && access((runtimeRoot + "/lib/aarch64/server/libjvm.so").c_str(), R_OK) != 0)
            || access((nativePath + "/libaxisengine.so").c_str(), R_OK) != 0
            || access(workDir.c_str(), W_OK | X_OK) != 0) {
        gJvmLaunchStarted.store(false);
        return -22;
    }

    char currentDirectory[4096]{};
    if (getcwd(currentDirectory, sizeof(currentDirectory)) == nullptr || chdir(workDir.c_str()) != 0) {
        gJvmLaunchStarted.store(false);
        return -23;
    }

    const bool probeOnly = requestedRenderer == "probe";
    const std::string renderer = probeOnly ? "probe" : axis::resolveRenderer(requestedRenderer, nativePath);
    if (!probeOnly && renderer != "mobileglues" && renderer != "gl4es") {
        chdir(currentDirectory);
        gJvmLaunchStarted.store(false);
        return -44;
    }
    const std::string requestedJvmPath = runtimeRoot + "/lib/server/libjvm.so";
    std::string resolvedJvmPath = requestedJvmPath;
    const std::string alternateJvmPath = runtimeRoot + "/lib/aarch64/server/libjvm.so";
    if (access(resolvedJvmPath.c_str(), R_OK) != 0 && access(alternateJvmPath.c_str(), R_OK) == 0) {
        resolvedJvmPath = alternateJvmPath;
    }
    FdRedirect logRedirect(logPath);
    if (!configureEnvironment(runtimeRoot, workDir, nativePath,
            resolvedJvmPath, socketPath, renderer)) {
        chdir(currentDirectory);
        gJvmLaunchStarted.store(false);
        return -45;
    }

    // Amethyst/Pojav updates Bionic's own loader search path (not only the process
    // environment), then preloads libjli/libjvm and the remaining JRE modules.
    // This is required for DT_NEEDED dependencies stored in the private JRE tree.
    const std::string searchPath = libraryPath(nativePath, runtimeRoot, resolvedJvmPath);
    setEnv("LD_LIBRARY_PATH", searchPath);
    updateAndroidLoaderLibraryPath(searchPath);

    gJliHandle = dlopen(jliPath.c_str(), RTLD_NOW | RTLD_GLOBAL);
    if (gJliHandle == nullptr) {
        const char* error = dlerror();
        if (error != nullptr) std::fprintf(stderr, "AXIS JLI probe: libjli load failed: %s\n", error);
        chdir(currentDirectory);
        return error == nullptr ? -40 : -41;
    }
    gJvmHandle = dlopen(resolvedJvmPath.c_str(), RTLD_NOW | RTLD_GLOBAL);
    if (gJvmHandle == nullptr) {
        const char* error = dlerror();
        if (error != nullptr) std::fprintf(stderr, "AXIS JLI probe: libjvm load failed: %s\n", error);
        chdir(currentDirectory);
        return -39;
    }
    preloadJreLibraries(runtimeRoot, resolvedJvmPath, jliPath);
    if (!probeOnly) {
        const std::string audioLibrary = nativePath + "/libopenal.so";
        (void) preloadNativeLibrary(audioLibrary, "OpenAL Soft", false);
        const std::string rendererLibrary = renderer == "mobileglues"
                ? nativePath + "/libmobileglues.so" : nativePath + "/libGL.so";
        if (!preloadNativeLibrary(rendererLibrary, renderer.c_str(), true)) {
            chdir(currentDirectory);
            return -46;
        }
    }
    auto launch = reinterpret_cast<JliLaunch>(dlsym(gJliHandle, "JLI_Launch"));
    if (launch == nullptr) {
        const char* error = dlerror();
        if (error != nullptr) std::fprintf(stderr, "AXIS JLI probe: JLI_Launch lookup failed: %s\n", error);
        chdir(currentDirectory);
        return -42;
    }

    std::vector<std::string> argvStorage;
    argvStorage.reserve(arguments.size() + 1);
    argvStorage.emplace_back("java");
    for (auto& argument : arguments) argvStorage.push_back(std::move(argument));
    std::vector<char*> argv;
    argv.reserve(argvStorage.size() + 1);
    for (auto& argument : argvStorage) argv.push_back(argument.data());
    argv.push_back(nullptr);

    const auto version = javaVersion(runtimeRoot);
    const jint result = launch(static_cast<int>(argvStorage.size()), argv.data(),
            0, nullptr, 0, nullptr, version.first.c_str(), version.second.c_str(),
            "java", "java", JNI_FALSE, JNI_TRUE, JNI_FALSE, 0);
    chdir(currentDirectory);
    // libjli/libjvm deliberately remain mapped: the JLI-created VM and LWJGL
    // native modules may still have process-global registrations.
    return result;
}
