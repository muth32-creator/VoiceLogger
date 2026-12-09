// JNI bridge between Kotlin (WhisperLib.kt) and whisper.cpp.
//
// Kotlin passes 16 kHz mono float audio (at most ~30 s at a time); whisper.cpp returns
// text segments with start/end times. Text is returned as UTF-8 bytes (not jstring)
// so that Tamil and other scripts are decoded safely on the Kotlin side.

#include <jni.h>
#include <atomic>
#include <cstdio>
#include <cstring>
#include <string>

#include "whisper.h"

#ifdef __ANDROID__
#include <android/log.h>
#define LOG_TAG "WhisperJNI"
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, LOG_TAG, __VA_ARGS__)
#else
#define LOGW(...) std::fprintf(stderr, __VA_ARGS__)
#endif

namespace {

std::atomic<bool> g_abort{false};

bool abort_callback(void * /*user_data*/) {
    return g_abort.load();
}

// Only pass warnings and errors from whisper.cpp to the log (it is very chatty otherwise).
void log_callback(enum ggml_log_level level, const char * text, void * /*user_data*/) {
    if (level == GGML_LOG_LEVEL_WARN || level == GGML_LOG_LEVEL_ERROR) {
        LOGW("%s", text);
    }
}

whisper_context * as_ctx(jlong ptr) {
    return reinterpret_cast<whisper_context *>(ptr);
}

jbyteArray to_bytes(JNIEnv * env, const char * text) {
    if (text == nullptr) text = "";
    const auto len = static_cast<jsize>(std::strlen(text));
    jbyteArray out = env->NewByteArray(len);
    if (out != nullptr && len > 0) {
        env->SetByteArrayRegion(out, 0, len, reinterpret_cast<const jbyte *>(text));
    }
    return out;
}

} // namespace

extern "C" {

JNIEXPORT jlong JNICALL
Java_com_voicelogger_app_transcription_WhisperLib_nativeInit(JNIEnv * env, jclass, jstring model_path) {
    whisper_log_set(log_callback, nullptr);
    const char * path = env->GetStringUTFChars(model_path, nullptr);
    whisper_context_params cparams = whisper_context_default_params();
    cparams.use_gpu = false;
    whisper_context * ctx = whisper_init_from_file_with_params(path, cparams);
    env->ReleaseStringUTFChars(model_path, path);
    return reinterpret_cast<jlong>(ctx);
}

JNIEXPORT void JNICALL
Java_com_voicelogger_app_transcription_WhisperLib_nativeFree(JNIEnv *, jclass, jlong ctx) {
    if (ctx != 0) whisper_free(as_ctx(ctx));
}

// Returns the number of segments, or a negative number on failure.
JNIEXPORT jint JNICALL
Java_com_voicelogger_app_transcription_WhisperLib_nativeTranscribe(
        JNIEnv * env, jclass, jlong ctx_ptr, jfloatArray samples,
        jstring language, jboolean translate, jint threads) {
    whisper_context * ctx = as_ctx(ctx_ptr);
    if (ctx == nullptr) return -1;

    const char * lang_chars = env->GetStringUTFChars(language, nullptr);
    std::string lang(lang_chars);  // "auto", "en", "ta", …
    env->ReleaseStringUTFChars(language, lang_chars);

    whisper_full_params p = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
    p.n_threads        = threads;
    p.translate        = translate == JNI_TRUE;
    p.language         = lang.c_str();
    p.detect_language  = false;   // true would ONLY detect the language, without transcribing
    p.no_context       = true;    // each piece on its own: stops mistakes spreading
    p.single_segment   = false;
    p.print_special    = false;
    p.print_progress   = false;
    p.print_realtime   = false;
    p.print_timestamps = false;
    p.suppress_blank   = true;
    p.greedy.best_of   = 1;       // faster on phones
    p.abort_callback   = abort_callback;
    p.abort_callback_user_data = nullptr;

    g_abort.store(false);
    const jsize n = env->GetArrayLength(samples);
    jfloat * data = env->GetFloatArrayElements(samples, nullptr);
    const int rc = whisper_full(ctx, p, data, n);
    env->ReleaseFloatArrayElements(samples, data, JNI_ABORT);
    if (rc != 0) return -2;
    return whisper_full_n_segments(ctx);
}

JNIEXPORT jbyteArray JNICALL
Java_com_voicelogger_app_transcription_WhisperLib_nativeSegmentText(JNIEnv * env, jclass, jlong ctx, jint i) {
    return to_bytes(env, whisper_full_get_segment_text(as_ctx(ctx), i));
}

// Start / end of a segment, in milliseconds from the start of the audio passed in.
JNIEXPORT jlong JNICALL
Java_com_voicelogger_app_transcription_WhisperLib_nativeSegmentStartMs(JNIEnv *, jclass, jlong ctx, jint i) {
    return static_cast<jlong>(whisper_full_get_segment_t0(as_ctx(ctx), i)) * 10;
}

JNIEXPORT jlong JNICALL
Java_com_voicelogger_app_transcription_WhisperLib_nativeSegmentEndMs(JNIEnv *, jclass, jlong ctx, jint i) {
    return static_cast<jlong>(whisper_full_get_segment_t1(as_ctx(ctx), i)) * 10;
}

JNIEXPORT jbyteArray JNICALL
Java_com_voicelogger_app_transcription_WhisperLib_nativeDetectedLanguage(JNIEnv * env, jclass, jlong ctx) {
    const int id = whisper_full_lang_id(as_ctx(ctx));
    return to_bytes(env, id >= 0 ? whisper_lang_str(id) : "");
}

JNIEXPORT void JNICALL
Java_com_voicelogger_app_transcription_WhisperLib_nativeAbort(JNIEnv *, jclass) {
    g_abort.store(true);
}

JNIEXPORT jbyteArray JNICALL
Java_com_voicelogger_app_transcription_WhisperLib_nativeSystemInfo(JNIEnv * env, jclass) {
    return to_bytes(env, whisper_print_system_info());
}

} // extern "C"
