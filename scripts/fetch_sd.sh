#!/usr/bin/env bash
# Fetches the pinned stable-diffusion.cpp sources (+ ggml submodule) and prepares
# the OpenCL headers and a link-time OpenCL stub library for the Android NDK.
#
# Usage: scripts/fetch_sd.sh
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
THIRD="$ROOT/third_party"
SD_DIR="$THIRD/stable-diffusion.cpp"
SD_COMMIT="400a53052b71177602590abfb33f8a39829d7d0a"
OPENCL_DIR="$THIRD/opencl"
NDK="${ANDROID_NDK_HOME:-${ANDROID_NDK_ROOT:-${ANDROID_HOME:-${ANDROID_SDK_ROOT:-/usr/local/lib/android/sdk}}/ndk/27.2.12479018}}"

mkdir -p "$THIRD"

echo "==> Fetching stable-diffusion.cpp @ $SD_COMMIT"
if [ ! -f "$SD_DIR/CMakeLists.txt" ] || [ ! -f "$SD_DIR/ggml/CMakeLists.txt" ]; then
    rm -rf "$SD_DIR"
    git init -q "$SD_DIR"
    git -C "$SD_DIR" remote add origin https://github.com/leejet/stable-diffusion.cpp.git
    git -C "$SD_DIR" fetch --depth 1 origin "$SD_COMMIT"
    git -C "$SD_DIR" checkout -q --recurse-submodules=no FETCH_HEAD
    git -C "$SD_DIR" submodule update --init --depth 1 ggml
fi

echo "==> Fetching Khronos OpenCL headers"
if [ ! -f "$OPENCL_DIR/headers/CL/cl.h" ]; then
    mkdir -p "$OPENCL_DIR/headers"
    curl -sSL -o "$OPENCL_DIR/opencl-headers.tar.gz" \
        https://github.com/KhronosGroup/OpenCL-Headers/archive/refs/heads/main.tar.gz
    tar xzf "$OPENCL_DIR/opencl-headers.tar.gz" -C "$OPENCL_DIR/headers" --strip-components=1
    rm -f "$OPENCL_DIR/opencl-headers.tar.gz"
fi

echo "==> Generating link-time libOpenCL.so stub (resolved to the vendor library on device)"
mkdir -p "$OPENCL_DIR/lib"
if [ ! -f "$OPENCL_DIR/lib/libOpenCL.so" ]; then
    CLANG="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/aarch64-linux-android28-clang"
    if [ ! -x "$CLANG" ]; then
        echo "ERROR: NDK clang not found at $CLANG" >&2
        exit 1
    fi
    STUB="$OPENCL_DIR/opencl_stub.S"
    {
        echo ".text"
        awk '
            /^cl[A-Za-z0-9_]+\(/ {
                name = $0
                sub(/\(.*/, "", name)
                printf ".globl %s\n.type %s,%%function\n%s:\n  mov w0, #0\n  ret\n", name, name, name
            }
        ' "$OPENCL_DIR/headers/CL/cl.h"
    } > "$STUB"
    "$CLANG" -shared -fPIC -Wl,-soname,libOpenCL.so -o "$OPENCL_DIR/lib/libOpenCL.so" "$STUB"
    rm -f "$STUB"
fi

echo "==> Fetching Khronos Vulkan headers (the NDK ships only the C API; ggml's Vulkan backend needs the C++ bindings)"
VULKAN_HEADERS_TAG="vulkan-sdk-1.4.309.0"
VULKAN_DIR="$THIRD/vulkan/headers"
if [ ! -f "$VULKAN_DIR/include/vulkan/vulkan.hpp" ]; then
    mkdir -p "$VULKAN_DIR"
    curl -sSL -o "$THIRD/vulkan-headers.tar.gz" \
        "https://github.com/KhronosGroup/Vulkan-Headers/archive/refs/tags/${VULKAN_HEADERS_TAG}.tar.gz"
    tar xzf "$THIRD/vulkan-headers.tar.gz" -C "$VULKAN_DIR" --strip-components=1 \
        "Vulkan-Headers-${VULKAN_HEADERS_TAG}/include"
    rm -f "$THIRD/vulkan-headers.tar.gz"
fi

echo "==> Ready: $SD_DIR"
