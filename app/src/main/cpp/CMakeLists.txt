# Builds whisper.cpp (OpenAI Whisper speech recognition in C/C++) and a small JNI
# bridge (whisper_jni.cpp) into one library: libwhisper_jni.so
#
# whisper.cpp's source code is downloaded automatically during the build.

cmake_minimum_required(VERSION 3.22.1)
project(voicelogger_whisper C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)

# Speech recognition is ~20x slower without optimisation, so always optimise,
# even in debug builds of the app.
add_compile_options(-O3)

# ── whisper.cpp settings ────────────────────────────────────────────────────
set(BUILD_SHARED_LIBS      OFF CACHE BOOL "" FORCE)  # link everything into one .so
set(WHISPER_BUILD_TESTS    OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_SERVER   OFF CACHE BOOL "" FORCE)
set(WHISPER_ALL_WARNINGS   OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP            OFF CACHE BOOL "" FORCE)  # use ggml's own thread pool
set(GGML_NATIVE            OFF CACHE BOOL "" FORCE)
set(GGML_CCACHE            OFF CACHE BOOL "" FORCE)
set(GGML_ALL_WARNINGS      OFF CACHE BOOL "" FORCE)

if (ANDROID)
    # Fast ARM instructions found in phones from about 2018 on (Cortex-A55/A75 and newer).
    # The app checks the phone supports them before loading this library.
    set(GGML_CPU_ARM_ARCH "armv8.2-a+dotprod+fp16" CACHE STRING "" FORCE)
endif ()

include(FetchContent)
FetchContent_Declare(
    whisper
    URL https://github.com/ggml-org/whisper.cpp/archive/refs/tags/v1.9.6.tar.gz
)
FetchContent_MakeAvailable(whisper)

# ── the JNI bridge ──────────────────────────────────────────────────────────
add_library(whisper_jni SHARED whisper_jni.cpp)

if (ANDROID)
    target_link_libraries(whisper_jni PRIVATE whisper log)
    target_link_options(whisper_jni PRIVATE -Wl,--gc-sections -Wl,--exclude-libs,ALL)
else ()
    # Desktop build, only used by the automatic self-test on GitHub.
    find_package(JNI REQUIRED)
    target_include_directories(whisper_jni PRIVATE ${JNI_INCLUDE_DIRS})
    target_link_libraries(whisper_jni PRIVATE whisper)
endif ()
