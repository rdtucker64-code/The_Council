# PLAN_QNN.md: Qualcomm QNN NPU Generation Path for Campfire

## Goal & Architecture Overview

The objective is to integrate Qualcomm QNN (Qualcomm AI Engine Direct) NPU acceleration into Campfire for on-device image generation on Snapdragon devices (targeting Snapdragon 8 Elite / Hexagon V79 at 512x512 resolution in ~20 seconds or less), while retaining the existing `stable-diffusion.cpp` (ggml) path as a CPU/GPU fallback engine.

---

## Technical Deep-Dive & Findings from `local-dream`

### 1. Native Core Architecture & Execution Model
- **Source & Origin**: The native core executable (`libstable_diffusion_core.so`) is compiled from C++ sources using CMake (`app/src/main/cpp/CMakeLists.txt`).
- **Dependencies**:
  - Qualcomm AI Engine Direct SDK (QNN SDK 2.51.0.260929) `SampleApp` with `SampleApp.patch` (`QnnSampleApp.cpp`)
  - Alibaba MNN framework (compiled with `MNN_QNN=ON` and `MNN_SUPPORT_TRANSFORMER_FUSE=ON`)
  - `tokenizers-cpp` (Hugging Face CLIP tokenizer implementation)
  - `cpp-httplib` (header-only HTTP server)
  - `nlohmann/json`, `libzstd`, `xtensor`
- **Output Binary**: `libstable_diffusion_core.so` (an ELF executable target built by CMake `add_executable(libstable_diffusion_core.so ...)` and renamed with `.so` prefix/extension so Gradle native library packaging includes it).
- **Execution Mechanism**: Launched in-process or via background child process (`ProcessBuilder` / `Runtime.getRuntime().exec`) by Kotlin (`BackendService` / `QnnDreamEngine`).
- **Process Launch Command & Environment**:
  - Command: `libstable_diffusion_core.so --port 8081 --model_dir <path> --backend qnn`
  - Environment Variables:
    - `LD_LIBRARY_PATH`: Set to the directory containing QNN runtime `.so` files (`filesDir/runtime_libs` or `nativeLibraryDir`).
    - `ADSP_LIBRARY_PATH`: Set to `filesDir/runtime_libs` (where Hexagon `.so` stub and skel libraries reside).
- **Request / Response Protocol (localhost HTTP)**:
  - Base URL: `http://127.0.0.1:8081`
  - Health & Status: `GET /status` (returns JSON status: `idle`, `starting`, `ready`, or step progress)
  - Image Generation: `POST /generate` (JSON payload: `{"prompt": "...", "negative_prompt": "...", "steps": 15, "width": 512, "height": 512, "seed": 42}`)
  - Response: Direct JPEG/PNG image stream or status progress update.

### 2. QNN Runtime Libraries & SDK Pinning
- **QNN SDK Version**: Pinned to Qualcomm AI Engine Direct SDK `2.51.0.260929`.
- **Required Hexagon V79 (Snapdragon 8 Elite) Libraries**:
  - `libQnnHtp.so` (QNN HTP Backend Library)
  - `libQnnSystem.so` (QNN System Library)
  - `libQnnHtpV79Stub.so` (ARM64 Stub Library for Hexagon V79)
  - `libQnnHtpV79.so` (Hexagon DSP execution library)
  - `libQnnHtpV79Skel.so` (Hexagon DSP skeleton library)
- **Other Supported Hexagon Architectures**: V68, V69, V73, V75, V79, V81, V85.
- **Library Ingestion Script (`scripts/prepare_qnn_libs.sh`)**:
  - Reads `$QNN_SDK_ROOT`.
  - Copies required `.so` files into `app/src/main/assets/qnnlibs/` or `app/src/main/jniLibs/arm64-v8a/`.
  - Stamps runtime version (`qnn_2_51_0_260929`).

### 3. Android Packaging & Security Configuration
- **Native Library Extraction (`AndroidManifest.xml`)**:
  - `android:extractNativeLibs="true"` (ensures executable permissions `0755` for `.so` binaries in `nativeLibraryDir`).
  - Network Security Configuration allowing `127.0.0.1` localhost HTTP connections (`android:usesCleartextTraffic="true"` or custom `network_security_config.xml`).
- **Gradle Build Configuration (`app/build.gradle.kts`)**:
  - `android.packaging.jniLibs.useLegacyPackaging = true`
  - `ndk.abiFilters.add("arm64-v8a")` (QNN HTP NPU binaries are 64-bit ARM only).

### 4. NPU Models & Hugging Face Repository (`xororz/sd-qnn`)
- **On-Disk Model Directory Layout**:
  - `model_config.json` (describes model architecture, tensor dimensions 512x512, backend configuration)
  - `clip.bin` (CLIP text encoder binary / MNN model)
  - `unet.bin` or `unet_v79.bin` (W8A16-quantized UNet QNN graph binary compiled for Hexagon V79)
  - `vae_decoder.bin` (VAE decoder QNN graph binary)
  - `tokenizer.json`, `vocab.json`, `merges.txt` (Tokenizer data)
- **SoC Detection & Variant Selection**:
  - Target Chipset: Snapdragon 8 Elite (`sm8750` / Hexagon V79).
  - Chipset detection reads `android.os.Build.SOC_MODEL` or `/proc/cpuinfo` / `ro.soc.model`.
  - Picks `v79` variant when running on Snapdragon 8 Elite.
- **Model Discovery & Validation**:
  - Updated discovery logic scans for folders containing valid `model_config.json` + `unet.bin` + `clip.bin` + `vae_decoder.bin`.
  - Replaces single-file 10MB checks with multi-file completeness validation.

### 5. Licensing & Attribution
- `local-dream` is open source (Apache 2.0 / MIT).
- We will add a `NOTICE` file crediting `LocalDream` (https://github.com/xororz/local-dream).
- QNN SDK is subject to Qualcomm AI Engine Direct SDK license terms.

### 6. UI and ViewModel Architecture
- **Hardware Backend Dropdown**:
  - `npu`: "NPU (Qualcomm Hexagon Acceleration)"
  - `cpu`: "CPU (ggml Multi-Threaded)"
  - `auto`: Automatic selection (prefers NPU if supported hardware & valid QNN model are detected, else falls back to CPU).
- **Status & Progress**:
  - Displays the ACTUAL active engine in status updates (e.g. `Running on NPU (Hexagon V79)` vs `Running on CPU (ggml)`).
- **Memory Management**:
  - Preserves `onPrepareMemory` (LLM unload) before generation and `onReloadLlm` (LLM reload) after completion.
- **Graceful Error Handling & Fallback**:
  - If NPU init or process execution fails, displays a clear error message and offers CPU fallback without crashing the app.

---

## Deliverables & Step-by-Step Implementation Roadmap

1. **Phase 1: Git & Build Prerequisites**
   - Create branch `feature/qnn-npu-imagegen`.
   - Commit `PLAN_QNN.md`, `NOTICE`, `docs/QNN_SETUP.md`, `docs/QNN_TESTING.md`, `scripts/prepare_qnn_libs.sh`.

2. **Phase 2: Native Build & Gradle Setup**
   - Update `app/src/main/cpp/CMakeLists.txt` to conditionally build QNN core when `QNN_SDK_ROOT` is available, or fail gracefully with setup guidance.
   - Configure `app/build.gradle.kts` and `AndroidManifest.xml` for legacy packaging, native extraction, and cleartext localhost HTTP traffic.

3. **Phase 3: QNN Engine Integration & ViewModel Wiring**
   - Implement `QnnDreamEngine.kt` to handle process lifecycle, localhost HTTP calls to `/status` and `/generate`, timeouts, progress callbacks, and bitmap decoding.
   - Update `ImageDreamViewModel` & `LocalDreamScreen` in `LocalDreamBackend.kt` for NPU model discovery, chipset detection, actual backend display, and error recovery.

4. **Phase 4: Verification & Final Report**
   - Verify `./gradlew assembleDebug` builds cleanly.
   - Write `REPORT_QNN.md` summarizing work, assumptions, manual steps for physical device testing, and fallback behavior.
