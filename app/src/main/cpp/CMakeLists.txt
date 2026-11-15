cmake_minimum_required(VERSION 3.22.1)
project(auris_aaudio LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

add_library(auris_aaudio SHARED
    aaudio_jni.cpp
    AurisAAudioEngine.cpp
)

target_include_directories(auris_aaudio PRIVATE
    ${CMAKE_CURRENT_SOURCE_DIR}
)

target_compile_options(auris_aaudio PRIVATE
    -O3
    -Wall
    -Wextra
    -Wno-unused-parameter
)

find_library(log-lib log)
find_library(aaudio-lib aaudio)

target_link_libraries(auris_aaudio
    ${aaudio-lib}
    ${log-lib}
    dl
)
