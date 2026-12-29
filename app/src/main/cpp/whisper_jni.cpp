#include <jni.h>
#include <android/log.h>
#include <algorithm>
#include <string>
#include "whisper.h"

#define TAG "WhisperJNI"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)

extern "C" {

JNIEXPORT jlong JNICALL
Java_com_dmgallery_campfire_keyboard_WhisperNative_initContext(
        JNIEnv *env,
        jobject /* thiz */,
        jstring model_path_str) {
    if (model_path_str == nullptr) {
        LOGE("initContext called with null model path");
        return 0;
    }

    const char *model_path = env->GetStringUTFChars(model_path_str, nullptr);
    if (model_path == nullptr) {
        LOGE("GetStringUTFChars failed for model path");
        return 0;
    }

    whisper_context_params cparams = whisper_context_default_params();
    cparams.use_gpu = false;
    cparams.flash_attn = true;

    LOGI("Initializing whisper context from %s", model_path);
    whisper_context *ctx = whisper_init_from_file_with_params(model_path, cparams);
    env->ReleaseStringUTFChars(model_path_str, model_path);

    if (ctx == nullptr) {
        LOGE("whisper_init_from_file_with_params returned null");
        return 0;
    }
    return reinterpret_cast<jlong>(ctx);
}

JNIEXPORT void JNICALL
Java_com_dmgallery_campfire_keyboard_WhisperNative_freeContext(
        JNIEnv * /* env */,
        jobject /* thiz */,
        jlong context_ptr) {
    if (context_ptr == 0) {
        return;
    }
    auto *ctx = reinterpret_cast<whisper_context *>(context_ptr);
    whisper_free(ctx);
    LOGI("Freed whisper context");
}

JNIEXPORT jstring JNICALL
Java_com_dmgallery_campfire_keyboard_WhisperNative_transcribe(
        JNIEnv *env,
        jobject /* thiz */,
        jlong context_ptr,
        jfloatArray audio_data,
        jint num_threads) {
    if (context_ptr == 0 || audio_data == nullptr) {
        LOGE("transcribe called with null context or audio_data");
        return nullptr;
    }

    auto *ctx = reinterpret_cast<whisper_context *>(context_ptr);
    const jsize n_samples = env->GetArrayLength(audio_data);
    if (n_samples <= 0) {
        return env->NewStringUTF("");
    }

    jfloat *samples = env->GetFloatArrayElements(audio_data, nullptr);
    if (samples == nullptr) {
        LOGE("GetFloatArrayElements returned null");
        return nullptr;
    }

    whisper_full_params params = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
    params.n_threads = std::max(1, std::min(static_cast<int>(num_threads), 8));
    params.language = "en";
    params.translate = false;
    params.no_context = true;
    params.single_segment = false;
    params.no_timestamps = true;
    params.print_special = false;
    params.print_progress = false;
    params.print_realtime = false;
    params.print_timestamps = false;
    params.suppress_blank = true;
    params.suppress_nst = true;

    const int rc = whisper_full(ctx, params, samples, static_cast<int>(n_samples));
    env->ReleaseFloatArrayElements(audio_data, samples, JNI_ABORT);

    if (rc != 0) {
        LOGE("whisper_full failed with code %d", rc);
        return nullptr;
    }

    const int n_segments = whisper_full_n_segments(ctx);
    std::string out;
    for (int i = 0; i < n_segments; ++i) {
        const char *seg = whisper_full_get_segment_text(ctx, i);
        if (seg != nullptr) {
            out += seg;
        }
    }

    return env->NewStringUTF(out.c_str());
}

} // extern "C"
