# Builds the C interface in app/src/main/cpp/recitation_c.h for this computer, with its test. See
# scripts/test_recitation_host.sh.
cmake_minimum_required(VERSION 3.22)
project(recitation_host C CXX)

set(CMAKE_C_STANDARD 11)
add_subdirectory(${CMAKE_CURRENT_SOURCE_DIR}/../../app/src/main/cpp recitation)

add_executable(host_test host_test.c)
target_link_libraries(host_test PRIVATE recitation)
