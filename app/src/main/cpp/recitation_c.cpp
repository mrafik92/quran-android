// The C interface in recitation_c.h, over recitation.h and whisper.cpp.
#include "recitation_c.h"

#include <atomic>
#include <cstdlib>
#include <cstring>
#include <string>
#include <vector>
#include "recitation.h"
#include "whisper.h"

struct recitation_recognizer {
    recitation::Recognizer recognizer;
};

static_assert(RECITATION_LOG_DEBUG == GGML_LOG_LEVEL_DEBUG && RECITATION_LOG_INFO == GGML_LOG_LEVEL_INFO &&
              RECITATION_LOG_WARN == GGML_LOG_LEVEL_WARN && RECITATION_LOG_ERROR == GGML_LOG_LEVEL_ERROR &&
              RECITATION_LOG_CONTINUED == GGML_LOG_LEVEL_CONT, "recitation_c.h's log levels must be ggml's");

namespace {

// Atomic because Android sets them each time a model loads, possibly while another thread logs.
std::atomic<recitation_log_callback> log_callback{nullptr};
std::atomic<void *> log_user_data{nullptr};

void forward_log(ggml_log_level level, const char *text, void *) {
    if (recitation_log_callback callback = log_callback.load()) callback(static_cast<int32_t>(level), text, log_user_data.load());
}

whisper_vad_context *vad(recitation_speech_detector *detector) {
    return reinterpret_cast<whisper_vad_context *>(detector);
}

}  // namespace

extern "C" {

void recitation_log_set(recitation_log_callback callback, void *user_data) {
    log_user_data.store(user_data);
    log_callback.store(callback);
    whisper_log_set(forward_log, nullptr);
}

recitation_recognizer *recitation_recognizer_load(const char *path) {
    whisper_context_params params = whisper_context_default_params();
    params.use_gpu = false;
    whisper_context *context = path ? whisper_init_from_file_with_params(path, params) : nullptr;
    if (!context) return nullptr;
    // No C++ exception may reach the caller, which is C or Kotlin.
    try {
        return new recitation_recognizer{recitation::Recognizer(context)};
    } catch (...) {
        whisper_free(context);
        return nullptr;
    }
}

void recitation_recognizer_free(recitation_recognizer *recognizer) {
    if (!recognizer) return;
    whisper_free(recognizer->recognizer.context);
    delete recognizer;
}

char *recitation_recognizer_transcribe(
    recitation_recognizer *recognizer, const float *samples, int32_t count, int32_t threads,
    const char *expected, int32_t expected_length, int32_t start, bool finished, size_t *length) {
    if (!recognizer || (!samples && count > 0)) return nullptr;
    try {
        std::vector<std::string> skeletons;
        const size_t size = expected == nullptr ? 0 : expected_length < 0 ? std::strlen(expected) : static_cast<size_t>(expected_length);
        std::string word;
        for (size_t i = 0; i <= size; i++) {
            if (i < size && expected[i] != ' ') {
                word += expected[i];
            } else if (!word.empty()) {
                skeletons.push_back(word);
                word.clear();
            }
        }

        std::string words;
        if (!recitation::transcribe(recognizer->recognizer, samples, count, threads, skeletons, start, finished, words)) return nullptr;
        char *text = static_cast<char *>(std::malloc(words.size() + 1));
        if (!text) return nullptr;
        std::memcpy(text, words.data(), words.size());
        text[words.size()] = '\0';
        if (length) *length = words.size();
        return text;
    } catch (...) {
        return nullptr;
    }
}

void recitation_text_free(char *text) {
    std::free(text);
}

recitation_speech_detector *recitation_speech_detector_load(const char *path) {
    if (!path) return nullptr;
    whisper_vad_context_params params = whisper_vad_default_context_params();
    params.n_threads = 1;
    params.use_gpu = false;
    return reinterpret_cast<recitation_speech_detector *>(whisper_vad_init_from_file_with_params(path, params));
}

void recitation_speech_detector_free(recitation_speech_detector *detector) {
    whisper_vad_free(vad(detector));
}

void recitation_speech_detector_reset(recitation_speech_detector *detector) {
    if (detector) whisper_vad_reset_state(vad(detector));
}

float recitation_speech_detector_probability(recitation_speech_detector *detector, const float *samples, int32_t count) {
    whisper_vad_context *context = vad(detector);
    if (!context || (!samples && count > 0)) return -1.0f;
    if (!whisper_vad_detect_speech_no_reset(context, samples, count) || whisper_vad_n_probs(context) == 0) return -1.0f;
    return whisper_vad_probs(context)[whisper_vad_n_probs(context) - 1];
}

}  // extern "C"
