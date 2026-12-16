/* Checks the C interface in app/src/main/cpp/recitation_c.h on this computer, as iOS calls it: loads both models,
 * runs speech detection, and transcribes a recitation guided by its words, which must all come back in order.
 * It is plain C so the header is checked as cinterop reads it. scripts/test_recitation_host.sh runs it.
 *
 *   host_test <whisper model> <silero model> <audio> <skeletons>
 *
 * The audio is raw 16 kHz mono float32, and the skeletons the ayah's words as RecitationMatcher.kt writes them,
 * separated by spaces. */
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>
#include "recitation_c.h"

#define FRAME 512

static int failures = 0;

static void check(int ok, const char *what) {
    printf("%s: %s\n", ok ? "ok" : "FAILED", what);
    if (!ok) failures++;
}

static double now(void) {
    struct timespec time;
    clock_gettime(CLOCK_MONOTONIC, &time);
    return time.tv_sec + time.tv_nsec / 1e9;
}

static void log_warnings(int32_t level, const char *text, void *user_data) {
    (void) user_data;
    if (level >= RECITATION_LOG_WARN) fputs(text, stderr);
}

static float *read_audio(const char *path, int32_t *count) {
    FILE *file = fopen(path, "rb");
    if (!file) return NULL;
    fseek(file, 0, SEEK_END);
    long size = ftell(file);
    fseek(file, 0, SEEK_SET);
    float *samples = malloc((size_t) size);
    *count = (int32_t) (size / (long) sizeof(float));
    if (samples && fread(samples, sizeof(float), (size_t) *count, file) != (size_t) *count) {
        free(samples);
        samples = NULL;
    }
    fclose(file);
    return samples;
}

/* Decodes one UTF-8 letter at [text], storing its length in [size]. */
static unsigned letter_at(const unsigned char *text, int *size) {
    if (text[0] < 0x80) return *size = 1, text[0];
    if ((text[0] & 0xE0) == 0xC0 && text[1]) return *size = 2, ((text[0] & 0x1Fu) << 6) | (text[1] & 0x3Fu);
    if ((text[0] & 0xF0) == 0xE0 && text[1] && text[2]) return *size = 3, ((text[0] & 0x0Fu) << 12) | ((text[1] & 0x3Fu) << 6) | (text[2] & 0x3Fu);
    return *size = 1, 0xFFFD;
}

/* A rough skeleton of a heard word: its letters without harakat, Quranic marks, tatweel or alif, with alif maqsura
 * as ya and ta marbuta as ha. It is enough to compare with RecitationMatcher.kt's skeletons for the words used here. */
static void rough_skeleton(const char *word, char *out, size_t capacity) {
    size_t length = 0;
    const unsigned char *at = (const unsigned char *) word;
    while (*at) {
        int size;
        unsigned letter = letter_at(at, &size);
        int keep = !((letter >= 0x064B && letter <= 0x065F) || letter == 0x0670 || (letter >= 0x06D6 && letter <= 0x06ED) ||
                     letter == 0x0640 || letter == 0x0627 || letter == 0x0623 || letter == 0x0625 || letter == 0x0622 ||
                     letter == 0x0671 || letter == 0x0672 || letter == 0x0673 || letter == 0x0621 || letter == 0x0626);
        const unsigned char *bytes = at;
        unsigned char replaced[2];
        if (letter == 0x0649 || letter == 0x0629) {
            unsigned to = letter == 0x0649 ? 0x064A : 0x0647;
            replaced[0] = (unsigned char) (0xC0 | (to >> 6));
            replaced[1] = (unsigned char) (0x80 | (to & 0x3F));
            bytes = replaced;
        }
        if (keep && length + (size_t) size < capacity) {
            memcpy(out + length, bytes, (size_t) size);
            length += (size_t) size;
        }
        at += size;
    }
    out[length] = '\0';
}

int main(int argc, char **argv) {
    if (argc < 5) {
        fprintf(stderr, "usage: host_test <whisper model> <silero model> <audio> <skeletons>\n");
        return 2;
    }
    recitation_log_set(log_warnings, NULL);
    const char *skeletons = argv[4];
    int32_t count = 0;
    float *audio = read_audio(argv[3], &count);
    if (!audio || count < FRAME) {
        fprintf(stderr, "could not read %s\n", argv[3]);
        return 2;
    }

    fprintf(stderr, "Two warnings about missing models follow, as expected.\n");
    check(recitation_recognizer_load("/nonexistent/model.bin") == NULL, "a missing model loads as NULL");
    check(recitation_speech_detector_load("/nonexistent/vad.bin") == NULL, "a missing detector loads as NULL");

    recitation_speech_detector *detector = recitation_speech_detector_load(argv[2]);
    check(detector != NULL, "the speech detector loads");
    if (detector) {
        float silence[FRAME] = {0};
        float quiet = 1.0f;
        for (int i = 0; i < 8; i++) {
            float probability = recitation_speech_detector_probability(detector, silence, FRAME);
            if (probability < quiet) quiet = probability;
        }
        recitation_speech_detector_reset(detector);
        float loudest = -1.0f;
        int frames = 0, speech = 0;
        for (int32_t at = 0; at + FRAME <= count; at += FRAME, frames++) {
            float probability = recitation_speech_detector_probability(detector, audio + at, FRAME);
            if (probability > loudest) loudest = probability;
            if (probability > 0.5f) speech++;
        }
        printf("speech detection: silence %.3f, recitation at most %.3f, %d of %d frames speech\n", quiet, loudest, speech, frames);
        check(quiet >= 0.0f && quiet < 0.2f, "silence is not speech");
        /* Recordings end in a pause, which is long for a slow reciter. */
        check(loudest > 0.8f && speech * 3 > frames, "a third of the recitation or more is speech");
        recitation_speech_detector_free(detector);
    }

    recitation_recognizer *recognizer = recitation_recognizer_load(argv[1]);
    check(recognizer != NULL, "the recognizer loads");
    if (recognizer) {
        size_t length = 0;
        double started = now();
        char *words = recitation_recognizer_transcribe(recognizer, audio, count, 4, skeletons, -1, 0, true, &length);
        /* The same measure as the app's log and the iOS simulator test, to compare the platforms. */
        printf("recognized %.1f s of speech in %.2f s\n", count / 16000.0, now() - started);
        check(words != NULL && strlen(words) == length, "a finished piece is transcribed");
        if (words) {
            printf("heard:\n%s", words);
            /* Every expected word must come back, in order, with a probability after a tab. */
            char expected[1024];
            snprintf(expected, sizeof expected, "%s", skeletons);
            char *line = words;
            int matched = 0, total = 0, well_formed = 1;
            for (char *skeleton = strtok(expected, " "); skeleton; skeleton = strtok(NULL, " ")) {
                total++;
                while (line && *line) {
                    char *next = strchr(line, '\n');
                    if (next) *next = '\0';
                    char *tab = strrchr(line, '\t');
                    if (!tab) well_formed = 0;
                    else *tab = '\0';
                    char heard[256];
                    rough_skeleton(line, heard, sizeof heard);
                    line = next ? next + 1 : NULL;
                    if (strcmp(heard, skeleton) == 0) {
                        matched++;
                        break;
                    }
                }
            }
            printf("matched %d of %d expected words\n", matched, total);
            check(well_formed, "each heard word has a probability");
            check(total > 0 && matched == total, "every expected word is heard, in order");
            recitation_text_free(words);
        }

        /* The expected words may also be given with their length, and a preview of the first half must work. */
        char *terminated = recitation_recognizer_transcribe(recognizer, audio, count, 4, skeletons, -1, 0, true, NULL);
        char *sized = recitation_recognizer_transcribe(recognizer, audio, count, 4, skeletons, (int32_t) strlen(skeletons), 0, true, NULL);
        check(terminated != NULL && sized != NULL && strcmp(terminated, sized) == 0, "the expected words' length may be given");
        recitation_text_free(terminated);
        recitation_text_free(sized);
        char *preview = recitation_recognizer_transcribe(recognizer, audio, count / 2, 4, skeletons, -1, 0, false, NULL);
        check(preview != NULL, "a preview is transcribed");
        if (preview) printf("preview of the first half:\n%s", preview);
        recitation_text_free(preview);
        char *unguided = recitation_recognizer_transcribe(recognizer, audio, count, 4, NULL, 0, 0, true, NULL);
        check(unguided != NULL, "a piece is transcribed with no expected words");
        recitation_text_free(unguided);
        recitation_recognizer_free(recognizer);
    }
    float frame[FRAME] = {0};
    check(recitation_recognizer_transcribe(NULL, frame, FRAME, 1, skeletons, -1, 0, true, NULL) == NULL,
          "transcribing with no recognizer fails");
    check(recitation_speech_detector_probability(NULL, frame, FRAME) < 0.0f, "detecting with no detector fails");
    recitation_speech_detector_reset(NULL);
    recitation_recognizer_free(NULL);
    recitation_speech_detector_free(NULL);
    recitation_text_free(NULL);
    free(audio);

    printf(failures ? "%d checks failed\n" : "all checks passed\n", failures);
    return failures ? 1 : 0;
}
