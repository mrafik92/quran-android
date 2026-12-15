// Bridges the recitation recognizer to Kotlin through the C interface in recitation_c.h, which iOS shares.
#include <jni.h>
#include <android/log.h>
#include "recitation_c.h"

namespace {

// Warnings, errors and their continued lines go to logcat.
void quiet_log(int32_t level, const char *text, void *) {
    if (level >= RECITATION_LOG_WARN) __android_log_print(ANDROID_LOG_WARN, "Recognizer", "%s", text);
}

}  // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_io_github_mrafik92_quran_WhisperRecognizer_nativeLoad(JNIEnv *env, jclass, jstring path) {
    recitation_log_set(quiet_log, nullptr);
    const char *model = env->GetStringUTFChars(path, nullptr);
    recitation_recognizer *recognizer = recitation_recognizer_load(model);
    env->ReleaseStringUTFChars(path, model);
    return reinterpret_cast<jlong>(recognizer);
}

extern "C" JNIEXPORT void JNICALL
Java_io_github_mrafik92_quran_WhisperRecognizer_nativeFree(JNIEnv *, jclass, jlong handle) {
    recitation_recognizer_free(reinterpret_cast<recitation_recognizer *>(handle));
}

// Returns the heard words as recitation::transcribe writes them, or null when recognition fails. [expected] holds
// the skeletons of the words the reciter should say, as UTF-8 separated by spaces, and [start] the next one's index.
// [finished] is whether the piece of speech has ended, rather than being a preview.
extern "C" JNIEXPORT jbyteArray JNICALL
Java_io_github_mrafik92_quran_WhisperRecognizer_nativeTranscribe(
    JNIEnv *env, jclass, jlong handle, jfloatArray audio, jint threads, jbyteArray expected, jint start, jboolean finished) {
    jsize length = env->GetArrayLength(expected);
    jbyte *bytes = env->GetByteArrayElements(expected, nullptr);
    jsize count = env->GetArrayLength(audio);
    jfloat *samples = env->GetFloatArrayElements(audio, nullptr);
    size_t size = 0;
    char *words = recitation_recognizer_transcribe(
        reinterpret_cast<recitation_recognizer *>(handle), samples, count, threads,
        reinterpret_cast<const char *>(bytes), length, start, finished, &size);
    env->ReleaseFloatArrayElements(audio, samples, JNI_ABORT);
    env->ReleaseByteArrayElements(expected, bytes, JNI_ABORT);
    if (!words) return nullptr;
    jbyteArray result = env->NewByteArray(static_cast<jsize>(size));
    env->SetByteArrayRegion(result, 0, static_cast<jsize>(size), reinterpret_cast<const jbyte *>(words));
    recitation_text_free(words);
    return result;
}

// Silero voice activity detection, for telling speech from background noise as the audio arrives.

extern "C" JNIEXPORT jlong JNICALL
Java_io_github_mrafik92_quran_SpeechDetector_nativeLoad(JNIEnv *env, jclass, jstring path) {
    recitation_log_set(quiet_log, nullptr);
    const char *model = env->GetStringUTFChars(path, nullptr);
    recitation_speech_detector *detector = recitation_speech_detector_load(model);
    env->ReleaseStringUTFChars(path, model);
    return reinterpret_cast<jlong>(detector);
}

extern "C" JNIEXPORT void JNICALL
Java_io_github_mrafik92_quran_SpeechDetector_nativeFree(JNIEnv *, jclass, jlong handle) {
    recitation_speech_detector_free(reinterpret_cast<recitation_speech_detector *>(handle));
}

extern "C" JNIEXPORT void JNICALL
Java_io_github_mrafik92_quran_SpeechDetector_nativeReset(JNIEnv *, jclass, jlong handle) {
    recitation_speech_detector_reset(reinterpret_cast<recitation_speech_detector *>(handle));
}

// Returns the probability that a 512-sample frame is speech, keeping the model's state from earlier frames.
extern "C" JNIEXPORT jfloat JNICALL
Java_io_github_mrafik92_quran_SpeechDetector_nativeProbability(JNIEnv *env, jclass, jlong handle, jfloatArray audio) {
    jsize count = env->GetArrayLength(audio);
    jfloat *samples = env->GetFloatArrayElements(audio, nullptr);
    float probability = recitation_speech_detector_probability(reinterpret_cast<recitation_speech_detector *>(handle), samples, count);
    env->ReleaseFloatArrayElements(audio, samples, JNI_ABORT);
    return probability;
}
