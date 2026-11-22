// Bridges the recitation recognizer to whisper.cpp: loads a model and transcribes 16 kHz mono audio.
#include <jni.h>
#include <android/log.h>
#include <algorithm>
#include <cmath>
#include <string>
#include "whisper.h"

namespace {

void quiet_log(ggml_log_level level, const char *text, void *) {
    if (level >= GGML_LOG_LEVEL_WARN) __android_log_print(ANDROID_LOG_WARN, "Recognizer", "%s", text);
}

}  // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_io_github_mrafik92_quran_WhisperRecognizer_nativeLoad(JNIEnv *env, jclass, jstring path) {
    whisper_log_set(quiet_log, nullptr);
    const char *model = env->GetStringUTFChars(path, nullptr);
    whisper_context_params params = whisper_context_default_params();
    params.use_gpu = false;
    whisper_context *context = whisper_init_from_file_with_params(model, params);
    env->ReleaseStringUTFChars(path, model);
    return reinterpret_cast<jlong>(context);
}

extern "C" JNIEXPORT void JNICALL
Java_io_github_mrafik92_quran_WhisperRecognizer_nativeFree(JNIEnv *, jclass, jlong handle) {
    whisper_free(reinterpret_cast<whisper_context *>(handle));
}

// Returns the heard words as UTF-8, one per line as "word<TAB>probability", where a word's probability is the
// lowest of its tokens. Returns null when recognition fails. Tokens can split a letter's bytes, so the text is
// returned as bytes rather than as a Java string.
extern "C" JNIEXPORT jbyteArray JNICALL
Java_io_github_mrafik92_quran_WhisperRecognizer_nativeTranscribe(
    JNIEnv *env, jclass, jlong handle, jfloatArray audio, jint threads) {
    auto *context = reinterpret_cast<whisper_context *>(handle);
    whisper_full_params params = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
    params.language = "ar";
    params.n_threads = threads;
    params.no_context = true;
    params.no_timestamps = true;
    params.single_segment = true;
    params.print_progress = false;
    params.print_realtime = false;
    params.print_special = false;
    params.print_timestamps = false;
    params.suppress_blank = true;
    // Retrying at higher temperatures when unsure multiplies the time a preview of half a phrase takes, and
    // the matcher already allows for words the recognizer gets wrong.
    params.temperature_inc = 0.0f;

    jsize count = env->GetArrayLength(audio);
    // Whisper encodes 30 seconds whatever the audio's length. Encode only the audio, with a margin, since the
    // encoder's time grows with its context: 2 seconds encode about ten times faster. A context only just covering
    // the audio makes the decoder repeat itself.
    const float seconds = static_cast<float>(count) / WHISPER_SAMPLE_RATE;
    params.audio_ctx = std::min(1500, static_cast<int>(std::ceil((seconds * 75.0f + 64.0f) / 64.0f)) * 64);
    // A recitation runs a few tokens a second, so many more means the decoder is looping.
    params.max_tokens = static_cast<int>(seconds * 30.0f) + 48;
    jfloat *samples = env->GetFloatArrayElements(audio, nullptr);
    int result = whisper_full(context, params, samples, count);
    env->ReleaseFloatArrayElements(audio, samples, JNI_ABORT);
    if (result != 0) return nullptr;

    const whisper_token end = whisper_token_eot(context);
    std::string words;
    std::string word;
    float lowest = 1.0f;
    auto finish = [&] {
        if (!word.empty()) words += word + "\t" + std::to_string(lowest) + "\n";
        word.clear();
        lowest = 1.0f;
    };
    for (int segment = 0; segment < whisper_full_n_segments(context); segment++) {
        // Segments end at word boundaries, so each starts a new word.
        finish();
        for (int token = 0; token < whisper_full_n_tokens(context, segment); token++) {
            if (whisper_full_get_token_id(context, segment, token) >= end) continue;
            std::string text = whisper_full_get_token_text(context, segment, token);
            if (!text.empty() && text[0] == ' ') {
                finish();
                text.erase(0, 1);
            }
            if (text.empty()) continue;
            word += text;
            lowest = std::min(lowest, whisper_full_get_token_p(context, segment, token));
        }
    }
    finish();
    jbyteArray bytes = env->NewByteArray(static_cast<jsize>(words.size()));
    env->SetByteArrayRegion(bytes, 0, static_cast<jsize>(words.size()), reinterpret_cast<const jbyte *>(words.data()));
    return bytes;
}

// Silero voice activity detection, for telling speech from background noise as the audio arrives.

extern "C" JNIEXPORT jlong JNICALL
Java_io_github_mrafik92_quran_SpeechDetector_nativeLoad(JNIEnv *env, jclass, jstring path) {
    whisper_log_set(quiet_log, nullptr);
    const char *model = env->GetStringUTFChars(path, nullptr);
    whisper_vad_context_params params = whisper_vad_default_context_params();
    params.n_threads = 1;
    params.use_gpu = false;
    whisper_vad_context *context = whisper_vad_init_from_file_with_params(model, params);
    env->ReleaseStringUTFChars(path, model);
    return reinterpret_cast<jlong>(context);
}

extern "C" JNIEXPORT void JNICALL
Java_io_github_mrafik92_quran_SpeechDetector_nativeFree(JNIEnv *, jclass, jlong handle) {
    whisper_vad_free(reinterpret_cast<whisper_vad_context *>(handle));
}

extern "C" JNIEXPORT void JNICALL
Java_io_github_mrafik92_quran_SpeechDetector_nativeReset(JNIEnv *, jclass, jlong handle) {
    whisper_vad_reset_state(reinterpret_cast<whisper_vad_context *>(handle));
}

// Returns the probability that a 512-sample frame is speech, keeping the model's state from earlier frames.
extern "C" JNIEXPORT jfloat JNICALL
Java_io_github_mrafik92_quran_SpeechDetector_nativeProbability(JNIEnv *env, jclass, jlong handle, jfloatArray audio) {
    auto *context = reinterpret_cast<whisper_vad_context *>(handle);
    jsize count = env->GetArrayLength(audio);
    jfloat *samples = env->GetFloatArrayElements(audio, nullptr);
    bool ok = whisper_vad_detect_speech_no_reset(context, samples, count);
    env->ReleaseFloatArrayElements(audio, samples, JNI_ABORT);
    if (!ok || whisper_vad_n_probs(context) == 0) return -1.0f;
    return whisper_vad_probs(context)[whisper_vad_n_probs(context) - 1];
}
