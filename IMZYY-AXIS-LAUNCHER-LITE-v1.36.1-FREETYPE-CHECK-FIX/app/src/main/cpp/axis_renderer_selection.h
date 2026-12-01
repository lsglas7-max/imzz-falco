#pragma once

#include <string>
#include <unistd.h>

namespace axis {

inline bool hasReadableRendererLibrary(const std::string& nativePath, const char* soname) {
    return !nativePath.empty() && nativePath.front() == '/'
            && access((nativePath + "/" + soname).c_str(), R_OK) == 0;
}

// Resolve only renderers that AXIS actually packages. "auto" prefers
// MobileGlues and falls back to GL4ES. An explicit choice is strict: a missing
// library or unknown renderer returns an empty string instead of silently
// launching a different backend than the user selected.
inline std::string resolveRenderer(const std::string& requested, const std::string& nativePath) {
    if (requested.empty() || requested == "auto") {
        if (hasReadableRendererLibrary(nativePath, "libmobileglues.so")) return "mobileglues";
        if (hasReadableRendererLibrary(nativePath, "libGL.so")) return "gl4es";
        return {};
    }
    if (requested == "mobileglues" && hasReadableRendererLibrary(nativePath, "libmobileglues.so")) {
        return "mobileglues";
    }
    if (requested == "gl4es" && hasReadableRendererLibrary(nativePath, "libGL.so")) {
        return "gl4es";
    }
    return {};
}

}  // namespace axis
