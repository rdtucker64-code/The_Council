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
#include <cstdlib>
#include <dlfcn.h>
#include <sys/stat.h>
#include <android/log.h>

#ifdef CAMPFIRE_HAS_QNN
#include "QnnInterface.h"
#include "System/QnnSystemInterface.h"
#include "HTP/QnnHtpDevice.h"
#include "HTP/QnnHtpPerfInfrastructure.h"
#endif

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

// ============================================================================
// Qualcomm QNN Runtime Environment & Library Loader (HTP V79 NPU / GPU / CPU)
// ============================================================================
struct QnnRuntimeState {
    std::mutex mutex;
    bool initialized = false;
    bool htpAvailable = false;
    bool gpuAvailable = false;
    bool cpuAvailable = false;
    bool skelPresentOnDisk = false;
    std::string nativeLibDir;
    void* libSystemHandle = nullptr;
    void* libHtpStubHandle = nullptr;
    void* libHtpPrepareHandle = nullptr;
    void* libHtpNetRunExtHandle = nullptr;
    void* libHtpHandle = nullptr;
    void* libGpuHandle = nullptr;
    void* libCpuHandle = nullptr;
#ifdef CAMPFIRE_HAS_QNN
    const QnnInterface_t* htpInterface = nullptr;
    const QnnInterface_t* gpuInterface = nullptr;
    const QnnInterface_t* cpuInterface = nullptr;
    const QnnSystemInterface_t* sysInterface = nullptr;
    Qnn_BackendHandle_t htpBackendHandle = nullptr;
    Qnn_DeviceHandle_t htpDeviceHandle = nullptr;
    uint32_t htpPowerConfigId = 0;
#endif
};

static QnnRuntimeState g_qnn;

static bool fileExistsOnDisk(const std::string& path) {
    struct stat st{};
    return (stat(path.c_str(), &st) == 0 && st.st_size > 0);
}

static std::string detectNativeLibDirFromDladdr() {
    Dl_info info{};
    if (dladdr(reinterpret_cast<const void*>(&detectNativeLibDirFromDladdr), &info) != 0 && info.dli_fname != nullptr) {
        std::string fullPath(info.dli_fname);
        size_t slashPos = fullPath.find_last_of('/');
        if (slashPos != std::string::npos) {
            return fullPath.substr(0, slashPos);
        }
    }
    return "";
}

static void* loadQnnLibrary(const std::string& dir, const char* libName, int flags = RTLD_NOW | RTLD_LOCAL) {
    std::string fullPath = dir.empty() ? std::string(libName) : (dir + "/" + libName);
    dlerror();
    void* handle = dlopen(fullPath.c_str(), flags);
    if (!handle && !dir.empty()) {
        // Fallback to basename lookup via linker namespace
        handle = dlopen(libName, flags);
    }
    if (handle) {
        LOGI("[QNN] Loaded %s (%p)", fullPath.c_str(), handle);
    } else {
        const char* err = dlerror();
        LOGW("[QNN] Could not dlopen %s: %s", fullPath.c_str(), err ? err : "unknown");
    }
    return handle;
}

static void configureHtpV79PerformanceMode() {
#ifdef CAMPFIRE_HAS_QNN
    if (!g_qnn.htpInterface) return;
    auto& core = g_qnn.htpInterface->QNN_INTERFACE_VER_NAME;
    if (!core.deviceGetInfrastructure) return;

    QnnDevice_Infrastructure_t deviceInfra = nullptr;
    if (core.deviceGetInfrastructure(&deviceInfra) != QNN_SUCCESS || !deviceInfra) {
        return;
    }

    auto* htpInfra = reinterpret_cast<QnnHtpDevice_Infrastructure_t*>(deviceInfra);
    if (htpInfra->infraType != QNN_HTP_DEVICE_INFRASTRUCTURE_TYPE_PERF) {
        return;
    }

    QnnHtpDevice_PerfInfrastructure_t& perfInfra = htpInfra->perfInfra;
    if (!perfInfra.createPowerConfigId || !perfInfra.setPowerConfig) {
        return;
    }

    uint32_t powerConfigId = 0;
    if (perfInfra.createPowerConfigId(/*deviceId=*/0, /*coreId=*/0, &powerConfigId) != QNN_SUCCESS) {
        return;
    }
    g_qnn.htpPowerConfigId = powerConfigId;

    QnnHtpPerfInfrastructure_PowerConfig_t dcvsConfig{};
    dcvsConfig.option = QNN_HTP_PERF_INFRASTRUCTURE_POWER_CONFIGOPTION_DCVS_V3;
    dcvsConfig.dcvsV3Config.contextId = powerConfigId;
    dcvsConfig.dcvsV3Config.setDcvsEnable = 1;
    dcvsConfig.dcvsV3Config.dcvsEnable = 0;
    dcvsConfig.dcvsV3Config.powerMode = QNN_HTP_PERF_INFRASTRUCTURE_POWERMODE_PERFORMANCE_MODE;
    dcvsConfig.dcvsV3Config.setSleepLatency = 1;
    dcvsConfig.dcvsV3Config.sleepLatency = 40;
    dcvsConfig.dcvsV3Config.setSleepDisable = 1;
    dcvsConfig.dcvsV3Config.sleepDisable = 1;
    dcvsConfig.dcvsV3Config.setBusParams = 1;
    dcvsConfig.dcvsV3Config.busVoltageCornerMin = DCVS_VOLTAGE_VCORNER_MAX_VOLTAGE_CORNER;
    dcvsConfig.dcvsV3Config.busVoltageCornerTarget = DCVS_VOLTAGE_VCORNER_MAX_VOLTAGE_CORNER;
    dcvsConfig.dcvsV3Config.busVoltageCornerMax = DCVS_VOLTAGE_VCORNER_MAX_VOLTAGE_CORNER;
    dcvsConfig.dcvsV3Config.setCoreParams = 1;
    dcvsConfig.dcvsV3Config.coreVoltageCornerMin = DCVS_VOLTAGE_VCORNER_MAX_VOLTAGE_CORNER;
    dcvsConfig.dcvsV3Config.coreVoltageCornerTarget = DCVS_VOLTAGE_VCORNER_MAX_VOLTAGE_CORNER;
    dcvsConfig.dcvsV3Config.coreVoltageCornerMax = DCVS_VOLTAGE_VCORNER_MAX_VOLTAGE_CORNER;

    const QnnHtpPerfInfrastructure_PowerConfig_t* powerConfigs[] = {&dcvsConfig, nullptr};
    if (perfInfra.setPowerConfig(powerConfigId, powerConfigs) == QNN_SUCCESS) {
        LOGI("[QNN] Enabled Hexagon V79 HTP High-Performance DCVS mode (powerConfigId=%u)", powerConfigId);
    }
#endif
}

static bool initQnnRuntimeLocked(const std::string& explicitNativeLibDir) {
    std::string libDir = !explicitNativeLibDir.empty() ? explicitNativeLibDir : g_qnn.nativeLibDir;
    if (libDir.empty()) {
        libDir = detectNativeLibDirFromDladdr();
    }
    if (!libDir.empty()) {
        g_qnn.nativeLibDir = libDir;
    }

    if (g_qnn.initialized && (g_qnn.htpAvailable || g_qnn.gpuAvailable)) {
        return true;
    }

    if (!libDir.empty()) {
        // Configure ADSP_LIBRARY_PATH / CDSP_LIBRARY_PATH / DSP_LIBRARY_PATH so Hexagon FastRPC finds libQnnHtpV79Skel.so on disk
        std::string dspSearchPath = libDir + ";/vendor/lib/rfsa/adsp;/vendor/dsp/cdsp;/system/lib/rfsa/adsp;/dsp";
        setenv("ADSP_LIBRARY_PATH", dspSearchPath.c_str(), 1);
        setenv("CDSP_LIBRARY_PATH", dspSearchPath.c_str(), 1);
        setenv("DSP_LIBRARY_PATH", dspSearchPath.c_str(), 1);

        std::string ldSearchPath = libDir + ":/system/lib64:/vendor/lib64:/vendor/lib64/egl";
        setenv("LD_LIBRARY_PATH", ldSearchPath.c_str(), 1);

        LOGI("[QNN] Configured DSP paths: ADSP_LIBRARY_PATH=%s", dspSearchPath.c_str());

        std::string skelPath = libDir + "/libQnnHtpV79Skel.so";
        g_qnn.skelPresentOnDisk = fileExistsOnDisk(skelPath);
        LOGI("[QNN] DSP skel verification: %s -> exists=%s",
             skelPath.c_str(), g_qnn.skelPresentOnDisk ? "true" : "false");
    }

    // Load QNN shared libraries in dependency order
    if (!g_qnn.libSystemHandle) {
        g_qnn.libSystemHandle = loadQnnLibrary(libDir, "libQnnSystem.so", RTLD_NOW | RTLD_GLOBAL);
    }
    if (!g_qnn.libHtpStubHandle) {
        g_qnn.libHtpStubHandle = loadQnnLibrary(libDir, "libQnnHtpV79Stub.so", RTLD_NOW | RTLD_GLOBAL);
    }
    if (!g_qnn.libHtpPrepareHandle) {
        g_qnn.libHtpPrepareHandle = loadQnnLibrary(libDir, "libQnnHtpPrepare.so", RTLD_NOW | RTLD_GLOBAL);
    }
    if (!g_qnn.libHtpNetRunExtHandle) {
        g_qnn.libHtpNetRunExtHandle = loadQnnLibrary(libDir, "libQnnHtpNetRunExtensions.so", RTLD_NOW | RTLD_LOCAL);
    }
    if (!g_qnn.libHtpHandle) {
        g_qnn.libHtpHandle = loadQnnLibrary(libDir, "libQnnHtp.so", RTLD_NOW | RTLD_GLOBAL);
    }
    if (!g_qnn.libGpuHandle) {
        g_qnn.libGpuHandle = loadQnnLibrary(libDir, "libQnnGpu.so", RTLD_NOW | RTLD_LOCAL);
    }
    if (!g_qnn.libCpuHandle) {
        g_qnn.libCpuHandle = loadQnnLibrary(libDir, "libQnnCpu.so", RTLD_NOW | RTLD_LOCAL);
    }

#ifdef CAMPFIRE_HAS_QNN
    using QnnInterfaceGetProvidersFn = Qnn_ErrorHandle_t (*)(const QnnInterface_t***, uint32_t*);
    using QnnSystemInterfaceGetProvidersFn = Qnn_ErrorHandle_t (*)(const QnnSystemInterface_t***, uint32_t*);

    if (g_qnn.libSystemHandle && !g_qnn.sysInterface) {
        auto getSysProviders = reinterpret_cast<QnnSystemInterfaceGetProvidersFn>(
                dlsym(g_qnn.libSystemHandle, "QnnSystemInterface_getProviders"));
        if (getSysProviders) {
            const QnnSystemInterface_t** providers = nullptr;
            uint32_t numProviders = 0;
            if (getSysProviders(&providers, &numProviders) == QNN_SUCCESS && numProviders > 0 && providers) {
                g_qnn.sysInterface = providers[0];
                LOGI("[QNN] QnnSystemInterface initialized (%u provider(s))", numProviders);
            }
        }
    }

    if (g_qnn.libHtpHandle && !g_qnn.htpInterface) {
        auto getProviders = reinterpret_cast<QnnInterfaceGetProvidersFn>(
                dlsym(g_qnn.libHtpHandle, "QnnInterface_getProviders"));
        if (getProviders) {
            const QnnInterface_t** providers = nullptr;
            uint32_t numProviders = 0;
            if (getProviders(&providers, &numProviders) == QNN_SUCCESS && numProviders > 0 && providers) {
                g_qnn.htpInterface = providers[0];
                g_qnn.htpAvailable = true;
                LOGI("[QNN] QnnHtp interface provider resolved (backendId=%u)", providers[0]->backendId);
                configureHtpV79PerformanceMode();
            }
        }
    }

    if (g_qnn.libGpuHandle && !g_qnn.gpuInterface) {
        auto getProviders = reinterpret_cast<QnnInterfaceGetProvidersFn>(
                dlsym(g_qnn.libGpuHandle, "QnnInterface_getProviders"));
        if (getProviders) {
            const QnnInterface_t** providers = nullptr;
            uint32_t numProviders = 0;
            if (getProviders(&providers, &numProviders) == QNN_SUCCESS && numProviders > 0 && providers) {
                g_qnn.gpuInterface = providers[0];
                g_qnn.gpuAvailable = true;
                LOGI("[QNN] QnnGpu interface provider resolved (backendId=%u)", providers[0]->backendId);
            }
        }
    }

    if (g_qnn.libCpuHandle && !g_qnn.cpuInterface) {
        auto getProviders = reinterpret_cast<QnnInterfaceGetProvidersFn>(
                dlsym(g_qnn.libCpuHandle, "QnnInterface_getProviders"));
        if (getProviders) {
            const QnnInterface_t** providers = nullptr;
            uint32_t numProviders = 0;
            if (getProviders(&providers, &numProviders) == QNN_SUCCESS && numProviders > 0 && providers) {
                g_qnn.cpuInterface = providers[0];
                g_qnn.cpuAvailable = true;
                LOGI("[QNN] QnnCpu interface provider resolved (backendId=%u)", providers[0]->backendId);
            }
        }
    }
#else
    g_qnn.htpAvailable = (g_qnn.libHtpHandle != nullptr && g_qnn.libHtpStubHandle != nullptr &&
                          dlsym(g_qnn.libHtpHandle, "QnnInterface_getProviders") != nullptr);
    g_qnn.gpuAvailable = (g_qnn.libGpuHandle != nullptr &&
                          dlsym(g_qnn.libGpuHandle, "QnnInterface_getProviders") != nullptr);
    g_qnn.cpuAvailable = (g_qnn.libCpuHandle != nullptr &&
                          dlsym(g_qnn.libCpuHandle, "QnnInterface_getProviders") != nullptr);
#endif

    g_qnn.initialized = true;
    LOGI("[QNN] Runtime status -> HTP(NPU)=%s, SkelOnDisk=%s, QnnGpu=%s, QnnCpu=%s",
         g_qnn.htpAvailable ? "READY" : "UNAVAILABLE",
         g_qnn.skelPresentOnDisk ? "YES" : "NO",
         g_qnn.gpuAvailable ? "READY" : "UNAVAILABLE",
         g_qnn.cpuAvailable ? "READY" : "UNAVAILABLE");

    return (g_qnn.htpAvailable || g_qnn.gpuAvailable || g_qnn.cpuAvailable);
}

static bool ensureQnnRuntimeInitialized(const std::string& explicitNativeLibDir = "") {
    std::lock_guard<std::mutex> lock(g_qnn.mutex);
    return initQnnRuntimeLocked(explicitNativeLibDir);
}

// Safetensors header parser & validator
static bool validateSafetensorsHeader(const std::string& modelPath, uint64_t& outHeaderSize) {
    if (modelPath.length() < 12 || modelPath.compare(modelPath.length() - 12, 12, ".safetensors") != 0) {
        LOGI("Bypassing safetensors header check for model path: %s", modelPath.c_str());
        outHeaderSize = 0;
        return true;
    }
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

    if (env->ExceptionCheck()) {
        env->ExceptionClear();
    }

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

    try {
        // Ensure QNN HTP V79 / QNN GPU environment and libraries are initialized
        ensureQnnRuntimeInitialized();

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

            // Parse requested backend and map directly to fastest compiled hardware accelerator
            std::string b = backendStr;
            for (char& c : b) c = static_cast<char>(std::tolower(static_cast<unsigned char>(c)));

            const char* targetBackend = nullptr;
            if (b == "cpu") {
                targetBackend = "cpu";
            } else if (b == "npu" || b == "hexagon" || b == "qnn") {
#if defined(GGML_USE_HEXAGON) || defined(SD_USE_HEXAGON)
                targetBackend = "hexagon";
#elif defined(SD_USE_OPENCL) || defined(GGML_USE_OPENCL) || defined(SD_USE_VULKAN) || defined(GGML_USE_VULKAN)
                targetBackend = "gpu";
#else
                targetBackend = "cpu";
#endif
            } else if (b == "opencl") {
#if defined(SD_USE_OPENCL) || defined(GGML_USE_OPENCL)
                targetBackend = "opencl";
#else
                targetBackend = "gpu";
#endif
            } else {
                // "gpu", "vulkan", or "auto": use accelerated GPU backend (OpenCL0 on Adreno 830 / Vulkan0)
#if defined(SD_USE_OPENCL) || defined(GGML_USE_OPENCL) || defined(SD_USE_VULKAN) || defined(GGML_USE_VULKAN)
                targetBackend = "gpu";
#else
                targetBackend = "cpu";
#endif
            }

            sd_ctx_params_t ctx_params;
            sd_ctx_params_init(&ctx_params);
            ctx_params.model_path = modelPath.c_str();
            ctx_params.wtype = SD_TYPE_COUNT; // Preserve native model quantization (F16, Q4_0, Q8_0, etc.)
            ctx_params.enable_mmap = true;

            bool isAccelBackend = (targetBackend != nullptr && std::string(targetBackend) != "cpu");
            ctx_params.flash_attn = false;
            ctx_params.diffusion_flash_attn = false;
            ctx_params.auto_fit = true;

            // Optimal mobile CPU threads
            int hardwareThreads = static_cast<int>(std::thread::hardware_concurrency());
            ctx_params.n_threads = (hardwareThreads > 0) ? std::min(hardwareThreads / 2, 4) : 4;

        ctx_params.backend = targetBackend;
        // Leave params_backend nullptr when auto_fit is enabled so stable-diffusion.cpp
        // automatically stages weights onto GPU/NPU memory within device max-alloc limits.
        ctx_params.params_backend = isAccelBackend ? nullptr : targetBackend;

        LOGI("Initializing Stable Diffusion context (Backend: %s, Threads: %d, MMAP: true, AutoFit: true, FlashAttn: %s)...",
             targetBackend ? targetBackend : "auto", ctx_params.n_threads, isAccelBackend ? "true" : "false");

        sd_ctx_t* sd_ctx = new_sd_ctx(&ctx_params);

        // Fallback chain: Hexagon NPU -> Adreno OpenCL GPU -> Multi-threaded OpenMP CPU
        if (sd_ctx == nullptr && targetBackend != nullptr && std::string(targetBackend) != "cpu") {
            if (std::string(targetBackend) == "hexagon") {
                LOGW("Requested NPU/Hexagon backend failed at runtime. Falling back to Adreno OpenCL GPU backend...");
                ctx_params.backend = "gpu";
                ctx_params.params_backend = nullptr;
                sd_ctx = new_sd_ctx(&ctx_params);
            }
            if (sd_ctx == nullptr && std::string(targetBackend) != "opencl") {
                LOGW("Retrying with explicit OpenCL GPU backend and conservative attention settings...");
                ctx_params.backend = "opencl";
                ctx_params.params_backend = nullptr;
                ctx_params.flash_attn = false;
                ctx_params.diffusion_flash_attn = false;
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
    } catch (const std::exception& e) {
        LOGE("Unhandled C++ exception in runStableDiffusionPipeline: %s", e.what());
        sd_set_progress_callback(nullptr, nullptr);
        return false;
    } catch (...) {
        LOGE("Unknown native exception in runStableDiffusionPipeline");
        sd_set_progress_callback(nullptr, nullptr);
        return false;
    }
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_dmgallery_campfire_LocalDreamEngine_initQnnNative(
        JNIEnv* env,
        jclass clazz,
        jstring jNativeLibDir) {
    std::string nativeLibDir;
    if (jNativeLibDir != nullptr) {
        const char* chars = env->GetStringUTFChars(jNativeLibDir, nullptr);
        if (chars != nullptr) {
            nativeLibDir.assign(chars);
            env->ReleaseStringUTFChars(jNativeLibDir, chars);
        }
    }
    bool ok = ensureQnnRuntimeInitialized(nativeLibDir);
    return ok ? JNI_TRUE : JNI_FALSE;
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
