#include <jni.h>
#include <mutex>
#include <string>

#if defined(__ANDROID__)
#include <android/native_window.h>
#include <android/native_window_jni.h>
#else
struct ANativeWindow { int width = 1; int height = 1; };
static void ANativeWindow_release(ANativeWindow*) { }
static int32_t ANativeWindow_getWidth(ANativeWindow* window) { return window == nullptr ? 0 : window->width; }
static int32_t ANativeWindow_getHeight(ANativeWindow* window) { return window == nullptr ? 0 : window->height; }
#endif

namespace {
std::mutex gSurfaceMutex;
ANativeWindow* gGameWindow = nullptr;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_imzyyaxis_launcher_AxisNativeEngine_nativeSetGameSurface(JNIEnv* env, jclass, jobject surface) {
    if (surface == nullptr) return JNI_FALSE;
#if defined(__ANDROID__)
    ANativeWindow* next = ANativeWindow_fromSurface(env, surface);
    if (next == nullptr || ANativeWindow_getWidth(next) < 1 || ANativeWindow_getHeight(next) < 1) {
        if (next != nullptr) ANativeWindow_release(next);
        return JNI_FALSE;
    }
    std::lock_guard<std::mutex> lock(gSurfaceMutex);
    ANativeWindow* previous = gGameWindow;
    gGameWindow = next;
    if (previous != nullptr) ANativeWindow_release(previous);
    return JNI_TRUE;
#else
    (void) env;
    return JNI_FALSE;
#endif
}

extern "C" JNIEXPORT void JNICALL
Java_com_imzyyaxis_launcher_AxisNativeEngine_nativeClearGameSurface(JNIEnv*, jclass) {
    std::lock_guard<std::mutex> lock(gSurfaceMutex);
    ANativeWindow* previous = gGameWindow;
    gGameWindow = nullptr;
    if (previous != nullptr) ANativeWindow_release(previous);
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_imzyyaxis_launcher_AxisNativeEngine_nativeGetGameSurfaceStatus(JNIEnv* env, jclass) {
    std::lock_guard<std::mutex> lock(gSurfaceMutex);
    const bool ready = gGameWindow != nullptr;
    const int width = ready ? ANativeWindow_getWidth(gGameWindow) : 0;
    const int height = ready ? ANativeWindow_getHeight(gGameWindow) : 0;
    const std::string json = std::string("{\"ok\":true,\"surfaceReady\":")
            + (ready ? "true" : "false") + ",\"nativeWindow\":"
            + (ready ? "true" : "false") + ",\"width\":" + std::to_string(width)
            + ",\"height\":" + std::to_string(height) + "}";
    return env->NewStringUTF(json.c_str());
}
