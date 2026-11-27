// Bridges the recitation recognizer to whisper.cpp: loads a model and transcribes 16 kHz mono audio.
#include <jni.h>
#include <android/log.h>
#include <string>
#include <vector>
#include "recitation.h"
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
    return context ? reinterpret_cast<jlong>(new recitation::Recognizer(context)) : 0;
}

extern "C" JNIEXPORT void JNICALL
Java_io_github_mrafik92_quran_WhisperRecognizer_nativeFree(JNIEnv *, jclass, jlong handle) {
    auto *recognizer = reinterpret_cast<recitation::Recognizer *>(handle);
    whisper_free(recognizer->context);
    delete recognizer;
}

// Returns the heard words as recitation::transcribe writes them, or null when recognition fails. [expected] holds
// the skeletons of the words the reciter should say, as UTF-8 separated by spaces, and [start] the next one's index.
// [finished] is whether the piece of speech has ended, rather than being a preview.
extern "C" JNIEXPORT jbyteArray JNICALL
Java_io_github_mrafik92_quran_WhisperRecognizer_nativeTranscribe(
    JNIEnv *env, jclass, jlong handle, jfloatArray audio, jint threads, jbyteArray expected, jint start, jboolean finished) {
    std::vector<std::string> skeletons;
    jsize length = env->GetArrayLength(expected);
    jbyte *bytes = env->GetByteArrayElements(expected, nullptr);
    std::string word;
    for (jsize i = 0; i <= length; i++) {
        if (i < length && bytes[i] != ' ') {
            word += static_cast<char>(bytes[i]);
        } else if (!word.empty()) {
            skeletons.push_back(word);
            word.clear();
        }
    }
    env->ReleaseByteArrayElements(expected, bytes, JNI_ABORT);

    jsize count = env->GetArrayLength(audio);
    jfloat *samples = env->GetFloatArrayElements(audio, nullptr);
    std::string words;
    bool heard = recitation::transcribe(*reinterpret_cast<recitation::Recognizer *>(handle), samples, count, threads, skeletons, start, finished, words);
    env->ReleaseFloatArrayElements(audio, samples, JNI_ABORT);
    if (!heard) return nullptr;
    jbyteArray result = env->NewByteArray(static_cast<jsize>(words.size()));
    env->SetByteArrayRegion(result, 0, static_cast<jsize>(words.size()), reinterpret_cast<const jbyte *>(words.data()));
    return result;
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
