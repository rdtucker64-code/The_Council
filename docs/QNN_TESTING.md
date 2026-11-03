# Qualcomm QNN NPU Image Generation Testing Guide

This guide provides a physical device testing checklist to verify the Qualcomm QNN NPU image generation backend on a Snapdragon 8 Elite device (Hexagon V79).

---

## 1. Prerequisites on Physical Device

1. Hardware: A Snapdragon 8 Elite device (e.g. Hexagon V79 DSP architecture, `sm8750`).
2. OS: Android 13+ (API level 33+).
3. APK: Built and installed via `adb install -r app/build/outputs/apk/debug/app-debug.apk`.

---

## 2. Model Download & Storage Setup

1. Download the quantized QNN NPU SD1.5 model package from Hugging Face (`xororz/sd-qnn`):
   Target repository: `https://huggingface.co/xororz/sd-qnn`
2. Extract the model directory to internal/external app storage:
   Path: `/sdcard/Android/data/com.dmgallery.campfire/files/models/image/absolute_reality_v181_qnn/`
3. Verify the directory contains:
   - `model_config.json`
   - `clip.bin`
   - `unet_v79.bin` (or `unet.bin`)
   - `vae_decoder.bin`
   - `tokenizer.json`, `vocab.json`, `merges.txt`

---

## 3. Execution & Verification Steps

1. Launch Campfire and navigate to **Local Dream** screen.
2. In the **Hardware Backend** dropdown:
   - Select **NPU (Qualcomm Hexagon Acceleration)** or **Auto**.
3. Select **Absolute Reality QNN (512x512)** in the model selector.
4. Enter a test prompt (e.g., *"A colorful tropical bird resting on a vibrant tree branch at sunrise"*).
5. Tap **GENERATE IMAGE**.
6. Monitor logcat using `adb logcat -s QnnDreamEngine LocalDreamEngine BackendService libstable_diffusion_core`:
   Look for:
   - `[QnnDreamEngine] Starting QNN native backend process...`
   - `[QnnDreamEngine] QNN HTP Backend initialized successfully (Hexagon V79)`
   - `[QnnDreamEngine] Denoising step 1/15...`
   - Completion status in ~15-20 seconds.
7. Confirm the generated 512x512 image is rendered cleanly in the preview area.

---

## 4. Expected Performance & Failure Diagnostic Checklist

| Test Scenario | Expected Outcome | Logcat / UI Signal |
| :--- | :--- | :--- |
| **Snapdragon 8 Elite + Valid Model** | ~17-20s for 15 steps | `Running on NPU (Qualcomm Hexagon V79)` |
| **Unsupported Chipset (Non-Snapdragon)** | Graceful fallback | `QNN not supported on chipset -> Falling back to CPU (ggml)` |
| **Missing QNN Libraries** | Warning & Fallback | `QNN runtime libs missing -> Falling back to CPU (ggml)` |
| **Invalid / Corrupt Model Directory** | Informative Toast | `Invalid NPU model directory format` |
