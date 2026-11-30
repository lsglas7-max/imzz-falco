#include <jni.h>

#include "axis_renderer_selection.h"

#include <dlfcn.h>
#include <fcntl.h>
#include <unistd.h>

#include <algorithm>
#include <atomic>
#include <cerrno>
#include <cstdlib>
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

std::string libraryPath(const std::string& nativePath, const std::string& runtimeRoot) {
    std::string result = nativePath;
    const std::string candidates[] = {
        runtimeRoot + "/lib/server", runtimeRoot + "/lib/jli", runtimeRoot + "/lib",
        runtimeRoot + "/lib/aarch64/server", runtimeRoot + "/lib/aarch64"
    };
    for (const auto& path : candidates) {
        if (!path.empty()) {
            if (!result.empty()) result += ':';
            result += path;
        }
    }
    return result;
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
        const std::string& nativePath, const std::string& socket, const std::string& renderer) {
    setEnv("JAVA_HOME", root);
    setEnv("HOME", work);
    setEnv("TMPDIR", work);
    setEnv("PATH", root + "/bin:/system/bin:/system/xbin");
    setEnv("LD_LIBRARY_PATH", libraryPath(nativePath, root));
    setEnv("AXIS_NATIVE_LIBRARY", nativePath + "/libaxisengine.so");
    setEnv("AXIS_INPUT_SOCKET", socket);
    setEnv("ALSOFT_DRIVERS", "opensl");
    setEnv("ALSOFT_LOGLEVEL", "0");
    clearRendererEnv();
    setEnv("AXIS_RENDERER_BACKEND", renderer);
    setEnv("POJAV_NATIVEDIR", nativePath);
    if (renderer == "mobileglues") {
        const std::string graphicsLibrary = nativePath + "/libmobileglues.so";
        const std::string configRoot = work + "/.config";
        const std::string configDir = configRoot + "/MobileGlues";
        if (!ensurePrivateDirectory(configRoot) || !ensurePrivateDirectory(configDir)) return false;
        setEnv("AXIS_RENDERER_LIBRARY", graphicsLibrary);
        setEnv("AMETHYST_RENDERER", "opengles_mobileglues");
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
        setEnv("LIBGL_ES", "2");
        setEnv("SDL_OPENGL_LIBRARY", graphicsLibrary);
        // GL4ES does not provide EGL. Let libpojavexec use the system EGL bridge.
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

    const std::string renderer = axis::resolveRenderer(requestedRenderer, nativePath);
    if (renderer != "mobileglues" && renderer != "gl4es") {
        chdir(currentDirectory);
        gJvmLaunchStarted.store(false);
        return -44;
    }
    if (!configureEnvironment(runtimeRoot, workDir, nativePath, socketPath, renderer)) {
        chdir(currentDirectory);
        gJvmLaunchStarted.store(false);
        return -45;
    }

    FdRedirect logRedirect(logPath);
    void* jvmHandle = nullptr;
    const std::string jvmCandidates[] = {
        runtimeRoot + "/lib/server/libjvm.so", runtimeRoot + "/lib/aarch64/server/libjvm.so"
    };
    for (const auto& candidate : jvmCandidates) {
        if (access(candidate.c_str(), R_OK) == 0) {
            jvmHandle = dlopen(candidate.c_str(), RTLD_NOW | RTLD_GLOBAL);
            if (jvmHandle != nullptr) break;
        }
    }

    if (jvmHandle == nullptr) {
        (void) dlerror();
        chdir(currentDirectory);
        return -39;
    }
    gJliHandle = dlopen(jliPath.c_str(), RTLD_NOW | RTLD_GLOBAL);
    if (gJliHandle == nullptr) {
        const char* error = dlerror();
        if (jvmHandle != nullptr) dlclose(jvmHandle);
        chdir(currentDirectory);
        return error == nullptr ? -40 : -41;
    }
    auto launch = reinterpret_cast<JliLaunch>(dlsym(gJliHandle, "JLI_Launch"));
    if (launch == nullptr) {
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
