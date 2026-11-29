#include <jni.h>
#include "axisengine_api.h"

#include <atomic>
#include <cerrno>
#include <chrono>
#include <cstring>
#include <mutex>
#include <fcntl.h>
#include <sys/stat.h>
#include <string>
#include <thread>

#include <sys/socket.h>
#include <sys/un.h>
#include <unistd.h>
#include <poll.h>

namespace {
std::atomic<bool> gServerRunning{false};
std::mutex gServerMutex;
std::thread gServerThread;
int gServerFd = -1;
int gAcceptedFd = -1;
std::string gSocketPath;

std::mutex gClientMutex;
int gClientFd = -1;

std::string fromJava(JNIEnv* env, jstring value) {
    if (value == nullptr) return {};
    const char* chars = env->GetStringUTFChars(value, nullptr);
    if (chars == nullptr) return {};
    std::string result(chars);
    env->ReleaseStringUTFChars(value, chars);
    return result;
}

bool safeSocketPath(const std::string& path) {
    sockaddr_un address{};
    return !path.empty() && path.front() == '/' && path.size() < sizeof(address.sun_path)
            && path.find('\0') == std::string::npos;
}

void setFdCloseOnExec(int fd) {
    if (fd < 0) return;
    const int flags = fcntl(fd, F_GETFD);
    if (flags >= 0) (void) fcntl(fd, F_SETFD, flags | FD_CLOEXEC);
}

void serverLoop() {
    while (gServerRunning.load()) {
        int serverFd;
        {
            std::lock_guard<std::mutex> lock(gServerMutex);
            serverFd = gServerFd;
        }
        if (serverFd < 0) break;
        pollfd waitForClient{serverFd, POLLIN, 0};
        const int ready = poll(&waitForClient, 1, 200);
        if (!gServerRunning.load()) break;
        if (ready <= 0 || !(waitForClient.revents & POLLIN)) continue;

        const int client = accept(serverFd, nullptr, nullptr);
        if (client < 0) {
            if (errno == EINTR) continue;
            if (!gServerRunning.load()) break;
            continue;
        }
        setFdCloseOnExec(client);
        {
            std::lock_guard<std::mutex> lock(gServerMutex);
            gAcceptedFd = client;
        }

        while (gServerRunning.load()) {
            AxisInputEvent event{};
            if (axisengine_wait_game_input(&event, 100)) {
                const ssize_t sent = send(client, &event, sizeof(event), MSG_NOSIGNAL);
                if (sent != static_cast<ssize_t>(sizeof(event))) break;
                continue;
            }
            pollfd peer{client, POLLIN | POLLHUP | POLLERR, 0};
            const int peerStatus = poll(&peer, 1, 0);
            if (peerStatus > 0 && (peer.revents & (POLLHUP | POLLERR | POLLNVAL))) break;
            if (peerStatus > 0 && (peer.revents & POLLIN)) {
                char probe = 0;
                const ssize_t received = recv(client, &probe, sizeof(probe), MSG_PEEK | MSG_DONTWAIT);
                if (received == 0) break;
            }
            if (peerStatus == 0) std::this_thread::sleep_for(std::chrono::milliseconds(5));
        }
        shutdown(client, SHUT_RDWR);
        close(client);
        {
            std::lock_guard<std::mutex> lock(gServerMutex);
            if (gAcceptedFd == client) gAcceptedFd = -1;
        }
    }
    int listener = -1;
    {
        std::lock_guard<std::mutex> lock(gServerMutex);
        if (gServerFd >= 0) listener = gServerFd;
        gServerFd = -1;
    }
    if (listener >= 0) close(listener);
}

void stopServer() {
    std::thread threadToJoin;
    int server = -1;
    int client = -1;
    {
        std::lock_guard<std::mutex> lock(gServerMutex);
        if (!gServerRunning.exchange(false) && !gServerThread.joinable()) return;
        server = gServerFd;
        client = gAcceptedFd;
        if (server >= 0) shutdown(server, SHUT_RDWR);
        if (client >= 0) shutdown(client, SHUT_RDWR);
        if (gServerThread.joinable()) threadToJoin = std::move(gServerThread);
    }
    if (threadToJoin.joinable()) threadToJoin.join();
    // The server thread owns and closes both descriptors. Never close them here:
    // reusing a descriptor between shutdown and join could otherwise close an unrelated file.
    std::string path;
    {
        std::lock_guard<std::mutex> lock(gServerMutex);
        path = gSocketPath;
        gSocketPath.clear();
    }
    if (!path.empty()) unlink(path.c_str());
}

jobjectArray eventToJava(JNIEnv* env, const AxisInputEvent& event) {
    jclass stringClass = env->FindClass("java/lang/String");
    if (stringClass == nullptr) return nullptr;
    jobjectArray values = env->NewObjectArray(8, stringClass, nullptr);
    env->DeleteLocalRef(stringClass);
    if (values == nullptr) return nullptr;
    const std::string fields[] = {
        event.type, event.code, std::to_string(event.x), std::to_string(event.y),
        std::to_string(event.value), std::to_string(event.pointerId),
        std::to_string(event.sequence), std::to_string(event.timestampNs)
    };
    for (jsize index = 0; index < 8; ++index) {
        jstring text = env->NewStringUTF(fields[index].c_str());
        if (text == nullptr) {
            env->DeleteLocalRef(values);
            return nullptr;
        }
        env->SetObjectArrayElement(values, index, text);
        env->DeleteLocalRef(text);
    }
    return values;
}
}  // namespace

extern "C" AXIS_EXPORT bool axisengine_input_ipc_is_listening() {
    return gServerRunning.load();
}

extern "C" AXIS_EXPORT bool axisengine_input_ipc_is_connected() {
    std::lock_guard<std::mutex> lock(gServerMutex);
    return gAcceptedFd >= 0;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_imzyyaxis_launcher_AxisNativeEngine_nativeStartGameInputIpc(JNIEnv* env, jclass, jstring javaPath) {
    const std::string path = fromJava(env, javaPath);
    if (!safeSocketPath(path)) return JNI_FALSE;
    stopServer();

    const int server = socket(AF_UNIX, SOCK_SEQPACKET, 0);
    if (server < 0) return JNI_FALSE;
    sockaddr_un address{};
    address.sun_family = AF_UNIX;
    std::memcpy(address.sun_path, path.c_str(), path.size() + 1);
    unlink(path.c_str());
    if (bind(server, reinterpret_cast<sockaddr*>(&address), sizeof(address)) != 0
            || chmod(path.c_str(), 0600) != 0 || listen(server, 1) != 0) {
        close(server);
        unlink(path.c_str());
        return JNI_FALSE;
    }
    setFdCloseOnExec(server);
    {
        std::lock_guard<std::mutex> lock(gServerMutex);
        gSocketPath = path;
        gServerFd = server;
        gAcceptedFd = -1;
        gServerRunning.store(true);
        gServerThread = std::thread(serverLoop);
    }
    return JNI_TRUE;
}

extern "C" JNIEXPORT void JNICALL
Java_com_imzyyaxis_launcher_AxisNativeEngine_nativeStopGameInputIpc(JNIEnv*, jclass) {
    stopServer();
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_imzyyaxis_launcher_AxisNativeEngine_nativeIsGameInputIpcConnected(JNIEnv*, jclass) {
    std::lock_guard<std::mutex> lock(gServerMutex);
    return gAcceptedFd >= 0 ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_imzyyaxis_runtime_AxisRuntimeBridge_nativeConnectInput(JNIEnv* env, jclass, jstring javaPath) {
    const std::string path = fromJava(env, javaPath);
    if (!safeSocketPath(path)) return JNI_FALSE;
    std::lock_guard<std::mutex> lock(gClientMutex);
    if (gClientFd >= 0) {
        shutdown(gClientFd, SHUT_RDWR);
        close(gClientFd);
        gClientFd = -1;
    }
    const int client = socket(AF_UNIX, SOCK_SEQPACKET, 0);
    if (client < 0) return JNI_FALSE;
    sockaddr_un address{};
    address.sun_family = AF_UNIX;
    std::memcpy(address.sun_path, path.c_str(), path.size() + 1);
    if (connect(client, reinterpret_cast<sockaddr*>(&address), sizeof(address)) != 0) {
        close(client);
        return JNI_FALSE;
    }
    setFdCloseOnExec(client);
    gClientFd = client;
    return JNI_TRUE;
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_imzyyaxis_runtime_AxisRuntimeBridge_nativePollInput(JNIEnv* env, jclass) {
    std::lock_guard<std::mutex> lock(gClientMutex);
    if (gClientFd < 0) return nullptr;
    AxisInputEvent event{};
    const ssize_t received = recv(gClientFd, &event, sizeof(event), MSG_DONTWAIT);
    if (received == -1 && (errno == EAGAIN || errno == EWOULDBLOCK || errno == EINTR)) return nullptr;
    if (received != static_cast<ssize_t>(sizeof(event))) {
        shutdown(gClientFd, SHUT_RDWR);
        close(gClientFd);
        gClientFd = -1;
        return nullptr;
    }
    return eventToJava(env, event);
}

extern "C" JNIEXPORT void JNICALL
Java_com_imzyyaxis_runtime_AxisRuntimeBridge_nativeDisconnectInput(JNIEnv*, jclass) {
    std::lock_guard<std::mutex> lock(gClientMutex);
    if (gClientFd >= 0) {
        shutdown(gClientFd, SHUT_RDWR);
        close(gClientFd);
        gClientFd = -1;
    }
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_imzyyaxis_runtime_AxisRuntimeBridge_nativeInputConnected(JNIEnv*, jclass) {
    std::lock_guard<std::mutex> lock(gClientMutex);
    return gClientFd >= 0 ? JNI_TRUE : JNI_FALSE;
}
