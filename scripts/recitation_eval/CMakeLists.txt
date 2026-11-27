cmake_minimum_required(VERSION 3.22)
project(recitation_eval CXX C)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_BUILD_TYPE Release)
set(CMAKE_RUNTIME_OUTPUT_DIRECTORY ${CMAKE_BINARY_DIR})

# The app's recognizer, built for this computer's CPU.
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(GGML_METAL OFF CACHE BOOL "" FORCE)
add_subdirectory(${CMAKE_CURRENT_SOURCE_DIR}/../../third_party/whisper.cpp whisper EXCLUDE_FROM_ALL)

add_executable(recognize recognize.cpp)
target_include_directories(recognize PRIVATE ${CMAKE_CURRENT_SOURCE_DIR}/../../app/src/main/cpp)
target_link_libraries(recognize PRIVATE whisper)
