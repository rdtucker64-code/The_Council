#!/usr/bin/env bash
# Helper script to prepare Qualcomm QNN SDK runtime libraries for Campfire
#
# Adapted from LocalDream (https://github.com/xororz/local-dream)
# Licensed under Creative Commons Attribution-NonCommercial 4.0 International (CC BY-NC 4.0)
# https://github.com/xororz/local-dream/blob/master/LICENSE
# Copyright (c) 2024 xororz
#
# Modifications:
# - Target directory updated to app/src/main/jniLibs/arm64-v8a for Android 10+ W^X native execution.

set -euo pipefail

if [ -z "${QNN_SDK_ROOT:-}" ]; then
    echo "ERROR: QNN_SDK_ROOT environment variable is not set."
    echo "Please set QNN_SDK_ROOT to your unzipped Qualcomm AI Engine Direct SDK directory."
    exit 1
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

echo "QNN libraries successfully prepared in ${DEST_DIR}!"
