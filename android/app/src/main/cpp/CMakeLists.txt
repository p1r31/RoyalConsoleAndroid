cmake_minimum_required(VERSION 3.22.1)
project(royalnode CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)

add_library(royalnode SHARED native-lib.cpp)

# Prebuilt nodejs-mobile runtime (one libnode.so per ABI in src/main/jniLibs).
add_library(libnode SHARED IMPORTED)
set_target_properties(libnode PROPERTIES IMPORTED_LOCATION
        ${CMAKE_SOURCE_DIR}/../jniLibs/${ANDROID_ABI}/libnode.so)

find_library(log-lib log)

target_link_libraries(royalnode libnode ${log-lib})

target_compile_options(royalnode PRIVATE -fexceptions -frtti -fvisibility=default)

# 16 KB page-size support for our own library (B-08). The prebuilt libnode.so
# is still 4 KB aligned; that limitation is documented in ADAPTATIONS.md.
target_link_options(royalnode PRIVATE "-Wl,-z,max-page-size=16384")
target_compile_options(royalnode PRIVATE "-DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON")
