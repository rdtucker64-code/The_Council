# Qualcomm QNN SDK Setup Guide

This guide details how to obtain and configure the Qualcomm AI Engine Direct (QNN) SDK for building and running the NPU-accelerated image generation backend in Campfire.

---

## 1. Prerequisites & Download

1. Register for a Qualcomm Developer Network account:
   [https://www.qualcomm.com/developer/software/qualcomm-ai-engine-direct-sdk](https://www.qualcomm.com/developer/software/qualcomm-ai-engine-direct-sdk)
2. Download Qualcomm AI Engine Direct (QNN) SDK version **2.51.0.260929** (or 2.37+).
3. Unzip the SDK to a location on your machine (e.g. `/opt/qnn-sdk-2.51.0` or `C:\qualcomm\qnn-sdk-2.51.0`).

---

## 2. Environment Configuration & Script Execution

1. Set the `QNN_SDK_ROOT` environment variable pointing to the unzipped SDK root:
   ```bash
   export QNN_SDK_ROOT=/path/to/qnn-sdk-2.51.0
   ```
2. Run the helper script to copy the required ARM64 and Hexagon runtime libraries into Campfire:
   ```bash
   ./scripts/prepare_qnn_libs.sh
   ```
   This will copy the following required runtime libraries into `app/src/main/assets/qnnlibs/`:
   - `libQnnHtp.so`
   - `libQnnSystem.so`
   - `libQnnHtpV79Stub.so` (for Hexagon V79 / Snapdragon 8 Elite)
   - `libQnnHtpV79.so`
   - `libQnnHtpV79Skel.so`

---

## 3. Building Campfire

Build the app using Gradle:
```bash
./gradlew assembleDebug
```
If `QNN_SDK_ROOT` is not configured or QNN libraries are missing, the Gradle build script will print a warning and compile with the **CPU/GPU fallback engine** (`stable-diffusion.cpp` / ggml).
