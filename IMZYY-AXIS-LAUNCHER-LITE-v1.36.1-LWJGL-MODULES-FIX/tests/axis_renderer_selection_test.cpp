#include "axis_renderer_selection.h"

#include <cassert>
#include <cstdio>
#include <cstdlib>
#include <fstream>
#include <string>
#include <sys/stat.h>
#include <unistd.h>

namespace {
void writeLibrary(const std::string& path) {
    std::ofstream output(path, std::ios::binary);
    output << "test-library";
    output.close();
    assert(output.good());
}
}

int main() {
    char temporary[] = "/tmp/axis-renderer-selection-XXXXXX";
    char* directory = mkdtemp(temporary);
    assert(directory != nullptr);
    const std::string root(directory);
    const std::string mobile = root + "/libmobileglues.so";
    const std::string gl4es = root + "/libGL.so";

    assert(axis::resolveRenderer("auto", root).empty());
    assert(axis::resolveRenderer("mobileglues", root).empty());
    assert(axis::resolveRenderer("gl4es", root).empty());
    assert(axis::resolveRenderer("zink", root).empty());

    writeLibrary(gl4es);
    assert(axis::resolveRenderer("auto", root) == "gl4es");
    assert(axis::resolveRenderer("gl4es", root) == "gl4es");
    assert(axis::resolveRenderer("mobileglues", root).empty());

    writeLibrary(mobile);
    assert(axis::resolveRenderer("auto", root) == "mobileglues");
    assert(axis::resolveRenderer("mobileglues", root) == "mobileglues");
    assert(axis::resolveRenderer("gl4es", root) == "gl4es");
    assert(axis::resolveRenderer("angle", root).empty());

    std::remove(mobile.c_str());
    std::remove(gl4es.c_str());
    rmdir(root.c_str());
    return 0;
}
