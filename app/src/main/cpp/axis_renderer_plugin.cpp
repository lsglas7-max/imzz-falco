#include <jni.h>
#include <EGL/egl.h>
#include <dlfcn.h>

#include <cstdint>
#include <mutex>
#include <string>
#include <thread>

#include "axis_renderer_plugin.h"

namespace {
std::mutex gRendererMutex;
void* gRendererHandle = nullptr;
const AxisRendererPluginV1* gRendererApi = nullptr;
EGLDisplay gDisplay = EGL_NO_DISPLAY;
EGLSurface gSurface = EGL_NO_SURFACE;
EGLContext gContext = EGL_NO_CONTEXT;
std::thread::id gOwnerThread;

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
            default:
                if (character < 0x20) output += ' ';
                else output += static_cast<char>(character);
        }
    }
    return output;
}

jstring makeError(JNIEnv* env, const char* code, const char* message) {
    const std::string value = std::string("{\"ok\":false,\"error\":\"") + escapeJson(code)
            + "\",\"message\":\"" + escapeJson(message) + "\"}";
    return env->NewStringUTF(value.c_str());
}

void closeRendererLocked() {
    if (gRendererApi != nullptr && gRendererApi->shutdown != nullptr) gRendererApi->shutdown();
    gRendererApi = nullptr;
    if (gRendererHandle != nullptr) {
        dlclose(gRendererHandle);
        gRendererHandle = nullptr;
    }
    gDisplay = EGL_NO_DISPLAY;
    gSurface = EGL_NO_SURFACE;
    gContext = EGL_NO_CONTEXT;
    gOwnerThread = std::thread::id();
}

bool onOwnerThread() { return gOwnerThread == std::this_thread::get_id(); }
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_imzyyaxis_launcher_AxisNativeRendererEngine_nativeOpen(JNIEnv* env, jclass,
        jstring pathValue, jstring rendererIdValue, jlong displayValue, jlong surfaceValue,
        jlong contextValue, jint width, jint height) {
    if (pathValue == nullptr || rendererIdValue == nullptr || displayValue == 0 || surfaceValue == 0
            || contextValue == 0 || width < 1 || height < 1) {
        return makeError(env, "invalid_arguments", "Renderer path, ID, EGL handles and positive dimensions are required.");
    }
    const char* path = env->GetStringUTFChars(pathValue, nullptr);
    const char* expectedId = env->GetStringUTFChars(rendererIdValue, nullptr);
    if (path == nullptr || expectedId == nullptr) {
        if (path != nullptr) env->ReleaseStringUTFChars(pathValue, path);
        if (expectedId != nullptr) env->ReleaseStringUTFChars(rendererIdValue, expectedId);
        return makeError(env, "string_conversion_failed", "Could not read renderer module path or ID.");
    }

    std::lock_guard<std::mutex> lock(gRendererMutex);
    if (gRendererHandle != nullptr) {
        env->ReleaseStringUTFChars(pathValue, path);
        env->ReleaseStringUTFChars(rendererIdValue, expectedId);
        return makeError(env, "renderer_already_open", "Close the current renderer before loading another adapter.");
    }

    const EGLDisplay display = reinterpret_cast<EGLDisplay>(static_cast<uintptr_t>(displayValue));
    const EGLSurface surface = reinterpret_cast<EGLSurface>(static_cast<uintptr_t>(surfaceValue));
    const EGLContext context = reinterpret_cast<EGLContext>(static_cast<uintptr_t>(contextValue));
    if (eglGetCurrentDisplay() != display || eglGetCurrentSurface(EGL_DRAW) != surface
            || eglGetCurrentContext() != context) {
        env->ReleaseStringUTFChars(pathValue, path);
        env->ReleaseStringUTFChars(rendererIdValue, expectedId);
        return makeError(env, "egl_context_not_current", "Renderer module must be opened on the thread owning the supplied current EGL context.");
    }

    dlerror();
    void* handle = dlopen(path, RTLD_NOW | RTLD_LOCAL);
    const char* loadError = dlerror();
    env->ReleaseStringUTFChars(pathValue, path);
    if (handle == nullptr) {
        env->ReleaseStringUTFChars(rendererIdValue, expectedId);
        return makeError(env, "renderer_dlopen_failed", loadError == nullptr ? "dlopen failed" : loadError);
    }

    dlerror();
    auto getApi = reinterpret_cast<AxisRendererGetApiV1>(dlsym(handle, AXIS_RENDERER_PLUGIN_ENTRY));
    const char* symbolError = dlerror();
    if (symbolError != nullptr || getApi == nullptr) {
        dlclose(handle);
        env->ReleaseStringUTFChars(rendererIdValue, expectedId);
        return makeError(env, "renderer_entry_missing", "Module does not export axis_renderer_get_api_v1.");
    }

    const AxisRendererPluginV1* api = getApi();
    const std::string requestedId(expectedId);
    const bool valid = api != nullptr && api->abi_version == AXIS_RENDERER_PLUGIN_ABI_V1
            && api->struct_size >= sizeof(AxisRendererPluginV1) && api->renderer_id != nullptr
            && api->initialize != nullptr && api->resize != nullptr && api->render_frame != nullptr
            && api->shutdown != nullptr && requestedId == api->renderer_id;
    env->ReleaseStringUTFChars(rendererIdValue, expectedId);
    if (!valid) {
        dlclose(handle);
        return makeError(env, "renderer_abi_mismatch", "Renderer adapter ABI, ID or required callback is invalid.");
    }

    if (api->initialize(display, surface, context, width, height) == 0) {
        dlclose(handle);
        return makeError(env, "renderer_initialize_failed", "Renderer adapter rejected the current EGL context.");
    }
    gRendererHandle = handle;
    gRendererApi = api;
    gDisplay = display;
    gSurface = surface;
    gContext = context;
    gOwnerThread = std::this_thread::get_id();
    const std::string name = api->display_name == nullptr ? api->renderer_id : api->display_name;
    const std::string json = std::string("{\"ok\":true,\"rendererId\":\"") + escapeJson(api->renderer_id)
            + "\",\"displayName\":\"" + escapeJson(name.c_str()) + "\",\"abiVersion\":1}";
    return env->NewStringUTF(json.c_str());
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_imzyyaxis_launcher_AxisNativeRendererEngine_nativeResize(JNIEnv*, jclass, jint width, jint height) {
    std::lock_guard<std::mutex> lock(gRendererMutex);
    if (gRendererApi == nullptr || !onOwnerThread() || width < 1 || height < 1) return JNI_FALSE;
    if (eglGetCurrentDisplay() != gDisplay || eglGetCurrentSurface(EGL_DRAW) != gSurface
            || eglGetCurrentContext() != gContext) return JNI_FALSE;
    return gRendererApi->resize(width, height) != 0 ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_imzyyaxis_launcher_AxisNativeRendererEngine_nativeRenderFrame(JNIEnv*, jclass, jlong frameTimeNanos) {
    std::lock_guard<std::mutex> lock(gRendererMutex);
    if (gRendererApi == nullptr || !onOwnerThread()) return JNI_FALSE;
    if (eglGetCurrentDisplay() != gDisplay || eglGetCurrentSurface(EGL_DRAW) != gSurface
            || eglGetCurrentContext() != gContext) return JNI_FALSE;
    return gRendererApi->render_frame(static_cast<int64_t>(frameTimeNanos)) != 0 ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT void JNICALL
Java_com_imzyyaxis_launcher_AxisNativeRendererEngine_nativeClose(JNIEnv*, jclass) {
    std::lock_guard<std::mutex> lock(gRendererMutex);
    if (gRendererApi != nullptr && onOwnerThread()) closeRendererLocked();
}
