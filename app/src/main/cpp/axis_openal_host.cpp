#include <jni.h>
#include <AL/al.h>
#include <AL/alc.h>

#include <mutex>
#include <string>

namespace {
std::mutex gAudioMutex;
ALCdevice* gAudioDevice = nullptr;
ALCcontext* gAudioContext = nullptr;

void closeAudioLocked() {
    if (gAudioContext != nullptr) {
        alcMakeContextCurrent(nullptr);
        alcDestroyContext(gAudioContext);
        gAudioContext = nullptr;
    }
    if (gAudioDevice != nullptr) {
        alcCloseDevice(gAudioDevice);
        gAudioDevice = nullptr;
    }
}

std::string escapeJson(const char* raw) {
    const std::string input = raw == nullptr ? "" : raw;
    std::string output;
    output.reserve(input.size() + 8);
    for (const unsigned char character : input) {
        switch (character) {
            case '\\': output += "\\\\"; break;
            case '"': output += "\\\""; break;
            case '\n': output += "\\n"; break;
            case '\r': output += "\\r"; break;
            case '\t': output += "\\t"; break;
            default: if (character < 0x20) output += ' '; else output += static_cast<char>(character);
        }
    }
    return output;
}

std::string audioStatusLocked() {
    const bool ready = gAudioDevice != nullptr && gAudioContext != nullptr;
    const ALCchar* deviceName = ready ? alcGetString(gAudioDevice, ALC_DEVICE_SPECIFIER) : nullptr;
    const ALchar* version = ready ? alGetString(AL_VERSION) : nullptr;
    return std::string("{\"ok\":true,\"open\":") + (ready ? "true" : "false")
            + ",\"device\":\"" + escapeJson(deviceName)
            + "\",\"version\":\"" + escapeJson(version) + "\"}";
}
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_imzyyaxis_runtime_AxisRuntimeBridge_nativeOpenAudio(JNIEnv* env, jclass) {
    std::lock_guard<std::mutex> lock(gAudioMutex);
    if (gAudioDevice == nullptr) {
        gAudioDevice = alcOpenDevice(nullptr);
        if (gAudioDevice == nullptr) {
            return env->NewStringUTF("{\"ok\":false,\"error\":\"openal_device_unavailable\",\"message\":\"OpenAL Soft could not open an Android audio device.\"}");
        }
        gAudioContext = alcCreateContext(gAudioDevice, nullptr);
        if (gAudioContext == nullptr || alcMakeContextCurrent(gAudioContext) == ALC_FALSE) {
            closeAudioLocked();
            return env->NewStringUTF("{\"ok\":false,\"error\":\"openal_context_failed\",\"message\":\"OpenAL Soft could not create or activate an audio context.\"}");
        }
    }
    const std::string status = audioStatusLocked();
    return env->NewStringUTF(status.c_str());
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_imzyyaxis_runtime_AxisRuntimeBridge_nativeAudioStatus(JNIEnv* env, jclass) {
    std::lock_guard<std::mutex> lock(gAudioMutex);
    const std::string status = audioStatusLocked();
    return env->NewStringUTF(status.c_str());
}

extern "C" JNIEXPORT void JNICALL
Java_com_imzyyaxis_runtime_AxisRuntimeBridge_nativeCloseAudio(JNIEnv*, jclass) {
    std::lock_guard<std::mutex> lock(gAudioMutex);
    closeAudioLocked();
}
