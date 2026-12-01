#include <jni.h>

#include <cstdio>
#include <cstring>
#include <dlfcn.h>

extern "C" jint JLI_Launch(int argc, char** argv, int, const char**, int, const char**,
        const char*, const char*, const char*, const char*, jboolean, jboolean,
        jboolean, jint) {
    bool versionRequested = false;
    for (int index = 1; index < argc; ++index) {
        if (argv[index] != nullptr && std::strcmp(argv[index], "-version") == 0) {
            versionRequested = true;
        }
    }
    if (!versionRequested) {
        std::fprintf(stderr, "fake JLI expected -version\n");
        return 64;
    }
    using Marker = int (*)();
    auto marker = reinterpret_cast<Marker>(dlsym(RTLD_DEFAULT, "axis_fake_runtime_module_marker"));
    if (marker == nullptr || marker() != 21) {
        std::fprintf(stderr, "fake JRE dependency was not preloaded before JLI\n");
        return 65;
    }
    std::printf("openjdk version \"21.0.1\" 2024-10-15\n");
    std::fflush(stdout);
    return 0;
}
