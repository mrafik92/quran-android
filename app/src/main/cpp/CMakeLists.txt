cmake_minimum_required(VERSION 3.22)
project(quranrecitation CXX C)

set(CMAKE_CXX_STANDARD 17)
set(WHISPER_DIR ${CMAKE_CURRENT_SOURCE_DIR}/../../../../third_party/whisper.cpp)

# Build whisper.cpp and ggml as static libraries for the CPU only.
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(WHISPER_ALL_WARNINGS OFF CACHE BOOL "" FORCE)
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
# The recognizer asks for the CPU, so Metal would only add to the size. Apple's builds use Accelerate's BLAS instead.
set(GGML_METAL OFF CACHE BOOL "" FORCE)
if (ANDROID_ABI STREQUAL "arm64-v8a")
    # Dot product and half precision arithmetic. The app checks the CPU supports them before loading.
    set(GGML_CPU_ARM_ARCH "armv8.2-a+dotprod+fp16" CACHE STRING "" FORCE)
endif ()
add_subdirectory(${WHISPER_DIR} whisper EXCLUDE_FROM_ALL)

if (ANDROID)
    add_library(quranrecitation SHARED recitation_jni.cpp recitation_c.cpp)
    target_link_libraries(quranrecitation PRIVATE whisper log)
    target_compile_options(quranrecitation PRIVATE -O3 -fvisibility=hidden)
    target_link_options(quranrecitation PRIVATE -Wl,--gc-sections -Wl,--exclude-libs,ALL -Wl,-z,max-page-size=16384)
else ()
    # The C interface in recitation_c.h as a static library, for iOS (scripts/build_ios_recitation.sh) and for the
    # test on this computer (scripts/test_recitation_host.sh). It runs on the CPU as on Android, with Accelerate.
    add_library(recitation STATIC recitation_c.cpp)
    target_include_directories(recitation PUBLIC ${CMAKE_CURRENT_SOURCE_DIR})
    target_link_libraries(recitation PUBLIC whisper)
    target_compile_options(recitation PRIVATE -O3)
endif ()
