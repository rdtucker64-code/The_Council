# PLAN_QNN.md: Qualcomm QNN NPU Generation Path for Campfire

## Goal & Architecture Overview

The objective is to integrate Qualcomm QNN (Qualcomm AI Engine Direct) NPU acceleration into Campfire for on-device image generation on Snapdragon devices (targeting Snapdragon 8 Elite / Hexagon V79 at 512x512 resolution in ~20 seconds or less), while retaining the existing `stable-diffusion.cpp` (ggml) path as a CPU/GPU fallback engine.

---

## Technical Audit Findings (Sourced from `local-dream`)

### 1. Licensing & Attribution
- `local-dream` is licensed under **Creative Commons Attribution-NonCommercial 4.0 International (CC BY-NC 4.0)**.
  - License URL: https://github.com/xororz/local-dream/blob/master/LICENSE
  - Repository: https://github.com/xororz/local-dream
  - Creator: xororz (Copyright (c) 2024 xororz)
- All adapted code and documentation in Campfire contain header comments crediting `local-dream` under CC BY-NC 4.0 and noting modifications.
- Qualcomm QNN SDK binaries are subject to Qualcomm's Developer Network License.

### 2. Native Core Architecture & Executable Location (Android 10+ W^X Compliance)
- **Executable Name**: `libstable_diffusion_core.so`
- **Location Requirement**: On Android 10+ (API 29+), executing binaries from app-writable directories (like `filesDir`) is blocked by SELinux `execve` restrictions. Therefore, `libstable_diffusion_core.so` and QNN shared libraries MUST be packaged into `app/src/main/jniLibs/arm64-v8a/` so Android extracts them to `applicationInfo.nativeLibraryDir` (which is mounted with executable permissions `0755`).
- **Dependencies**:
  - QNN SDK 2.51.0.260929 `SampleApp` (`QnnSampleApp.cpp`)
  - MNN framework (`MNN_QNN=ON`)
  - `tokenizers-cpp` (Hugging Face CLIP tokenizer)
  - `cpp-httplib` (Local HTTP server)
- **Command Line Arguments** (from `BackendService.kt:506-538`):
  ```bash
  libstable_diffusion_core.so --type sd15npu --model_dir <modelsDir> --lib_dir <nativeLibDir> --port 8081
  ```
- **Environment Variables** (from `BackendService.kt:629-655`):
  - `LD_LIBRARY_PATH`: `<nativeLibDir>:/system/lib64:/vendor/lib64:/vendor/lib64/egl`
  - `ADSP_LIBRARY_PATH`: `<nativeLibDir>:/vendor/lib/rfsa/adsp:/vendor/dsp/cdsp:/dsp`
  - `DSP_LIBRARY_PATH`: `<nativeLibDir>`
  - Working Directory: `applicationInfo.nativeLibraryDir`

### 3. HTTP Protocol (localhost:8081)
- `GET /status`: Returns JSON status: `{"status": "idle"|"running"|"ready", "progress": 0.0-1.0, "step": N, "total_steps": M, "step_time_ms": X}`
- `POST /generate`: Sends JSON payload: `{"prompt": "...", "negative_prompt": "...", "steps": 15, "width": 512, "height": 512, "seed": 123456}`
- Response: Streamed PNG/JPEG image binary.

### 4. QNN Runtime Libraries for Hexagon V79 (Snapdragon 8 Elite)
All libraries packaged in `jniLibs/arm64-v8a/` -> extracted to `nativeLibraryDir`:
- `libQnnHtp.so`
- `libQnnSystem.so`
- `libQnnHtpV79Stub.so`
- `libQnnHtpV79.so`
- `libQnnHtpV79Skel.so`

### 5. Unified Packaging Layout
```
app/src/main/jniLibs/arm64-v8a/
├── libstable_diffusion_core.so
├── libQnnHtp.so
├── libQnnSystem.so
├── libQnnHtpV79Stub.so
├── libQnnHtpV79.so
└── libQnnHtpV79Skel.so
```

---

## Deliverables

1. `PLAN_QNN.md` & `NOTICE` updated with CC BY-NC 4.0 license details.
2. `docs/QNN_AUDIT.md`: Audit table mapping claims to exact `local-dream` file lines and verification statuses.
3. `QnnDreamEngine.kt`: Updated with structured `QnnDreamEngine` logcat logging and `nativeLibraryDir` execution.
4. `app/build.gradle.kts`: Added `verifyQnnPackaging` Gradle task.
5. `REPORT_QNN.md`: Honest breakdown separating verified vs unverified items.
