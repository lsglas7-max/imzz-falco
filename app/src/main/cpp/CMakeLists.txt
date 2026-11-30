cmake_minimum_required(VERSION 3.22.1)
project(axisengine LANGUAGES C CXX)

include(FetchContent)

# OpenAL Soft is built as a shared library so the child Bionic JVM can load
# libopenal.so through java.library.path. Pin the exact 1.24.3 source commit,
# not a movable branch or an ABI-renamed desktop binary.
set(CMAKE_POSITION_INDEPENDENT_CODE ON)
# AGP passes an ABI-specific output directory; retain it across FetchContent
# projects such as GL4ES, which set their own CMAKE_LIBRARY_OUTPUT_DIRECTORY.
set(AXIS_ANDROID_LIBRARY_OUTPUT_DIRECTORY "${CMAKE_LIBRARY_OUTPUT_DIRECTORY}")
if(NOT AXIS_ANDROID_LIBRARY_OUTPUT_DIRECTORY)
    message(FATAL_ERROR "AGP did not provide an ABI-specific native library output directory")
endif()

# AXIS adopts only two low-level modules from the MojoLauncher native stack:
# MojoExec (Android EGL/Vulkan driver loader helpers) and its Android GLFW fork
# (ANativeWindow, EGL/Vulkan surface, Android input queue). No launcher UI,
# account manager, instance manager or application code is imported.
set(AXIS_MOJOEXEC_COMMIT "9ec4b836e93900135bad823eaac16ebc81cf6b98")
FetchContent_Declare(axis_mojoexec_source
        GIT_REPOSITORY https://github.com/MojoLauncher/mojoexec.git
        GIT_TAG ${AXIS_MOJOEXEC_COMMIT}
        GIT_SHALLOW FALSE)
FetchContent_GetProperties(axis_mojoexec_source)
if(NOT axis_mojoexec_source_POPULATED)
    FetchContent_Populate(axis_mojoexec_source)
endif()
execute_process(
        COMMAND git rev-parse HEAD
        WORKING_DIRECTORY "${axis_mojoexec_source_SOURCE_DIR}"
        OUTPUT_VARIABLE AXIS_MOJOEXEC_SOURCE_COMMIT
        OUTPUT_STRIP_TRAILING_WHITESPACE
        RESULT_VARIABLE AXIS_MOJOEXEC_GIT_RESULT)
if(NOT AXIS_MOJOEXEC_GIT_RESULT EQUAL 0 OR NOT AXIS_MOJOEXEC_SOURCE_COMMIT STREQUAL AXIS_MOJOEXEC_COMMIT)
    message(FATAL_ERROR "Unable to verify the immutable MojoExec source commit")
endif()
# The pinned upstream commit includes a legacy paths.h include in two source
# files, but does not ship/use that header. Supply an empty compatibility shim;
# it provides no functions or replacement implementation.
add_subdirectory("${axis_mojoexec_source_SOURCE_DIR}" "${CMAKE_BINARY_DIR}/axis-mojoexec-build")
if(NOT TARGET mojoexec OR NOT TARGET linkerhook OR NOT TARGET fopenhook)
    message(FATAL_ERROR "Pinned MojoExec source did not create mojoexec/linkerhook/fopenhook targets")
endif()
target_include_directories(mojoexec PRIVATE "${CMAKE_CURRENT_LIST_DIR}/mojoexec-compat")
target_link_libraries(mojoexec PRIVATE android log dl)
foreach(AXIS_MOJO_TARGET IN ITEMS mojoexec linkerhook fopenhook)
    set_target_properties(${AXIS_MOJO_TARGET} PROPERTIES
            LIBRARY_OUTPUT_DIRECTORY "${AXIS_ANDROID_LIBRARY_OUTPUT_DIRECTORY}"
            VERSION ""
            SOVERSION "")
endforeach()
file(WRITE "${CMAKE_BINARY_DIR}/axis-mojoexec-source-revision.txt"
        "commit=${AXIS_MOJOEXEC_SOURCE_COMMIT}\n")

set(AXIS_ANDROID_GLFW_COMMIT "7a6c6ceb51f20cd0db84dec2914ac1a0237051f6")
FetchContent_Declare(axis_android_glfw_source
        GIT_REPOSITORY https://github.com/MojoLauncher/glfw.git
        GIT_TAG ${AXIS_ANDROID_GLFW_COMMIT}
        GIT_SHALLOW FALSE)
FetchContent_GetProperties(axis_android_glfw_source)
if(NOT axis_android_glfw_source_POPULATED)
    FetchContent_Populate(axis_android_glfw_source)
endif()
execute_process(
        COMMAND git rev-parse HEAD
        WORKING_DIRECTORY "${axis_android_glfw_source_SOURCE_DIR}"
        OUTPUT_VARIABLE AXIS_ANDROID_GLFW_SOURCE_COMMIT
        OUTPUT_STRIP_TRAILING_WHITESPACE
        RESULT_VARIABLE AXIS_ANDROID_GLFW_GIT_RESULT)
if(NOT AXIS_ANDROID_GLFW_GIT_RESULT EQUAL 0 OR NOT AXIS_ANDROID_GLFW_SOURCE_COMMIT STREQUAL AXIS_ANDROID_GLFW_COMMIT)
    message(FATAL_ERROR "Unable to verify the immutable Android GLFW source commit")
endif()
set(GLFW_BUILD_ANDROID ON CACHE BOOL "Build the Android platform backend" FORCE)
set(GLFW_BUILD_X11 OFF CACHE BOOL "Disable X11 on Android" FORCE)
set(GLFW_BUILD_WAYLAND OFF CACHE BOOL "Disable Wayland on Android" FORCE)
set(GLFW_BUILD_EXAMPLES OFF CACHE BOOL "Do not build GLFW examples" FORCE)
set(GLFW_BUILD_TESTS OFF CACHE BOOL "Do not build GLFW tests" FORCE)
set(GLFW_BUILD_DOCS OFF CACHE BOOL "Do not build GLFW docs" FORCE)
set(GLFW_INSTALL OFF CACHE BOOL "Do not install GLFW from the dependency subproject" FORCE)
set(GLFW_LIBRARY_TYPE SHARED CACHE STRING "Build an Android shared GLFW library" FORCE)
set(BUILD_SHARED_LIBS ON CACHE BOOL "Build shared native dependencies" FORCE)
add_subdirectory("${axis_android_glfw_source_SOURCE_DIR}" "${CMAKE_BINARY_DIR}/axis-android-glfw-build")
if(NOT TARGET glfw)
    message(FATAL_ERROR "Pinned Android GLFW source did not create the glfw target")
endif()
set_target_properties(glfw PROPERTIES
        OUTPUT_NAME axis_mojo_glfw
        VERSION ""
        SOVERSION ""
        C_STANDARD 11
        C_STANDARD_REQUIRED YES
        C_EXTENSIONS ON
        LIBRARY_OUTPUT_DIRECTORY "${AXIS_ANDROID_LIBRARY_OUTPUT_DIRECTORY}")
target_compile_options(glfw PRIVATE -Wno-nullability-completeness)
target_link_libraries(glfw PRIVATE android log mojoexec dl m)
file(WRITE "${CMAKE_BINARY_DIR}/axis-android-glfw-source-revision.txt"
        "commit=${AXIS_ANDROID_GLFW_SOURCE_COMMIT}\n")
set(LIBTYPE SHARED CACHE STRING "OpenAL Soft library type" FORCE)
set(ALSOFT_UTILS OFF CACHE BOOL "" FORCE)
set(ALSOFT_EXAMPLES OFF CACHE BOOL "" FORCE)
set(ALSOFT_TESTS OFF CACHE BOOL "" FORCE)
set(ALSOFT_INSTALL OFF CACHE BOOL "" FORCE)
set(ALSOFT_INSTALL_CONFIG OFF CACHE BOOL "" FORCE)
set(ALSOFT_INSTALL_HRTF_DATA OFF CACHE BOOL "" FORCE)
set(ALSOFT_INSTALL_AMBDEC_PRESETS OFF CACHE BOOL "" FORCE)
set(ALSOFT_INSTALL_EXAMPLES OFF CACHE BOOL "" FORCE)
set(ALSOFT_INSTALL_UTILS OFF CACHE BOOL "" FORCE)
set(ALSOFT_BACKEND_OPENSL ON CACHE BOOL "" FORCE)
set(ALSOFT_REQUIRE_OPENSL ON CACHE BOOL "" FORCE)
set(ALSOFT_BACKEND_OBOE OFF CACHE BOOL "" FORCE)
set(ALSOFT_BACKEND_ALSA OFF CACHE BOOL "" FORCE)
set(ALSOFT_BACKEND_OSS OFF CACHE BOOL "" FORCE)
set(ALSOFT_BACKEND_PIPEWIRE OFF CACHE BOOL "" FORCE)
set(ALSOFT_BACKEND_PULSEAUDIO OFF CACHE BOOL "" FORCE)
set(ALSOFT_BACKEND_JACK OFF CACHE BOOL "" FORCE)
set(ALSOFT_BACKEND_PORTAUDIO OFF CACHE BOOL "" FORCE)
set(ALSOFT_BACKEND_SNDIO OFF CACHE BOOL "" FORCE)
set(ALSOFT_BACKEND_COREAUDIO OFF CACHE BOOL "" FORCE)
set(ALSOFT_BACKEND_WASAPI OFF CACHE BOOL "" FORCE)
set(ALSOFT_BACKEND_WINMM OFF CACHE BOOL "" FORCE)

FetchContent_Declare(openal_soft
        GIT_REPOSITORY https://github.com/kcat/openal-soft.git
        GIT_TAG dc7d7054a5b4f3bec1dc23a42fd616a0847af948
        GIT_SHALLOW FALSE)
FetchContent_MakeAvailable(openal_soft)

# GL4ES is the legacy OpenGL 2.1/1.5 compatibility layer for GLES 2.0.
# It is built from upstream v1.1.6 for ARM64 Android; it is not a modern
# GL 3.2 renderer and does not replace MobileGlues.
set(ANDROID ON CACHE BOOL "Build GL4ES for Android" FORCE)
set(NOX11 ON CACHE BOOL "Create the EGL context outside GL4ES" FORCE)
set(GBM OFF CACHE BOOL "Disable GBM on Android" FORCE)
set(USE_ANDROID_LOG ON CACHE BOOL "Use Android logging" FORCE)
set(DEFAULT_ES 2 CACHE STRING "Use GLES 2 as GL4ES default backend" FORCE)
FetchContent_Declare(gl4es
        GIT_REPOSITORY https://github.com/ptitSeb/gl4es.git
        GIT_TAG v1.1.6
        GIT_SHALLOW TRUE)
FetchContent_MakeAvailable(gl4es)
FetchContent_GetProperties(gl4es SOURCE_DIR AXIS_GL4ES_SOURCE_DIR)
execute_process(
        COMMAND git rev-parse HEAD
        WORKING_DIRECTORY "${AXIS_GL4ES_SOURCE_DIR}"
        OUTPUT_VARIABLE AXIS_GL4ES_SOURCE_COMMIT
        OUTPUT_STRIP_TRAILING_WHITESPACE
        RESULT_VARIABLE AXIS_GL4ES_GIT_RESULT)
string(LENGTH "${AXIS_GL4ES_SOURCE_COMMIT}" AXIS_GL4ES_SOURCE_COMMIT_LENGTH)
if(NOT AXIS_GL4ES_GIT_RESULT EQUAL 0 OR NOT AXIS_GL4ES_SOURCE_COMMIT_LENGTH EQUAL 40
        OR NOT AXIS_GL4ES_SOURCE_COMMIT MATCHES "^[0-9a-f]+$")
    message(FATAL_ERROR "Unable to verify the immutable GL4ES source commit")
endif()
file(WRITE "${CMAKE_BINARY_DIR}/axis-gl4es-source-revision.txt"
        "tag=v1.1.6\ncommit=${AXIS_GL4ES_SOURCE_COMMIT}\n")

# MobileGlues is an Android OpenGL compatibility implementation intended for
# Minecraft Java. Its repository keeps the C++ project under MobileGlues-cpp/
# and tracks its parser/header dependencies as Git submodules. We pin the exact
# upstream commit and fetch only the required submodules (Perfetto is disabled
# upstream and is deliberately not downloaded). The output is a GL implementation
# library, not an AXIS RendererPluginV1 module; the game still needs LWJGL/GLFW.
set(AXIS_MOBILEGLUES_COMMIT "18b34b07966bf25d62135549f5fd272ad21b8680")
FetchContent_Declare(mobileglues_source
        GIT_REPOSITORY https://github.com/MobileGL-Dev/MobileGlues.git
        GIT_TAG ${AXIS_MOBILEGLUES_COMMIT}
        GIT_SHALLOW FALSE
        GIT_SUBMODULES
            MobileGlues-cpp/3rdparty/xxhash
            MobileGlues-cpp/3rdparty/glslang
            MobileGlues-cpp/3rdparty/SPIRV-Cross
            MobileGlues-cpp/include/ska
        GIT_SUBMODULES_RECURSE TRUE)
FetchContent_GetProperties(mobileglues_source)
if(NOT mobileglues_source_POPULATED)
    FetchContent_Populate(mobileglues_source)
endif()
set(AXIS_MOBILEGLUES_UPSTREAM_DIR "${mobileglues_source_SOURCE_DIR}/MobileGlues-cpp")
set(AXIS_MOBILEGLUES_SOURCE_DIR "${CMAKE_BINARY_DIR}/axis-mobileglues-source/MobileGlues-cpp")
if(NOT EXISTS "${AXIS_MOBILEGLUES_UPSTREAM_DIR}/CMakeLists.txt")
    message(FATAL_ERROR "Pinned MobileGlues source is missing MobileGlues-cpp/CMakeLists.txt")
endif()
foreach(AXIS_MG_SUBMODULE IN ITEMS
        "${AXIS_MOBILEGLUES_UPSTREAM_DIR}/3rdparty/xxhash"
        "${AXIS_MOBILEGLUES_UPSTREAM_DIR}/3rdparty/glslang/CMakeLists.txt"
        "${AXIS_MOBILEGLUES_UPSTREAM_DIR}/3rdparty/SPIRV-Cross/CMakeLists.txt"
        "${AXIS_MOBILEGLUES_UPSTREAM_DIR}/include/ska")
    if(NOT EXISTS "${AXIS_MG_SUBMODULE}")
        message(FATAL_ERROR "Pinned MobileGlues dependency is missing: ${AXIS_MG_SUBMODULE}")
    endif()
endforeach()
file(MAKE_DIRECTORY "${CMAKE_BINARY_DIR}/axis-mobileglues-source")
file(COPY "${AXIS_MOBILEGLUES_UPSTREAM_DIR}" DESTINATION "${CMAKE_BINARY_DIR}/axis-mobileglues-source")
set(AXIS_MOBILEGLUES_CMAKE "${AXIS_MOBILEGLUES_SOURCE_DIR}/CMakeLists.txt")
file(READ "${AXIS_MOBILEGLUES_CMAKE}" AXIS_MOBILEGLUES_CMAKE_TEXT)
# The upstream subproject uses CMAKE_PROJECT_NAME, which is the top-level
# project's name when embedded by add_subdirectory(). Patch only those target
# references in the build-tree copy so it cannot collide with AXIS's library.
string(REPLACE "add_library(\${CMAKE_PROJECT_NAME} SHARED"
        "add_library(mobileglues SHARED" AXIS_MG_PATCHED "${AXIS_MOBILEGLUES_CMAKE_TEXT}")
if(AXIS_MG_PATCHED STREQUAL AXIS_MOBILEGLUES_CMAKE_TEXT)
    message(FATAL_ERROR "MobileGlues upstream target declaration changed; refusing an unsafe patch")
endif()
set(AXIS_MOBILEGLUES_CMAKE_TEXT "${AXIS_MG_PATCHED}")
string(REPLACE "target_include_directories(\${CMAKE_PROJECT_NAME} PRIVATE"
        "target_include_directories(mobileglues PRIVATE" AXIS_MG_PATCHED "${AXIS_MOBILEGLUES_CMAKE_TEXT}")
set(AXIS_MOBILEGLUES_CMAKE_TEXT "${AXIS_MG_PATCHED}")
string(REPLACE "target_include_directories(\${CMAKE_PROJECT_NAME} PUBLIC \${CMAKE_SOURCE_DIR}/include)"
        "target_include_directories(mobileglues PUBLIC \${CMAKE_CURRENT_SOURCE_DIR}/include)"
        AXIS_MG_PATCHED "${AXIS_MOBILEGLUES_CMAKE_TEXT}")
if(AXIS_MG_PATCHED STREQUAL AXIS_MOBILEGLUES_CMAKE_TEXT)
    message(FATAL_ERROR "MobileGlues public include path changed; refusing an unsafe patch")
endif()
set(AXIS_MOBILEGLUES_CMAKE_TEXT "${AXIS_MG_PATCHED}")
string(REPLACE "target_link_libraries(\${CMAKE_PROJECT_NAME}"
        "target_link_libraries(mobileglues" AXIS_MG_PATCHED "${AXIS_MOBILEGLUES_CMAKE_TEXT}")
set(AXIS_MOBILEGLUES_CMAKE_TEXT "${AXIS_MG_PATCHED}")
string(REPLACE "target_link_options(\${CMAKE_PROJECT_NAME}"
        "target_link_options(mobileglues" AXIS_MG_PATCHED "${AXIS_MOBILEGLUES_CMAKE_TEXT}")
if(AXIS_MG_PATCHED STREQUAL AXIS_MOBILEGLUES_CMAKE_TEXT)
    message(FATAL_ERROR "MobileGlues link-options target changed; refusing an unsafe parent-target patch")
endif()
set(AXIS_MOBILEGLUES_CMAKE_TEXT "${AXIS_MG_PATCHED}")
string(REPLACE "if (CMAKE_CXX_COMPILER_ID MATCHES \"GNU|Clang\" AND NOT MATCHES \"AppleClang\")"
        "if (CMAKE_CXX_COMPILER_ID MATCHES \"GNU|Clang\" AND NOT CMAKE_CXX_COMPILER_ID MATCHES \"AppleClang\")"
        AXIS_MG_PATCHED "${AXIS_MOBILEGLUES_CMAKE_TEXT}")
if(AXIS_MG_PATCHED STREQUAL AXIS_MOBILEGLUES_CMAKE_TEXT)
    message(FATAL_ERROR "MobileGlues compiler guard changed; refusing an unreviewed build-flag configuration")
endif()
set(AXIS_MOBILEGLUES_CMAKE_TEXT "${AXIS_MG_PATCHED}")
string(REPLACE "set(CMAKE_ANDROID_STL_TYPE c++_static"
        "set(CMAKE_ANDROID_STL_TYPE c++_shared" AXIS_MG_PATCHED "${AXIS_MOBILEGLUES_CMAKE_TEXT}")
set(AXIS_MOBILEGLUES_CMAKE_TEXT "${AXIS_MG_PATCHED}")
file(WRITE "${AXIS_MOBILEGLUES_CMAKE}" "${AXIS_MOBILEGLUES_CMAKE_TEXT}")
add_subdirectory("${AXIS_MOBILEGLUES_SOURCE_DIR}" "${CMAKE_BINARY_DIR}/mobileglues-build")
if(NOT TARGET mobileglues)
    message(FATAL_ERROR "Pinned MobileGlues source did not create the mobileglues target")
endif()
target_compile_features(mobileglues PRIVATE cxx_std_20)
target_include_directories(mobileglues PUBLIC "${AXIS_MOBILEGLUES_SOURCE_DIR}/include")
set_target_properties(mobileglues PROPERTIES
        OUTPUT_NAME mobileglues
        VERSION ""
        SOVERSION ""
        LIBRARY_OUTPUT_DIRECTORY "${AXIS_ANDROID_LIBRARY_OUTPUT_DIRECTORY}")
execute_process(
        COMMAND git rev-parse HEAD
        WORKING_DIRECTORY "${mobileglues_source_SOURCE_DIR}"
        OUTPUT_VARIABLE AXIS_MOBILEGLUES_SOURCE_COMMIT
        OUTPUT_STRIP_TRAILING_WHITESPACE
        RESULT_VARIABLE AXIS_MOBILEGLUES_GIT_RESULT)
if(NOT AXIS_MOBILEGLUES_GIT_RESULT EQUAL 0 OR NOT AXIS_MOBILEGLUES_SOURCE_COMMIT STREQUAL AXIS_MOBILEGLUES_COMMIT)
    message(FATAL_ERROR "Unable to verify the immutable MobileGlues source commit")
endif()
file(WRITE "${CMAKE_BINARY_DIR}/axis-mobileglues-source-revision.txt"
        "commit=${AXIS_MOBILEGLUES_SOURCE_COMMIT}\n")

if(NOT TARGET GL)
    message(FATAL_ERROR "Pinned GL4ES v1.1.6 did not provide the GL target")
endif()

if(NOT TARGET OpenAL)
    message(FATAL_ERROR "Pinned OpenAL Soft 1.24.3 did not provide the OpenAL target")
endif()

add_library(axisengine SHARED
        axisengine.cpp
        axis_embedded_jvm.cpp
        axis_surface_bridge.cpp
        axis_process_host.cpp
        axis_input_ipc.cpp
        axis_openal_host.cpp
        axis_renderer_plugin.cpp
        axis_vulkan_probe.cpp)

target_compile_features(axisengine PRIVATE cxx_std_17)
target_compile_options(axisengine PRIVATE -Wall -Wextra -Wformat=2 -Wshadow)
# Build renderer DSOs as part of the externalNativeBuild graph, but do not make
# libaxisengine.so depend on either GL4ES or MobileGlues. The child JVM must load
# only the selected renderer; DT_NEEDED on both would preload/interpose GL stacks.
add_dependencies(axisengine mobileglues GL mojoexec glfw linkerhook fopenhook)
target_link_libraries(axisengine PRIVATE OpenAL android log dl EGL vulkan)

# Keep OpenAL and GL4ES shared objects inside the APK next to libaxisengine.so.
# OpenAL is a real dependency of the AXIS audio host; GL4ES is selected and
# loaded explicitly by a renderer-specific game backend, never by axisengine.
set_target_properties(OpenAL PROPERTIES
        OUTPUT_NAME openal
        VERSION ""
        SOVERSION ""
        LIBRARY_OUTPUT_DIRECTORY "${AXIS_ANDROID_LIBRARY_OUTPUT_DIRECTORY}")
set_target_properties(GL PROPERTIES
        OUTPUT_NAME GL
        SUFFIX ".so"
        VERSION ""
        SOVERSION ""
        LIBRARY_OUTPUT_DIRECTORY "${AXIS_ANDROID_LIBRARY_OUTPUT_DIRECTORY}")
# GL4ES already calls target_link_libraries(GL ...) with the plain signature, and
# CMake forbids mixing plain and PRIVATE/PUBLIC keyword signatures on one target.
target_link_libraries(GL android log dl EGL GLESv2 m)
