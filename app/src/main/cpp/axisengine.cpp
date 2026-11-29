#include <jni.h>
#include <elf.h>
#include <sys/stat.h>
#include <cstdio>
#include <cstdint>
#include <cstring>
#include <string>
#include <vector>
#include <algorithm>
#include <cmath>
#include <climits>
#include <sstream>
#include "axisengine_api.h"

namespace {

AxisInputRouter gInputRouter;

std::string escapeJson(const char* input);

bool readAt(FILE* file, long fileSize, uint64_t offset, void* target, size_t length) {
    if (offset > static_cast<uint64_t>(fileSize) || length > static_cast<uint64_t>(fileSize) - offset) return false;
    if (offset > static_cast<uint64_t>(LONG_MAX)) return false;
    return std::fseek(file, static_cast<long>(offset), SEEK_SET) == 0
            && std::fread(target, 1, length, file) == length;
}

std::string inspectElf(const char* path, bool requireJvmSymbol) {
    if (path == nullptr || path[0] == '\0') return "{\"ok\":false,\"error\":\"empty_path\"}";
    FILE* file = std::fopen(path, "rb");
    if (!file) return "{\"ok\":false,\"error\":\"file_not_readable\"}";
    if (std::fseek(file, 0, SEEK_END) != 0) {
        std::fclose(file);
        return "{\"ok\":false,\"error\":\"seek_failed\"}";
    }
    const long fileSize = std::ftell(file);
    if (fileSize < static_cast<long>(sizeof(Elf64_Ehdr))) {
        std::fclose(file);
        return "{\"ok\":false,\"error\":\"file_too_small\"}";
    }

    Elf64_Ehdr header{};
    const bool headerRead = readAt(file, fileSize, 0, &header, sizeof(header));
    if (!headerRead || std::memcmp(header.e_ident, ELFMAG, SELFMAG) != 0
            || header.e_ident[EI_CLASS] != ELFCLASS64 || header.e_ident[EI_DATA] != ELFDATA2LSB) {
        std::fclose(file);
        return "{\"ok\":false,\"error\":\"not_elf64_little_endian\"}";
    }
    if (header.e_machine != EM_AARCH64) {
        std::fclose(file);
        return "{\"ok\":false,\"error\":\"not_aarch64\",\"machine\":" + std::to_string(header.e_machine) + "}";
    }

    std::string interpreter;
    if (header.e_phentsize == sizeof(Elf64_Phdr) && header.e_phnum > 0 && header.e_phnum <= 8192) {
        std::vector<Elf64_Phdr> programHeaders(header.e_phnum);
        if (readAt(file, fileSize, header.e_phoff, programHeaders.data(), programHeaders.size() * sizeof(Elf64_Phdr))) {
            for (const Elf64_Phdr& program : programHeaders) {
                if (program.p_type != PT_INTERP || program.p_filesz == 0 || program.p_filesz > 512) continue;
                std::vector<char> name(static_cast<size_t>(program.p_filesz) + 1, '\0');
                if (readAt(file, fileSize, program.p_offset, name.data(), static_cast<size_t>(program.p_filesz))) {
                    const auto terminator = std::find(name.begin(), name.end(), '\0');
                    if (terminator != name.end()) interpreter.assign(name.begin(), terminator);
                }
                break;
            }
        }
    }

    bool exportsCreateVm = false;
    bool exportsJliLaunch = false;
    bool sectionTableValid = header.e_shentsize == sizeof(Elf64_Shdr)
            && header.e_shnum > 0 && header.e_shnum <= 8192;
    if (sectionTableValid) {
        std::vector<Elf64_Shdr> sections(header.e_shnum);
        sectionTableValid = readAt(file, fileSize, header.e_shoff, sections.data(), sections.size() * sizeof(Elf64_Shdr));
        if (sectionTableValid) {
            for (const Elf64_Shdr& section : sections) {
                if (section.sh_type != SHT_DYNSYM || section.sh_link >= sections.size()
                        || section.sh_entsize != sizeof(Elf64_Sym)) continue;
                const Elf64_Shdr& strings = sections[section.sh_link];
                if (strings.sh_size == 0 || strings.sh_size > 32U * 1024U * 1024U) continue;
                std::vector<char> stringTable(static_cast<size_t>(strings.sh_size));
                if (!readAt(file, fileSize, strings.sh_offset, stringTable.data(), stringTable.size())) continue;
                const uint64_t symbolCount = section.sh_size / sizeof(Elf64_Sym);
                if (symbolCount > 2'000'000) continue;
                for (uint64_t index = 0; index < symbolCount; ++index) {
                    Elf64_Sym symbol{};
                    const uint64_t symbolOffset = section.sh_offset + index * sizeof(Elf64_Sym);
                    if (!readAt(file, fileSize, symbolOffset, &symbol, sizeof(symbol))) break;
                    if (symbol.st_name >= stringTable.size() || symbol.st_shndx == SHN_UNDEF) continue;
                    const char* name = stringTable.data() + symbol.st_name;
                    const size_t remaining = stringTable.size() - symbol.st_name;
                    if (std::memchr(name, '\0', remaining) == nullptr) continue;
                    if (std::strcmp(name, "JNI_CreateJavaVM") == 0) exportsCreateVm = true;
                    if (std::strcmp(name, "JLI_Launch") == 0) exportsJliLaunch = true;
                    if (exportsCreateVm && exportsJliLaunch) break;
                }
                if (exportsCreateVm && exportsJliLaunch) break;
            }
        }
    }
    std::fclose(file);

    std::string json = "{\"ok\":true,\"elf64\":true,\"architecture\":\"aarch64\",\"fileSize\":"
            + std::to_string(fileSize) + ",\"interpreter\":\"" + escapeJson(interpreter.c_str())
            + "\",\"jniCreateJavaVmExport\":"
            + (exportsCreateVm ? "true" : "false") + ",\"jliLaunchExport\":"
            + (exportsJliLaunch ? "true" : "false") + ",\"symbolTableReadable\":"
            + (sectionTableValid ? "true" : "false");
    if (requireJvmSymbol && !exportsCreateVm) json += ",\"warning\":\"JNI_CreateJavaVM export not found in readable dynamic symbol table\"";
    json += "}";
    return json;
}

jstring toJavaString(JNIEnv* env, const std::string& value) {
    return env->NewStringUTF(value.c_str());
}

std::string escapeJson(const char* input) {
    std::string output;
    if (input == nullptr) return output;
    for (const unsigned char character : std::string(input)) {
        switch (character) {
            case '\\': output += "\\\\"; break;
            case '"': output += "\\\""; break;
            case '\b': output += "\\b"; break;
            case '\f': output += "\\f"; break;
            case '\n': output += "\\n"; break;
            case '\r': output += "\\r"; break;
            case '\t': output += "\\t"; break;
            default:
                if (character < 0x20) output += "\\u00" + std::string(1, "0123456789abcdef"[character >> 4]) + "0123456789abcdef"[character & 0x0f];
                else output += static_cast<char>(character);
        }
    }
    return output;
}

}  // namespace


extern "C" AXIS_EXPORT bool axisengine_set_game_host_attached(bool attached, const char* sessionId) {
    if (!attached) {
        gInputRouter.detach();
        return true;
    }
    return sessionId != nullptr && gInputRouter.attach(sessionId);
}

extern "C" AXIS_EXPORT bool axisengine_poll_game_input(AxisInputEvent* event) {
    return gInputRouter.poll(event);
}

extern "C" AXIS_EXPORT std::size_t axisengine_pending_game_input() {
    return gInputRouter.pending();
}

extern "C" AXIS_EXPORT std::size_t axisengine_release_all_game_input() {
    return gInputRouter.releaseAll();
}

extern "C" AXIS_EXPORT bool axisengine_wait_game_input(AxisInputEvent* event, uint32_t timeoutMs) {
    return gInputRouter.waitPoll(event, timeoutMs);
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_imzyyaxis_launcher_AxisNativeEngine_nativeBridgeInfo(JNIEnv* env, jclass) {
#if defined(__aarch64__)
    const char* abi = "arm64-v8a";
#elif defined(__arm__)
    const char* abi = "armeabi-v7a";
#elif defined(__x86_64__)
    const char* abi = "x86_64";
#else
    const char* abi = "unknown";
#endif
    return toJavaString(env, std::string("{\"loaded\":true,\"version\":3,\"abi\":\"") + abi
            + "\",\"role\":\"ELF-inspector-and-native-game-input-queue\"}");
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_imzyyaxis_launcher_AxisNativeEngine_nativeInspectElf(JNIEnv* env, jclass, jstring javaPath, jboolean requireJvmSymbol) {
    if (javaPath == nullptr) return toJavaString(env, "{\"ok\":false,\"error\":\"null_path\"}");
    const char* path = env->GetStringUTFChars(javaPath, nullptr);
    if (!path) return toJavaString(env, "{\"ok\":false,\"error\":\"path_conversion_failed\"}");
    std::string result = inspectElf(path, requireJvmSymbol == JNI_TRUE);
    env->ReleaseStringUTFChars(javaPath, path);
    return toJavaString(env, result);
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_imzyyaxis_launcher_AxisNativeEngine_nativeGetGameInputStatus(JNIEnv* env, jclass) {
    const bool attached = gInputRouter.isAttached();
    const bool ipcListening = axisengine_input_ipc_is_listening();
    const bool childConnected = axisengine_input_ipc_is_connected();
    const bool inputConnected = attached && childConnected;
    const std::size_t pending = gInputRouter.pending();
    const std::string json = std::string("{\"ok\":true,\"nativeRouterReady\":true,\"gameHostAttached\":")
            + (attached ? "true" : "false") + ",\"inputIpcListening\":"
            + (ipcListening ? "true" : "false") + ",\"childIpcConnected\":"
            + (childConnected ? "true" : "false") + ",\"gameInputConnected\":"
            + (inputConnected ? "true" : "false") + ",\"queuedEvents\":" + std::to_string(pending)
            + ",\"queueCapacity\":" + std::to_string(AxisInputRouter::kCapacity)
            + ",\"message\":\""
            + (inputConnected ? "Child JVM telah tersambung ke input IPC AXIS."
                : attached ? "Antrean input terpasang; menunggu child JVM menyambung ke socket IPC."
                : "Native input queue siap; belum ada sesi game yang dilampirkan.")
            + "\"}";
    return toJavaString(env, json);
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_imzyyaxis_launcher_AxisNativeEngine_nativeAttachGameHost(JNIEnv* env, jclass, jstring javaSessionId) {
    if (javaSessionId == nullptr) return JNI_FALSE;
    const char* sessionId = env->GetStringUTFChars(javaSessionId, nullptr);
    if (sessionId == nullptr) return JNI_FALSE;
    const bool attached = gInputRouter.attach(sessionId);
    env->ReleaseStringUTFChars(javaSessionId, sessionId);
    return attached ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT void JNICALL
Java_com_imzyyaxis_launcher_AxisNativeEngine_nativeDetachGameHost(JNIEnv*, jclass) {
    gInputRouter.detach();
}

extern "C" JNIEXPORT jint JNICALL
Java_com_imzyyaxis_launcher_AxisNativeEngine_nativeReleaseAllGameInput(JNIEnv*, jclass) {
    const std::size_t released = gInputRouter.releaseAll();
    return static_cast<jint>(released);
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_imzyyaxis_launcher_AxisNativeEngine_nativePollGameInput(JNIEnv* env, jclass, jint maxEvents) {
    const jint bounded = std::max<jint>(0, std::min<jint>(maxEvents, static_cast<jint>(AxisInputRouter::kCapacity)));
    std::ostringstream json;
    json << "[";
    bool first = true;
    for (jint index = 0; index < bounded; ++index) {
        AxisInputEvent event{};
        if (!gInputRouter.poll(&event)) break;
        if (!first) json << ",";
        first = false;
        json << "{\"type\":\"" << escapeJson(event.type) << "\",\"code\":\"" << escapeJson(event.code)
             << "\",\"x\":" << event.x << ",\"y\":" << event.y
             << ",\"value\":" << event.value << ",\"pointerId\":" << event.pointerId
             << ",\"sequence\":" << event.sequence << ",\"timestampNs\":" << event.timestampNs << "}";
    }
    json << "]";
    return toJavaString(env, json.str());
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_imzyyaxis_launcher_AxisNativeEngine_nativeIsGameInputConnected(JNIEnv*, jclass) {
    // The queue may accept events while the child JVM is still starting. This
    // is deliberately distinct from the stricter childIpcConnected status.
    return gInputRouter.isAttached() ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_imzyyaxis_launcher_AxisNativeEngine_nativeDispatchGameInput(
        JNIEnv* env, jclass, jstring javaType, jstring javaCode,
        jint x, jint y, jfloat value, jint pointerId) {
    if (javaType == nullptr || javaCode == nullptr) return JNI_FALSE;
    const char* type = env->GetStringUTFChars(javaType, nullptr);
    const char* code = env->GetStringUTFChars(javaCode, nullptr);
    if (type == nullptr || code == nullptr) {
        if (type != nullptr) env->ReleaseStringUTFChars(javaType, type);
        if (code != nullptr) env->ReleaseStringUTFChars(javaCode, code);
        return JNI_FALSE;
    }
    const bool queued = std::isfinite(value) && gInputRouter.enqueue(type, code, x, y, value, pointerId);
    env->ReleaseStringUTFChars(javaType, type);
    env->ReleaseStringUTFChars(javaCode, code);
    return queued ? JNI_TRUE : JNI_FALSE;
}
