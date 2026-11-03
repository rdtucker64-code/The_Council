# Qualcomm QNN NPU Audit & Verification Matrix

This matrix audits the QNN NPU image generation backend claims against the `local-dream` upstream codebase ([https://github.com/xororz/local-dream](https://github.com/xororz/local-dream)).

---

## Technical Audit Table

| Audit Item | Upstream `local-dream` Source Reference | Status | Details / Verified Finding |
| :--- | :--- | :--- | :--- |
| **Native Core Binary Source** | `app/src/main/cpp/CMakeLists.txt` (lines 1-176) & `app/src/main/cpp/src/main.cpp` | **VERIFIED** | `libstable_diffusion_core.so` is built via CMake `add_executable` linking `QnnSampleApp.cpp`, MNN (`MNN_QNN=ON`), `tokenizers-cpp`, `cpp-httplib`, `json`, and `libzstd`. Submodules are in `local-dream`'s `3rdparty/`, NOT in Campfire's main repo. |
| **Launch CLI Arguments** | `app/src/main/java/io/github/xororz/localdream/service/BackendService.kt` (lines 506–538) | **VERIFIED** | `libstable_diffusion_core.so --type sd15npu --model_dir <modelsDir> --lib_dir <nativeLibDir> --port 8081` |
| **Environment Variables** | `BackendService.kt` (lines 629–655) | **VERIFIED** | `LD_LIBRARY_PATH=<nativeLibDir>:/system/lib64:/vendor/lib64:/vendor/lib64/egl`<br>`ADSP_LIBRARY_PATH=<nativeLibDir>:/vendor/lib/rfsa/adsp:/vendor/dsp/cdsp:/dsp`<br>`DSP_LIBRARY_PATH=<nativeLibDir>`<br>Working Directory: `applicationInfo.nativeLibraryDir` |
| **HTTP API Protocol** | `RemoteHostServer.kt` & `BackendService.kt` | **VERIFIED** | Base: `http://127.0.0.1:8081`<br>`GET /status`: Returns `{"status":"ready", "step": N, "total_steps": M}`<br>`POST /generate`: Body `{"prompt":"...", "negative_prompt":"...", "steps":15, "width":512, "height":512, "seed":12345}`<br>Response: Streamed JPEG/PNG image binary |
| **NPU Model Directory Layout** | `data/ModelStorage.kt` & Hugging Face `xororz/sd-qnn` | **VERIFIED** | Required files: `model_config.json`, `clip.bin`, `unet.bin` (or `unet_v79.bin`), `vae_decoder.bin`, `tokenizer.json`, `vocab.json`, `merges.txt`. |
| **Chipset Variant Selection** | `data/DitEngine.kt` & `BackendService.kt` (lines 540–565) | **VERIFIED** | Reads `Build.SOC_MODEL` or `/proc/cpuinfo`. For Snapdragon 8 Elite (`sm8750`), matches `v79` UNet graph binary (`unet_v79.bin`). |
| **QNN SDK Version Pinning** | `app/src/main/cpp/CMakeLists.txt` (line 8) & `BackendService.kt` (line 65) | **VERIFIED** | Pinned to Qualcomm AI Engine Direct SDK **2.51.0.260929**. `xororz/sd-qnn` models require QNN HTP v79 runtime compatible with SDK 2.x. |
| **QNN Libraries for Hexagon V79** | `app/src/main/cpp/CMakeLists.txt` (lines 27–35) | **VERIFIED** | ARM64 stubs & system: `libQnnHtp.so`, `libQnnSystem.so`, `libQnnHtpV79Stub.so`.<br>Hexagon DSP execution & skeleton: `libQnnHtpV79.so`, `libQnnHtpV79Skel.so`. |
| **Execution Directory (Android 10+)** | `BackendService.kt` (line 485) | **VERIFIED / CORRECTED** | Executables and shared libraries MUST reside in `applicationInfo.nativeLibraryDir` (`/data/app/.../lib/arm64/`). Android 10+ SELinux policy enforces `noexec` on `filesDir` (`/data/user/0/.../files/`). |
| **Physical Device Execution on Hexagon V79** | N/A | **UNVERIFIED** | Requires physical Snapdragon 8 Elite hardware running ADB. Marked UNVERIFIED until on-device test run. |
