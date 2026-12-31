cmake_minimum_required(VERSION 3.22.1)
project(tensordiff LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)
set(CMAKE_POLICY_DEFAULT_CMP0077 NEW)

# AGP passes CMAKE_BUILD_TYPE=Debug for the debug variant, which would otherwise
# drop -O3. Force optimization for both debug and release variants.
set(CMAKE_C_FLAGS_DEBUG   "-O3 -g" CACHE STRING "" FORCE)
set(CMAKE_CXX_FLAGS_DEBUG "-O3 -g" CACHE STRING "" FORCE)
set(CMAKE_C_FLAGS_RELEASE   "-O3 -DNDEBUG" CACHE STRING "" FORCE)
set(CMAKE_CXX_FLAGS_RELEASE "-O3 -DNDEBUG" CACHE STRING "" FORCE)

if(NOT DEFINED SD_ROOT OR NOT EXISTS "${SD_ROOT}/CMakeLists.txt")
    message(FATAL_ERROR
        "stable-diffusion.cpp sources not found at SD_ROOT='${SD_ROOT}'. "
        "Run scripts/fetch_sd.sh (or the CI fetch step) before building.")
endif()

# ---------------------------------------------------------------------------
# stable-diffusion.cpp build configuration
# ---------------------------------------------------------------------------
set(SD_STANDALONE OFF CACHE BOOL "" FORCE)
set(SD_BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(SD_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(SD_BUILD_PCH OFF CACHE BOOL "" FORCE)
set(SD_OPENSSL OFF CACHE BOOL "" FORCE)
set(SD_WEBP OFF CACHE BOOL "" FORCE)
set(SD_WEBM OFF CACHE BOOL "" FORCE)
set(SD_OPUS OFF CACHE BOOL "" FORCE)
set(SD_USE_SYSTEM_GGML OFF CACHE BOOL "" FORCE)

# GPU backends
set(SD_VULKAN ON CACHE BOOL "" FORCE)
set(SD_OPENCL ON CACHE BOOL "" FORCE)
set(GGML_VULKAN ON CACHE BOOL "" FORCE)
set(GGML_OPENCL ON CACHE BOOL "" FORCE)

# OpenCL: generic kernels only (no Adreno-specific paths / binaries).
set(GGML_OPENCL_USE_ADRENO_KERNELS OFF CACHE BOOL "" FORCE)
set(GGML_OPENCL_USE_ADRENO_BIN_KERNELS OFF CACHE BOOL "" FORCE)
set(GGML_OPENCL_EMBED_KERNELS ON CACHE BOOL "" FORCE)

# OpenCL headers + link-time stub (resolves to the vendor libOpenCL.so on device).
if(DEFINED OpenCL_INCLUDE_DIR AND OpenCL_INCLUDE_DIR)
    set(OpenCL_INCLUDE_DIR "${OpenCL_INCLUDE_DIR}" CACHE PATH "" FORCE)
endif()
if(DEFINED OpenCL_LIBRARY AND OpenCL_LIBRARY)
    set(OpenCL_LIBRARY "${OpenCL_LIBRARY}" CACHE FILEPATH "" FORCE)
endif()

# Only build the backends we actually use.
set(GGML_CUDA OFF CACHE BOOL "" FORCE)
set(GGML_METAL OFF CACHE BOOL "" FORCE)
set(GGML_HIP OFF CACHE BOOL "" FORCE)
set(GGML_SYCL OFF CACHE BOOL "" FORCE)
set(GGML_RPC OFF CACHE BOOL "" FORCE)

# ggml's Vulkan backend includes <vulkan/vulkan.hpp> (C++ bindings), which the
# NDK does not ship. The fetched Khronos Vulkan headers provide a consistent
# C + C++ set and take precedence over the NDK's C-only headers.
if(DEFINED VULKAN_HEADERS_DIR AND EXISTS "${VULKAN_HEADERS_DIR}/vulkan/vulkan.hpp")
    include_directories(BEFORE SYSTEM "${VULKAN_HEADERS_DIR}")
    message(STATUS "tensordiff: Vulkan-Hpp headers from ${VULKAN_HEADERS_DIR}")
endif()

add_subdirectory("${SD_ROOT}" "${CMAKE_CURRENT_BINARY_DIR}/stable-diffusion")

# ---------------------------------------------------------------------------
# JNI wrapper
# ---------------------------------------------------------------------------
add_library(tensordiff SHARED sd_jni.cpp)
target_compile_options(tensordiff PRIVATE -O3 -Wall -Wextra -Wno-unused-parameter)
target_link_libraries(tensordiff PRIVATE stable-diffusion log android)
