/* A plain C interface to the recitation recognizer in recitation.h and to Silero speech detection, both on
 * whisper.cpp. recitation_jni.cpp calls it on Android and Kotlin/Native cinterop calls it on iOS, so both run one
 * implementation. Handles must be used from one thread at a time, and different handles may run at once. A NULL
 * handle is safe everywhere: freeing it does nothing, and the other calls fail as described. No C++ exception leaves
 * these functions. */
#ifndef QURAN_RECITATION_C_H
#define QURAN_RECITATION_C_H

#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

/* whisper.cpp's log levels, which are ggml's. A continued line carries on the previous line at its level. */
#define RECITATION_LOG_DEBUG 1
#define RECITATION_LOG_INFO 2
#define RECITATION_LOG_WARN 3
#define RECITATION_LOG_ERROR 4
#define RECITATION_LOG_CONTINUED 5

/* Receives whisper.cpp's log lines, with one of the levels above. */
typedef void (*recitation_log_callback)(int32_t level, const char *text, void *user_data);

/* Sends whisper.cpp's log to [callback], or drops it when [callback] is NULL. Applies to every handle. The callback
 * may be called on any thread that loads or runs a model. */
void recitation_log_set(recitation_log_callback callback, void *user_data);

typedef struct recitation_recognizer recitation_recognizer;

/* Loads a ggml Whisper model on the CPU, or returns NULL when it can't. */
recitation_recognizer *recitation_recognizer_load(const char *path);

void recitation_recognizer_free(recitation_recognizer *recognizer);

/* Transcribes [count] samples of 16 kHz mono audio between -1 and 1 on [threads] threads. [expected] holds the
 * skeletons of the words the reciter should say, as UTF-8 separated by spaces, [expected_length] its length in bytes
 * or -1 when it ends with a NUL, and [start] the index of the one said next. [finished] is whether the piece of
 * speech has ended, rather than being a preview.
 *
 * Returns the heard words as UTF-8, one a line as "word<TAB>probability", with a NUL after them, and stores their
 * length in bytes without the NUL in [length] when it isn't NULL. Returns NULL, leaving [length] alone, when
 * recognition fails. The caller owns the text and frees it with recitation_text_free. */
char *recitation_recognizer_transcribe(
    recitation_recognizer *recognizer, const float *samples, int32_t count, int32_t threads,
    const char *expected, int32_t expected_length, int32_t start, bool finished, size_t *length);

/* Frees text from recitation_recognizer_transcribe. NULL does nothing. */
void recitation_text_free(char *text);

typedef struct recitation_speech_detector recitation_speech_detector;

/* Loads a Silero voice activity model on one CPU thread, or returns NULL when it can't. */
recitation_speech_detector *recitation_speech_detector_load(const char *path);

void recitation_speech_detector_free(recitation_speech_detector *detector);

/* Forgets the earlier frames, for the start of a new stream of audio. */
void recitation_speech_detector_reset(recitation_speech_detector *detector);

/* Returns the probability that the next frame of [count] samples, normally 512, is speech, keeping the model's
 * state from earlier frames, or -1 when detection fails. */
float recitation_speech_detector_probability(recitation_speech_detector *detector, const float *samples, int32_t count);

#ifdef __cplusplus
}
#endif

#endif
