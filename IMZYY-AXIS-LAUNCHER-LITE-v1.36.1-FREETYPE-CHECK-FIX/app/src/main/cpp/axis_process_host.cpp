#include <jni.h>

#include "axis_renderer_selection.h"

#include <algorithm>
#include <cerrno>
#include <csignal>
#include <cstdlib>
#include <cstring>
#include <mutex>
#include <string>
#include <unordered_set>
#include <vector>

#include <fcntl.h>
#include <sys/types.h>
#include <sys/stat.h>
#include <sys/wait.h>
#include <unistd.h>
#if defined(__ANDROID__)
#include <sys/prctl.h>
#endif

extern char** environ;

namespace {
std::mutex gProcessMutex;
std::unordered_set<pid_t> gOwnedProcesses;

std::string fromJava(JNIEnv* env, jstring value) {
    if (value == nullptr) return {};
    const char* chars = env->GetStringUTFChars(value, nullptr);
    if (chars == nullptr) return {};
    std::string result(chars);
    env->ReleaseStringUTFChars(value, chars);
    return result;
}

std::vector<std::string> readStringArray(JNIEnv* env, jobjectArray values, bool* valid) {
    std::vector<std::string> result;
    *valid = true;
    if (values == nullptr) return result;
    const jsize length = env->GetArrayLength(values);
    if (length < 0 || length > 1024) {
        *valid = false;
        return result;
    }
    result.reserve(static_cast<std::size_t>(length));
    for (jsize index = 0; index < length; ++index) {
        auto item = static_cast<jstring>(env->GetObjectArrayElement(values, index));
        if (item == nullptr) {
            *valid = false;
            return {};
        }
        result.push_back(fromJava(env, item));
        env->DeleteLocalRef(item);
        if (result.back().size() > 32768 || result.back().find('\0') != std::string::npos) {
            *valid = false;
            return {};
        }
    }
    return result;
}

bool isSafeAbsolutePath(const std::string& path) {
    return !path.empty() && path.front() == '/' && path.size() < 4096
            && path.find('\0') == std::string::npos;
}

std::string joinLibraryPath(const std::string& nativePath, const std::string& runtimeHome) {
    std::string result = nativePath;
    const std::string candidates[] = {
        runtimeHome + "/lib/server", runtimeHome + "/lib", runtimeHome + "/lib/aarch64/server",
        runtimeHome + "/lib/aarch64"
    };
    for (const auto& candidate : candidates) {
        if (!candidate.empty()) {
            if (!result.empty()) result += ':';
            result += candidate;
        }
    }
    return result;
}

void putEnvironment(std::vector<std::string>* environment, const std::string& key, const std::string& value) {
    const std::string prefix = key + '=';
    for (auto& entry : *environment) {
        if (entry.compare(0, prefix.size(), prefix) == 0) {
            entry = prefix + value;
            return;
        }
    }
    environment->push_back(prefix + value);
}

std::string rendererPreference(const std::vector<std::string>& arguments) {
    static const std::string prefix = "-Daxis.launch.rendererPreference=";
    for (const std::string& argument : arguments) {
        if (argument.compare(0, prefix.size(), prefix) != 0) continue;
        const std::string value = argument.substr(prefix.size());
        return value;
    }
    return "auto";
}


void childReportExecFailure(int pipeFd, int errorCode) {
    const int failure = errorCode > 0 ? errorCode : EIO;
    const char* bytes = reinterpret_cast<const char*>(&failure);
    size_t remaining = sizeof(failure);
    while (remaining > 0) {
        const ssize_t written = write(pipeFd, bytes + (sizeof(failure) - remaining), remaining);
        if (written > 0) {
            remaining -= static_cast<size_t>(written);
        } else if (written < 0 && errno == EINTR) {
            continue;
        } else {
            break;
        }
    }
    _exit(127);
}

bool ensurePrivateDirectory(const std::string& path) {
    if (mkdir(path.c_str(), 0700) == 0 || errno == EEXIST) {
        struct stat info{};
        return stat(path.c_str(), &info) == 0 && S_ISDIR(info.st_mode);
    }
    return false;
}

std::vector<std::string> buildEnvironment(const std::string& home, const std::string& work,
        const std::string& nativePath, const std::string& inputSocket,
        const std::string& renderer) {
    std::vector<std::string> result;
    const std::string overridden[] = {"JAVA_HOME=", "HOME=", "TMPDIR=", "LD_LIBRARY_PATH=", "PATH=",
        "AXIS_INPUT_SOCKET=", "AXIS_NATIVE_LIBRARY=", "AXIS_RENDERER_BACKEND=", "AXIS_RENDERER_LIBRARY=",
        "MG_DIR_PATH=", "MG_COUNT_LAUNCH=", "AMETHYST_RENDERER=", "POJAV_NATIVEDIR=",
        "POJAVEXEC_EGL=", "POJAV_RENDERER=", "LIBGL_EGL=", "LIBGL_ES=", "LIBGL_GLES=",
        "SDL_OPENGL_LIBRARY=", "SDL_EGL_LIBRARY=", "AXIS_RENDERER_EGL_LIBRARY="};
    for (char** item = environ; item != nullptr && *item != nullptr; ++item) {
        const std::string entry(*item);
        bool replace = false;
        for (const auto& prefix : overridden) {
            if (entry.compare(0, prefix.size(), prefix) == 0) {
                replace = true;
                break;
            }
        }
        if (!replace) result.push_back(entry);
    }
    putEnvironment(&result, "JAVA_HOME", home);
    putEnvironment(&result, "HOME", work);
    putEnvironment(&result, "TMPDIR", work);
    putEnvironment(&result, "LD_LIBRARY_PATH", joinLibraryPath(nativePath, home));
    putEnvironment(&result, "PATH", home + "/bin:/system/bin:/system/xbin");
    if (!inputSocket.empty()) putEnvironment(&result, "AXIS_INPUT_SOCKET", inputSocket);
    if (!nativePath.empty()) {
        putEnvironment(&result, "AXIS_NATIVE_LIBRARY", nativePath + "/libaxisengine.so");
        putEnvironment(&result, "POJAV_NATIVEDIR", nativePath);
    }

    // The caller resolves "auto" once through axis::resolveRenderer(). This
    // method only configures that exact backend; it never substitutes another.
    if (renderer == "mobileglues") {
        const std::string library = nativePath + "/libmobileglues.so";
        const std::string configDir = work + "/.config/MobileGlues";
        if (ensurePrivateDirectory(work + "/.config") && ensurePrivateDirectory(configDir)) {
            putEnvironment(&result, "AXIS_RENDERER_BACKEND", "mobileglues");
            putEnvironment(&result, "AXIS_RENDERER_LIBRARY", library);
            putEnvironment(&result, "MG_DIR_PATH", configDir);
            putEnvironment(&result, "MG_COUNT_LAUNCH", "1");
            putEnvironment(&result, "AMETHYST_RENDERER", "opengles_mobileglues");
            putEnvironment(&result, "POJAVEXEC_EGL", "libmobileglues.so");
            putEnvironment(&result, "LIBGL_ES", "3");
            putEnvironment(&result, "SDL_OPENGL_LIBRARY", library);
            putEnvironment(&result, "SDL_EGL_LIBRARY", library);
        }
    } else if (renderer == "gl4es") {
        const std::string library = nativePath + "/libGL.so";
        putEnvironment(&result, "AXIS_RENDERER_BACKEND", "gl4es");
        putEnvironment(&result, "AXIS_RENDERER_LIBRARY", library);
        putEnvironment(&result, "AMETHYST_RENDERER", "opengles2");
        putEnvironment(&result, "LIBGL_ES", "2");
        putEnvironment(&result, "SDL_OPENGL_LIBRARY", library);
        // GL4ES is the GL implementation, not an EGL implementation.
    }
    return result;
}

}  // namespace

extern "C" JNIEXPORT jint JNICALL
Java_com_imzyyaxis_launcher_AxisNativeEngine_nativeSpawnJvmProcess(
        JNIEnv* env, jclass, jstring javaLinker, jstring javaBinary, jstring runtimeHome,
        jstring workingDirectory, jstring nativeLibraryPath, jstring logPath, jstring inputSocketPath,
        jobjectArray javaArguments) {
    const std::string linker = fromJava(env, javaLinker);
    const std::string java = fromJava(env, javaBinary);
    const std::string home = fromJava(env, runtimeHome);
    const std::string work = fromJava(env, workingDirectory);
    const std::string nativePath = fromJava(env, nativeLibraryPath);
    const std::string log = fromJava(env, logPath);
    const std::string inputSocket = fromJava(env, inputSocketPath);
    bool argumentsValid = false;
    const std::vector<std::string> arguments = readStringArray(env, javaArguments, &argumentsValid);

    if (!argumentsValid || !isSafeAbsolutePath(java) || !isSafeAbsolutePath(home)
            || !isSafeAbsolutePath(work) || (!linker.empty() && !isSafeAbsolutePath(linker))
            || (!nativePath.empty() && !isSafeAbsolutePath(nativePath))
            || (!log.empty() && !isSafeAbsolutePath(log))
            || (!inputSocket.empty() && !isSafeAbsolutePath(inputSocket))) {
        return -EINVAL;
    }
    if (!linker.empty() && linker != "/system/bin/linker64") return -EPERM;

    // Preserve precise startup diagnostics: a missing Java executable must be
    // reported as ENOENT before the renderer gate can reject the launch.
    const std::string executable = linker.empty() ? java : linker;
    if (access(executable.c_str(), X_OK) != 0) return -errno;

    // Build argv/envp and open the log before fork. The child branch then uses
    // only async-signal-safe operations before execve, avoiding allocator and
    // stdio locks inherited from the multi-threaded Android ART process.
    std::vector<std::string> argvStorage;
    argvStorage.reserve(arguments.size() + 2);
    if (linker.empty()) argvStorage.push_back(java);
    else {
        argvStorage.push_back(linker);
        argvStorage.push_back(java);
    }
    for (const auto& argument : arguments) argvStorage.push_back(argument);
    std::vector<char*> argv;
    argv.reserve(argvStorage.size() + 1);
    for (auto& argument : argvStorage) argv.push_back(const_cast<char*>(argument.c_str()));
    argv.push_back(nullptr);

    const std::string requestedRenderer = rendererPreference(arguments);
    const std::string renderer = axis::resolveRenderer(requestedRenderer, nativePath);
    if (renderer.empty()) return -ENODEV;
    const std::vector<std::string> environmentStorage = buildEnvironment(home, work, nativePath, inputSocket, renderer);
    std::vector<char*> environment;
    environment.reserve(environmentStorage.size() + 1);
    for (const auto& entry : environmentStorage) environment.push_back(const_cast<char*>(entry.c_str()));
    environment.push_back(nullptr);

    int logFd = -1;
    if (!log.empty()) {
        logFd = open(log.c_str(), O_WRONLY | O_CREAT | O_TRUNC | O_CLOEXEC, 0600);
        if (logFd < 0) return -errno;
    }

    // CLOEXEC handshake: the parent does not report a launched child until the
    // child has successfully execve'd linker64/java. Failed chdir/dup2/execve
    // returns the originating errno synchronously instead of a misleading PID.
    int execPipe[2] = {-1, -1};
    if (pipe(execPipe) != 0) {
        const int error = errno;
        if (logFd >= 0) close(logFd);
        return -error;
    }
    if (fcntl(execPipe[1], F_SETFD, FD_CLOEXEC) != 0) {
        const int error = errno;
        close(execPipe[0]);
        close(execPipe[1]);
        if (logFd >= 0) close(logFd);
        return -error;
    }

    const pid_t parentPid = getpid();
    const pid_t child = fork();
    if (child < 0) {
        const int error = errno;
        close(execPipe[0]);
        close(execPipe[1]);
        if (logFd >= 0) close(logFd);
        return -error;
    }
    if (child == 0) {
        close(execPipe[0]);
#if defined(__ANDROID__)
        (void) prctl(PR_SET_PDEATHSIG, SIGKILL);
#endif
        if (getppid() != parentPid) childReportExecFailure(execPipe[1], ECHILD);
        (void) setpgid(0, 0);
        if (chdir(work.c_str()) != 0) childReportExecFailure(execPipe[1], errno);
        if (logFd >= 0) {
            if (dup2(logFd, STDOUT_FILENO) < 0 || dup2(logFd, STDERR_FILENO) < 0) {
                childReportExecFailure(execPipe[1], errno);
            }
            if (logFd > STDERR_FILENO) close(logFd);
        }
        if (linker.empty()) execve(java.c_str(), argv.data(), environment.data());
        else execve(linker.c_str(), argv.data(), environment.data());
        childReportExecFailure(execPipe[1], errno);
    }

    close(execPipe[1]);
    if (logFd >= 0) close(logFd);
    int execFailure = 0;
    int handshakeReadError = 0;
    size_t received = 0;
    while (received < sizeof(execFailure)) {
        const ssize_t count = read(execPipe[0],
                reinterpret_cast<char*>(&execFailure) + received, sizeof(execFailure) - received);
        if (count == 0) break;
        if (count < 0 && errno == EINTR) continue;
        if (count < 0) {
            handshakeReadError = errno;
            break;
        }
        received += static_cast<size_t>(count);
    }
    close(execPipe[0]);
    if (received > 0 || handshakeReadError != 0) {
        // A broken handshake must never leave an untracked child behind. This
        // path also handles a rare parent-side pipe read error after execve.
        (void) kill(-child, SIGKILL);
        (void) kill(child, SIGKILL);
        int childStatus = 0;
        while (waitpid(child, &childStatus, 0) < 0 && errno == EINTR) { }
        const int failure = handshakeReadError > 0 ? handshakeReadError
                : execFailure > 0 ? execFailure : EIO;
        return -failure;
    }
    (void) setpgid(child, child);
    {
        std::lock_guard<std::mutex> lock(gProcessMutex);
        gOwnedProcesses.insert(child);
    }
    return static_cast<jint>(child);
}

extern "C" JNIEXPORT jint JNICALL
Java_com_imzyyaxis_launcher_AxisNativeEngine_nativeWaitJvmProcess(JNIEnv*, jclass, jint processId) {
    const pid_t pid = static_cast<pid_t>(processId);
    {
        std::lock_guard<std::mutex> lock(gProcessMutex);
        if (gOwnedProcesses.find(pid) == gOwnedProcesses.end()) return -ECHILD;
    }
    int status = 0;
    pid_t result;
    do {
        result = waitpid(pid, &status, 0);
    } while (result < 0 && errno == EINTR);
    {
        std::lock_guard<std::mutex> lock(gProcessMutex);
        gOwnedProcesses.erase(pid);
    }
    if (result < 0) return -errno;
    if (WIFEXITED(status)) return WEXITSTATUS(status);
    if (WIFSIGNALED(status)) return 128 + WTERMSIG(status);
    return -ECHILD;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_imzyyaxis_launcher_AxisNativeEngine_nativeSignalJvmProcess(JNIEnv*, jclass, jint processId, jboolean force) {
    const pid_t pid = static_cast<pid_t>(processId);
    {
        std::lock_guard<std::mutex> lock(gProcessMutex);
        if (gOwnedProcesses.find(pid) == gOwnedProcesses.end()) return JNI_FALSE;
    }
    const int signal = force == JNI_TRUE ? SIGKILL : SIGTERM;
    return kill(-pid, signal) == 0 || kill(pid, signal) == 0 ? JNI_TRUE : JNI_FALSE;
}
