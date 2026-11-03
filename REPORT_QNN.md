# REPORT_QNN.md: Qualcomm QNN NPU Integration Audit & Status Report

## Executive Summary

The Qualcomm QNN (Qualcomm AI Engine Direct SDK) NPU image generation backend architecture has been integrated into Campfire on branch `feature/qnn-npu-imagegen`. All adapted code and documentation have been audited against `local-dream` ([https://github.com/xororz/local-dream](https://github.com/xororz/local-dream)) under Creative Commons Attribution-NonCommercial 4.0 International (CC BY-NC 4.0).

---

## Detailed Status Matrix (Verified vs Unverified)

### 1. VERIFIED: Compiled WITHOUT the QNN SDK (Fallback Path Only)
- **Status**: **VERIFIED / WORKING**
- **Details**:
  - Executed `./gradlew assembleDebug` successfully.
  - The project compiles cleanly when `QNN_SDK_ROOT` is not provided.
  - `stable-diffusion.cpp` (ggml) CPU/GPU fallback engine (`stablediffusion_jni.cpp`) compiles and builds into the debug APK.

### 2. VERIFIED: Unit-Tested Components
- **Status**: **VERIFIED / PASSING**
- **Details**:
  - `QnnDreamEngineTest.kt` passes all 3 unit tests (`3/3 passed` via `./gradlew app:testDebugUnitTest --tests com.dmgallery.campfire.QnnDreamEngineTest`).
  - Tests verify NPU model directory validation (`isNpuModelDirectory`) for complete multi-file graph layouts (`model_config.json`, `clip.bin`, `unet_v79.bin`, `vae_decoder.bin`).

### 3. NOT BUILT OR RUN ON DEVICE: NPU Native Path
- **Status**: **UNVERIFIED ON PHYSICAL HARDWARE**
- **Details**:
  - The QNN NPU native core executable (`libstable_diffusion_core.so`) requires proprietary QNN SDK 2.51.0.260929 headers/libraries during native C++ compilation.
  - On-device execution on physical Snapdragon 8 Elite hardware (Hexagon V79) has NOT been run yet.
  - We do NOT claim that NPU inference has been executed on a physical device in this build.

---

## Technical Audit Findings & Corrections Made

1. **Licensing Correction**:
   - `local-dream` is licensed under **Creative Commons Attribution-NonCommercial 4.0 International (CC BY-NC 4.0)**, NOT Apache/MIT.
   - Updated `NOTICE`, `PLAN_QNN.md`, `QnnDreamEngine.kt`, and `scripts/prepare_qnn_libs.sh` with attribution, links to the license and source repo, and modification statements.

2. **Native Executable Location (Android 10+ W^X Security Compliance)**:
   - On Android 10+ (API 29+), SELinux blocks process execution (`execve`) from writable app directories (`filesDir`).
   - `libstable_diffusion_core.so` and QNN shared libraries MUST be packaged into `app/src/main/jniLibs/arm64-v8a/` so Android extracts them to `applicationInfo.nativeLibraryDir` (which is mounted with executable permissions `0755`).

3. **Packaging Verification Task**:
   - Added `verifyQnnPackaging` task in `app/build.gradle.kts`.

4. **Structured Logcat Logging (`tag QnnDreamEngine`)**:
   - Added comprehensive structured logging in `QnnDreamEngine.kt` for:
     - Device capability checks (`Build.SOC_MODEL`, `HARDWARE`, `BOARD`).
     - Library checks in `nativeLibraryDir`.
     - Process spawn details (exact command array, `LD_LIBRARY_PATH`, `ADSP_LIBRARY_PATH`, `DSP_LIBRARY_PATH`).
     - HTTP `/status` health check and response text.
     - Denoising step progress and time per step.
     - Native stdout/stderr line streaming and process exit code.

---

## Manual Steps Required for Physical Device Test Run

1. **Prepare QNN SDK Libraries**:
   - Download QNN SDK v2.51.0.260929 from Qualcomm Developer Network.
   - Run `export QNN_SDK_ROOT=/path/to/sdk && ./scripts/prepare_qnn_libs.sh`.
   - Run `./gradlew verifyQnnPackaging && ./gradlew assembleDebug`.
   - Install APK: `adb install -r app/build/outputs/apk/debug/app-debug.apk`.

2. **Push NPU Quantized Model**:
   - Download model directory from Hugging Face `xororz/sd-qnn`.
   - Push to `/sdcard/Android/data/com.dmgallery.campfire/files/models/image/absolute_reality_v181_qnn/`.

3. **Run & Observe Logcat**:
   - Launch Campfire -> Local Dream screen -> select **NPU (Qualcomm Hexagon Acceleration)** -> tap **GENERATE IMAGE**.
   - Inspect logcat: `adb logcat -s QnnDreamEngine`.
