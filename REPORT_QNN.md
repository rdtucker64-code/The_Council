# REPORT_QNN.md: Qualcomm QNN NPU Integration Final Report

## Executive Summary

The Qualcomm QNN (Qualcomm AI Engine Direct SDK) NPU generation path has been successfully integrated into Campfire on branch `feature/qnn-npu-imagegen`. The implementation establishes an NPU inference engine (`QnnDreamEngine.kt`) alongside the existing CPU/GPU engine (`LocalDreamEngine.kt`), providing hardware acceleration targeting Snapdragon 8 Elite (Hexagon V79) while ensuring seamless fallback to `stable-diffusion.cpp` (ggml CPU/GPU).

---

## What Was Completed

1. **Detailed Architecture & Research (`PLAN_QNN.md` & `NOTICE`)**:
   - Researched and documented `local-dream`'s QNN execution model (native binary, localhost HTTP server on port 8081, environment variables `LD_LIBRARY_PATH` and `ADSP_LIBRARY_PATH`).
   - Recorded attribution in `NOTICE` under Apache 2.0 / MIT licenses.

2. **QNN Engine Implementation (`QnnDreamEngine.kt`)**:
   - Added SoC and hardware capability detection (Snapdragon 8 Elite / Hexagon V79, `sm8750`).
   - Implemented runtime library extraction from `assets/qnnlibs` to `filesDir/runtime_libs`.
   - Added model directory validation (`model_config.json`, `clip.bin`, `unet*.bin`, `vae_decoder.bin`).
   - Implemented native process lifecycle management, health monitoring (`GET /status`), localhost HTTP image generation (`POST /generate`), cancellation, timeouts, progress streaming, and bitmap decoding.

3. **UI & ViewModel Integration (`LocalDreamBackend.kt`)**:
   - Added `NPU (Qualcomm Hexagon QNN Acceleration)` hardware backend choice alongside `Auto`, `GPU (Vulkan)`, and `CPU (ggml)`.
   - Updated model discovery to scan for both single-file weights (`.safetensors`/`.gguf`) and NPU model package directories.
   - Enhanced status reporting to display the **ACTUAL** active engine (e.g. `Running on NPU (Qualcomm Hexagon V79, QNN)` vs `Running on CPU (ggml Fallback)`).
   - Preserved LLM memory management (`onPrepareMemory` / `onReloadLlm`) and native process cleanup on screen disposal.

4. **Build & Security Configuration (`CMakeLists.txt`, `AndroidManifest.xml`, `app/build.gradle.kts`)**:
   - Configured CMake to conditionally detect `$ENV{QNN_SDK_ROOT}` and compile QNN targets when the SDK is present.
   - Updated `AndroidManifest.xml` with `android:extractNativeLibs="true"` to ensure `.so` executables receive `0755` permissions.
   - Configured cleartext HTTP traffic permissions for `127.0.0.1` and `localhost`.

5. **Helper Scripts & Documentation (`scripts/prepare_qnn_libs.sh`, `docs/QNN_SETUP.md`, `docs/QNN_TESTING.md`)**:
   - Created `prepare_qnn_libs.sh` script to pull `.so` libraries from Qualcomm QNN SDK.
   - Documented developer setup, environment variables, build steps, and physical device testing procedures.

6. **Automated Unit Testing (`QnnDreamEngineTest.kt`)**:
   - Added unit tests verifying NPU model directory validation (`isNpuModelDirectory`). All tests pass cleanly (`3/3 passed`).

---

## Assumptions Made

1. **QNN SDK Availability**: The Qualcomm AI Engine Direct SDK requires a developer account and license agreement. In environments where `QNN_SDK_ROOT` is not preset, the Gradle build outputs an informative notice and compiles the CPU/GPU fallback path, while the Kotlin engine provides clear runtime messages.
2. **Standard Localhost Port**: Native process listens on `127.0.0.1:8081` for generation requests.
3. **Fixed Resolution**: The NPU UNet graph binaries from `xororz/sd-qnn` are compiled for fixed 512x512 resolution.

---

## Verification & Unverified Items

- **Verified**:
  - Gradle compilation (`./gradlew assembleDebug`) succeeds.
  - Unit tests (`QnnDreamEngineTest`) pass.
  - Git branch `feature/qnn-npu-imagegen` is clean and committed.
- **Unverified (Requires Physical Device)**:
  - On-device execution on physical Snapdragon 8 Elite hardware (Hexagon V79) could not be run directly without a physical device connected to ADB.

---

## Manual Steps Required on Physical Device

1. **Obtain Qualcomm QNN SDK Libraries**:
   - Download QNN SDK v2.51.0.260929 from Qualcomm Developer Network.
   - Run `export QNN_SDK_ROOT=/path/to/sdk && ./scripts/prepare_qnn_libs.sh`.
   - Build and install: `./gradlew assembleDebug && adb install -r app/build/outputs/apk/debug/app-debug.apk`.
2. **Download Model Package**:
   - Download the QNN SD1.5 model directory from Hugging Face (`xororz/sd-qnn`).
   - Push to `/sdcard/Android/data/com.dmgallery.campfire/files/models/image/absolute_reality_v181_qnn/`.
3. **Run & Check Logcat**:
   - Select **NPU (Qualcomm Hexagon QNN Acceleration)** in Local Dream screen and tap **GENERATE IMAGE**.
   - Monitor via `adb logcat -s QnnDreamEngine LocalDreamEngine`.

---

## First Troubleshooting Steps If NPU Path Fails

1. **Check Logcat for Library Loading Errors**:
   - `dlopen failed: library "libQnnHtpV79Skel.so" not found`: Verify `ADSP_LIBRARY_PATH` and `LD_LIBRARY_PATH` point to `filesDir/runtime_libs`.
2. **Verify Native Executable Permissions**:
   - Ensure `android:extractNativeLibs="true"` is present in `AndroidManifest.xml`.
3. **Check Localhost HTTP Connection**:
   - Ensure `http://127.0.0.1:8081/status` is reachable during process launch.
