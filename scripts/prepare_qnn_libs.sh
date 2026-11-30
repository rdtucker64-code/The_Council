#!/usr/bin/env bash
# Helper script to prepare Qualcomm QNN SDK runtime libraries and build libstable_diffusion_core.so for Campfire
#
# Adapted from LocalDream (https://github.com/xororz/local-dream)
# Licensed under Creative Commons Attribution-NonCommercial 4.0 International (CC BY-NC 4.0)
# https://github.com/xororz/local-dream/blob/master/LICENSE
# Copyright (c) 2024 xororz
#
# Target directory: app/src/main/jniLibs/arm64-v8a for Android W^X native execution.

set -euo pipefail

if [ -z "${QNN_SDK_ROOT:-}" ]; then
    if [ -d "D:/Downloads/v2.51.0.260929/qairt/2.51.0.260929" ]; then
        export QNN_SDK_ROOT="D:/Downloads/v2.51.0.260929/qairt/2.51.0.260929"
    else
        echo "ERROR: QNN_SDK_ROOT environment variable is not set."
        echo "Please set QNN_SDK_ROOT to your unzipped Qualcomm AI Engine Direct SDK directory."
        exit 1
    fi
fi

if [ ! -d "${QNN_SDK_ROOT}" ]; then
    echo "ERROR: QNN_SDK_ROOT directory does not exist: ${QNN_SDK_ROOT}"
    exit 1
fi

DEST_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)/app/src/main/jniLibs/arm64-v8a"
mkdir -p "${DEST_DIR}"

echo "Preparing QNN libraries from ${QNN_SDK_ROOT} into ${DEST_DIR}..."

# Core ARM64 Android Libraries
cp -v "${QNN_SDK_ROOT}/lib/aarch64-android/libQnnHtp.so" "${DEST_DIR}/"
cp -v "${QNN_SDK_ROOT}/lib/aarch64-android/libQnnSystem.so" "${DEST_DIR}/"

# Hexagon DSP Architecture Libraries (V68, V69, V73, V75, V79, V81, V85)
FOR_ARCHS=(68 69 73 75 79 81 85)
for arch in "${FOR_ARCHS[@]}"; do
    if [ -f "${QNN_SDK_ROOT}/lib/aarch64-android/libQnnHtpV${arch}Stub.so" ]; then
        cp -v "${QNN_SDK_ROOT}/lib/aarch64-android/libQnnHtpV${arch}Stub.so" "${DEST_DIR}/"
    fi
    if [ -f "${QNN_SDK_ROOT}/lib/hexagon-v${arch}/unsigned/libQnnHtpV${arch}.so" ]; then
        cp -v "${QNN_SDK_ROOT}/lib/hexagon-v${arch}/unsigned/libQnnHtpV${arch}.so" "${DEST_DIR}/"
    fi
    if [ -f "${QNN_SDK_ROOT}/lib/hexagon-v${arch}/unsigned/libQnnHtpV${arch}Skel.so" ]; then
        cp -v "${QNN_SDK_ROOT}/lib/hexagon-v${arch}/unsigned/libQnnHtpV${arch}Skel.so" "${DEST_DIR}/"
    fi
done

# Check / build libstable_diffusion_core.so from local-dream-src
LOCAL_DREAM_CPP="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)/.artifacts/local-dream-src/app/src/main/cpp"
if [ -f "${LOCAL_DREAM_CPP}/build/android/bin/arm64-v8a/libstable_diffusion_core.so" ]; then
    cp -v "${LOCAL_DREAM_CPP}/build/android/bin/arm64-v8a/libstable_diffusion_core.so" "${DEST_DIR}/"
    echo "Copied libstable_diffusion_core.so from CMake build output to ${DEST_DIR}"
elif [ -f "${DEST_DIR}/libstable_diffusion_core.so" ]; then
    echo "libstable_diffusion_core.so already present in ${DEST_DIR}"
else
    echo "NOTE: To compile libstable_diffusion_core.so, run: cd .artifacts/local-dream-src/app/src/main/cpp && cmake --preset android-release && cmake --build --preset android-release"
fi

echo "QNN libraries successfully prepared in ${DEST_DIR}!"
