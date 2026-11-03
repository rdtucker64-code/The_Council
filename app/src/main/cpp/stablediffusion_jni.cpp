#include <jni.h>
#include <string>
#include <vector>
#include <cmath>
#include <fstream>
#include <sstream>
#include <thread>
#include <mutex>
#include <type_traits>
#include <utility>
#include <algorithm>
#include <cctype>
#include <android/log.h>

#define STB_IMAGE_WRITE_IMPLEMENTATION
#include "stb_image_write.h"

#include "stable-diffusion.h"

#define LOG_TAG "StableDiffusionJNI"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

struct MemoryBuffer {
    std::vector<uint8_t> bytes;
};

static void stbi_write_mem_callback(void* context, void* data, int size) {
    auto* buf = static_cast<MemoryBuffer*>(context);
    const auto* p = static_cast<const uint8_t*>(data);
    buf->bytes.insert(buf->bytes.end(), p, p + size);
}

// Safetensors header parser & validator
static bool validateSafetensorsHeader(const std::string& modelPath, uint64_t& outHeaderSize) {
    std::ifstream file(modelPath, std::ios::binary);
    if (!file.is_open()) {
        LOGE("Failed to open safetensors model file: %s", modelPath.c_str());
        return false;
    }

    uint64_t headerSize = 0;
    file.read(reinterpret_cast<char*>(&headerSize), sizeof(uint64_t));
    if (!file.good() || headerSize == 0 || headerSize > 100 * 1024 * 1024) { // 100MB max header limit
        LOGE("Invalid or corrupt safetensors header size: %llu", (unsigned long long)headerSize);
        return false;
    }

    outHeaderSize = headerSize;
    LOGI("Successfully validated safetensors model header size: %llu bytes", (unsigned long long)headerSize);
    return true;
}

struct ProgressCallbackBridge {
    JavaVM* jvm = nullptr;
    jobject listenerGlobal = nullptr;
    jmethodID methodId = nullptr;
};

static void sd_native_progress_cb(int step, int steps, float time, void* data) {
    if (!data) return;
    auto* bridge = static_cast<ProgressCallbackBridge*>(data);
    if (!bridge->jvm || !bridge->listenerGlobal || !bridge->methodId) return;

    JNIEnv* env = nullptr;
    jint getEnvRes = bridge->jvm->GetEnv((void**)&env, JNI_VERSION_1_6);
    bool needDetach = false;
    if (getEnvRes == JNI_EDETACHED) {
        if (bridge->jvm->AttachCurrentThread(&env, nullptr) != JNI_OK) return;
        needDetach = true;
    } else if (getEnvRes != JNI_OK) {
        return;
    }

    env->CallVoidMethod(bridge->listenerGlobal, bridge->methodId,
                        static_cast<jint>(step), static_cast<jint>(steps), static_cast<jfloat>(time));

    if (needDetach) {
        bridge->jvm->DetachCurrentThread();
    }
}

// Static persistent context caching across generations
static std::mutex g_sd_mutex;
static sd_ctx_t* g_sd_ctx = nullptr;
static std::string g_loaded_model_path;
static std::string g_loaded_backend;

// Stable Diffusion Native txt2img Pipeline Engine
static bool runStableDiffusionPipeline(
        const std::string& modelPath,
        const std::string& prompt,
        const std::string& negativePrompt,
        const std::string& backendStr,
        int steps,
        int width,
        int height,
        ProgressCallbackBridge* progressBridge,
        std::vector<uint8_t>& outRgbPixels) {

    std::lock_guard<std::mutex> lock(g_sd_mutex);

    bool needNewCtx = (g_sd_ctx == nullptr) ||
                      (g_loaded_model_path != modelPath) ||
                      (g_loaded_backend != backendStr);

    if (needNewCtx) {
        if (g_sd_ctx != nullptr) {
            LOGI("Releasing existing SD context (previous model: %s, backend: %s)",
                 g_loaded_model_path.c_str(), g_loaded_backend.c_str());
            free_sd_ctx(g_sd_ctx);
            g_sd_ctx = nullptr;
            g_loaded_model_path.clear();
            g_loaded_backend.clear();
        }

        uint64_t headerSize = 0;
        if (!validateSafetensorsHeader(modelPath, headerSize)) {
            LOGE("Model header validation failed for %s", modelPath.c_str());
            return false;
        }

        LOGI("Configuring SD Pipeline (Model: %s, Dimensions: %dx%d, Steps: %d, Backend: %s)",
             modelPath.c_str(), width, height, steps, backendStr.c_str());

        // Parse requested backend and map directly to fastest compiled backend
        std::string b = backendStr;
        for (char& c : b) c = static_cast<char>(std::tolower(static_cast<unsigned char>(c)));

        const char* targetBackend = nullptr;
        if (b == "cpu") {
            targetBackend = "cpu";
        } else if (b == "npu" || b == "hexagon") {
#if defined(GGML_USE_HEXAGON) || defined(SD_USE_HEXAGON)
            targetBackend = "hexagon";
#elif defined(SD_USE_VULKAN) || defined(GGML_USE_VULKAN)
            targetBackend = "vulkan";
#else
            targetBackend = "cpu";
#endif
        } else {
#if defined(SD_USE_VULKAN) || defined(GGML_USE_VULKAN)
            targetBackend = "vulkan";
#else
            targetBackend = "cpu";
#endif
        }

        sd_ctx_params_t ctx_params;
        sd_ctx_params_init(&ctx_params);
        ctx_params.model_path = modelPath.c_str();
        ctx_params.wtype = SD_TYPE_COUNT; // Preserve native model quantization (Q4_0, Q8_0, etc.)
        ctx_params.enable_mmap = true;

        bool isAccelBackend = (targetBackend != nullptr && std::string(targetBackend) != "cpu");
        ctx_params.flash_attn = isAccelBackend;
        ctx_params.diffusion_flash_attn = isAccelBackend;
        ctx_params.auto_fit = true;

        // Optimal mobile CPU threads (Snapdragon 8 Elite 8-core Oryon CPU: 2 Prime + 6 Performance cores)
        int hardwareThreads = static_cast<int>(std::thread::hardware_concurrency());
        ctx_params.n_threads = (hardwareThreads > 0) ? std::min(hardwareThreads, 8) : 4;

        ctx_params.backend = targetBackend;
        ctx_params.params_backend = targetBackend;

        LOGI("Initializing Stable Diffusion context (Backend: %s, Threads: %d, MMAP: true, FlashAttn: %s)...",
             targetBackend ? targetBackend : "auto", ctx_params.n_threads, isAccelBackend ? "true" : "false");

        sd_ctx_t* sd_ctx = new_sd_ctx(&ctx_params);

        // Fallback chain: NPU -> Vulkan GPU -> OpenMP CPU
        if (sd_ctx == nullptr && targetBackend != nullptr && std::string(targetBackend) != "cpu") {
            if (std::string(targetBackend) == "hexagon") {
                LOGW("Requested NPU/Hexagon backend failed at runtime. Falling back to Vulkan GPU backend...");
                ctx_params.backend = "vulkan";
                ctx_params.params_backend = "vulkan";
                sd_ctx = new_sd_ctx(&ctx_params);
            }
            if (sd_ctx == nullptr) {
                LOGW("Requested hardware backend failed at runtime. Falling back to multi-threaded OpenMP CPU backend...");
                ctx_params.backend = "cpu";
                ctx_params.params_backend = "cpu";
                ctx_params.flash_attn = false;
                ctx_params.diffusion_flash_attn = false;
                sd_ctx = new_sd_ctx(&ctx_params);
            }
        }

        if (sd_ctx == nullptr) {
            LOGE("new_sd_ctx failed to load model %s on all backends", modelPath.c_str());
            return false;
        }

        g_sd_ctx = sd_ctx;
        g_loaded_model_path = modelPath;
        g_loaded_backend = backendStr;
    } else {
        LOGI("Reusing cached Stable Diffusion context for model: %s (Backend: %s)",
             g_loaded_model_path.c_str(), g_loaded_backend.c_str());
    }

    // Compute prompt hash seed
    int64_t seed = 42;
    uint32_t hashSeed = 2166136261u;
    for (char c : prompt) {
        hashSeed = (hashSeed ^ static_cast<uint8_t>(c)) * 16777619u;
    }
    seed = static_cast<int64_t>(hashSeed);

    // Connect progress callback bridge
    if (progressBridge && progressBridge->listenerGlobal && progressBridge->methodId) {
        sd_set_progress_callback(sd_native_progress_cb, progressBridge);
    }

    LOGI("Executing generate_image via stable-diffusion.cpp C API...");
    sd_img_gen_params_t img_params;
    sd_img_gen_params_init(&img_params);
    img_params.prompt = prompt.c_str();
    img_params.negative_prompt = negativePrompt.c_str();
    img_params.width = width;
    img_params.height = height;
    img_params.sample_params.sample_steps = steps;
    img_params.sample_params.sample_method = EULER_A_SAMPLE_METHOD;
    img_params.seed = seed;
    img_params.vae_tiling_params.enabled = (width > 512 || height > 512);

    sd_image_generation_result_t* result = nullptr;
    bool ok = generate_image(g_sd_ctx, &img_params, &result);

    // Disconnect progress callback
    sd_set_progress_callback(nullptr, nullptr);

    if (ok && result != nullptr && result->count > 0 && result->items != nullptr && result->items[0].image.data != nullptr) {
        uint32_t totalPixelBytes = result->items[0].image.width * result->items[0].image.height * result->items[0].image.channel;
        outRgbPixels.assign(result->items[0].image.data, result->items[0].image.data + totalPixelBytes);

        free_sd_image_generation_result(result);

        LOGI("Stable Diffusion txt2img inference completed successfully (%d bytes pixel data)", totalPixelBytes);
        return true;
    }

    LOGE("generate_image returned null or empty result");
    if (result != nullptr) {
        free_sd_image_generation_result(result);
    }
    return false;
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_dmgallery_campfire_LocalDreamEngine_generateNative(
        JNIEnv* env,
        jclass clazz,
        jstring jModelPath,
        jstring jPrompt,
        jstring jNegativePrompt,
        jstring jBackend,
        jint steps,
        jobject jProgressListener) {

    if (!jModelPath || !jPrompt || !jNegativePrompt) {
        LOGE("Null argument passed to generateNative");
        return nullptr;
    }

    const char* modelPathStr = env->GetStringUTFChars(jModelPath, nullptr);
    const char* promptStr = env->GetStringUTFChars(jPrompt, nullptr);
    const char* negPromptStr = env->GetStringUTFChars(jNegativePrompt, nullptr);
    const char* backendStr = jBackend ? env->GetStringUTFChars(jBackend, nullptr) : nullptr;

    std::string modelPath(modelPathStr ? modelPathStr : "");
    std::string prompt(promptStr ? promptStr : "");
    std::string negativePrompt(negPromptStr ? negPromptStr : "");
    std::string backend(backendStr ? backendStr : "auto");

    env->ReleaseStringUTFChars(jModelPath, modelPathStr);
    env->ReleaseStringUTFChars(jPrompt, promptStr);
    env->ReleaseStringUTFChars(jNegativePrompt, negPromptStr);
    if (jBackend && backendStr) {
        env->ReleaseStringUTFChars(jBackend, backendStr);
    }

    ProgressCallbackBridge progressBridge;
    if (jProgressListener) {
        env->GetJavaVM(&progressBridge.jvm);
        progressBridge.listenerGlobal = env->NewGlobalRef(jProgressListener);
        jclass listenerClass = env->GetObjectClass(jProgressListener);
        progressBridge.methodId = env->GetMethodID(listenerClass, "onProgress", "(IIF)V");
    }

    int width = 512;
    int height = 512;
    std::vector<uint8_t> rgbPixels;

    bool success = runStableDiffusionPipeline(
            modelPath, prompt, negativePrompt, backend,
            steps, width, height, &progressBridge, rgbPixels);

    if (progressBridge.listenerGlobal) {
        env->DeleteGlobalRef(progressBridge.listenerGlobal);
        progressBridge.listenerGlobal = nullptr;
    }

    if (!success) {
        LOGE("Stable Diffusion pipeline execution failed");
        return nullptr;
    }

    // Encode RGB pixel buffer to compressed BMP byte stream
    MemoryBuffer memBuf;
    int writeResult = stbi_write_bmp_to_func(stbi_write_mem_callback, &memBuf, width, height, 3, rgbPixels.data());
    if (writeResult == 0 || memBuf.bytes.empty()) {
        LOGE("Failed to encode pixel buffer to image byte array");
        return nullptr;
    }

    jbyteArray byteArray = env->NewByteArray(static_cast<jsize>(memBuf.bytes.size()));
    if (!byteArray) {
        LOGE("Failed to allocate JNI byte array");
        return nullptr;
    }

    env->SetByteArrayRegion(byteArray, 0, static_cast<jsize>(memBuf.bytes.size()),
                            reinterpret_cast<const jbyte*>(memBuf.bytes.data()));

    LOGI("Successfully returned %zu image bytes to JVM caller", memBuf.bytes.size());
    return byteArray;
}

extern "C" JNIEXPORT void JNICALL
Java_com_dmgallery_campfire_LocalDreamEngine_releaseNative(
        JNIEnv* env,
        jclass clazz) {
    std::lock_guard<std::mutex> lock(g_sd_mutex);
    if (g_sd_ctx != nullptr) {
        LOGI("Releasing cached Stable Diffusion context...");
        free_sd_ctx(g_sd_ctx);
        g_sd_ctx = nullptr;
        g_loaded_model_path.clear();
        g_loaded_backend.clear();
    }
}
