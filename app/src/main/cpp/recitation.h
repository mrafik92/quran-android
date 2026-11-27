// Recitation recognition on whisper.cpp, without JNI so the evaluation in scripts/recitation_eval runs the same code.
//
// The recognizer is told which words the reciter is expected to say next. Where it is nearly undecided between
// the expected word and something else, it takes the expected word, which is how a listener who knows the passage
// hears an unclear voice. Where it clearly hears something else, that stands, so a real mistake still shows.
#pragma once

#include <algorithm>
#include <cmath>
#include <string>
#include <vector>
#include "whisper.h"

namespace recitation {

// How much likelier, in nats of logit, another token may be for the expected word to still be taken. Measured in
// scripts/recitation_eval/README.md: 5 reveals the most of an ordinary voice without hiding slips between similar ayat.
constexpr float GuideMargin = 5.0f;
// The least encoder context for a finished piece, of Whisper's 1500 frames for 30 seconds.
constexpr int FinishedContext = 768;
constexpr int SkipAhead = 8;
constexpr int RepeatBack = 12;

// A token's letters as the matcher's skeleton sees them, with alif kept as one letter until a word is whole.
struct TokenLetters {
    bool space = false;  // Starts a new word.
    bool arabic = false;  // Nothing but Arabic letters and marks.
    bool silent = true;  // Only marks and alif, which the skeleton leaves out, so it fits any word.
    std::u32string letters;
};

constexpr char32_t Alif = 0x0627, Lam = 0x0644, Waw = 0x0648, Ya = 0x064A;

inline bool decodeUtf8(const std::string &text, size_t at, std::u32string &out) {
    while (at < text.size()) {
        const unsigned char lead = text[at];
        const int length = lead < 0x80 ? 1 : (lead >> 5) == 0x6 ? 2 : (lead >> 4) == 0xE ? 3 : (lead >> 3) == 0x1E ? 4 : 0;
        if (length == 0 || at + length > text.size()) return false;
        char32_t letter = length == 1 ? lead : lead & (0xFF >> (length + 1));
        for (int i = 1; i < length; i++) {
            if ((text[at + i] & 0xC0) != 0x80) return false;
            letter = (letter << 6) | (text[at + i] & 0x3F);
        }
        out.push_back(letter);
        at += length;
    }
    return true;
}

// Tokens can split a letter's bytes or hold other scripts. Those are never an expected word.
inline TokenLetters tokenLetters(const std::string &text) {
    TokenLetters token;
    token.space = !text.empty() && text[0] == ' ';
    std::u32string letters;
    if (!decodeUtf8(text, token.space ? 1 : 0, letters)) return token;
    for (char32_t letter : letters) {
        const bool mark = (letter >= 0x064B && letter <= 0x065F) || letter == 0x0670 || letter == 0x0640 ||
            (letter >= 0x06D6 && letter <= 0x06ED);
        if (mark) continue;
        const bool alif = letter == 0x0621 || letter == 0x0622 || letter == 0x0623 || letter == 0x0625 ||
            letter == 0x0626 || letter == Alif || letter == 0x0671;
        if (alif) letter = Alif;
        else if (letter == 0x0624) letter = Waw;
        else if (letter == 0x0629) letter = 0x0647;
        else if (letter == 0x0649 || letter == 0x06CC) letter = Ya;
        else if (!((letter >= 0x0628 && letter <= 0x063A) || (letter >= 0x0641 && letter <= Ya))) return token;
        token.letters.push_back(letter);
        if (letter != Alif) token.silent = false;
    }
    token.arabic = true;
    return token;
}

// A loaded model with its tokens' letters.
struct Recognizer {
    whisper_context *context = nullptr;
    std::vector<TokenLetters> tokens;

    explicit Recognizer(whisper_context *loaded) : context(loaded) {
        const int end = whisper_token_eot(context);
        for (int token = 0; token < end; token++) tokens.push_back(tokenLetters(whisper_token_to_str(context, token)));
    }
};

// Follows the decoder through the expected words and nudges it toward them.
struct Guide {
    const std::vector<TokenLetters> *tokens = nullptr;
    // Skeletons of the expected words, as RecitationMatcher.kt's recitationSkeleton writes them.
    std::vector<std::u32string> expected;
    // Index of the word the reciter should say next. Earlier words are there to recognize a repetition.
    int start = 0;
    // The token the guide chose at each place among the decoded tokens, or -1, and its real probability.
    std::vector<whisper_token> chosen;
    std::vector<float> probability;

    // The skeletons a heard word may have: without alif and with one of a doubled waw or ya, and with or without
    // the second lam of words such as الليل, which the Uthmani spelling writes with one.
    static void skeletons(const std::u32string &word, std::u32string out[2]) {
        for (int form = 0; form < 2; form++) {
            out[form].clear();
            size_t prefix = !word.empty() && (word[0] == Waw || word[0] == 0x0641 || word[0] == 0x0628) ? 1 : 0;
            const bool doubled = word.size() >= prefix + 3 && word[prefix] == Alif && word[prefix + 1] == Lam && word[prefix + 2] == Lam;
            for (size_t i = 0; i < word.size(); i++) {
                const char32_t letter = word[i];
                if (letter == Alif || (form == 1 && doubled && i == prefix + 2)) continue;
                if (!out[form].empty() && out[form].back() == letter && (letter == Waw || letter == Ya)) continue;
                out[form].push_back(letter);
            }
        }
    }

    static bool begins(const std::u32string &word, const std::u32string &target) {
        std::u32string forms[2];
        skeletons(word, forms);
        for (const auto &form : forms) if (form.size() <= target.size() && target.compare(0, form.size(), form) == 0) return true;
        return false;
    }

    static bool same(const std::u32string &word, const std::u32string &target) {
        std::u32string forms[2];
        skeletons(word, forms);
        return forms[0] == target || forms[1] == target;
    }

    static size_t length(const std::u32string &word) {
        std::u32string forms[2];
        skeletons(word, forms);
        return forms[0].size();
    }

    // Adds expected word [index] to [targets], alone and said as one word with the next, as the recognizer may write it.
    void addTargets(int index, std::vector<std::u32string> &targets) const {
        if (index < 0 || index >= static_cast<int>(expected.size())) return;
        targets.push_back(expected[index]);
        if (index + 1 < static_cast<int>(expected.size())) targets.push_back(expected[index] + expected[index + 1]);
    }

    void step(const whisper_token_data *decoded, int count, float *logits, whisper_token end) {
        chosen.resize(count + 1);
        probability.resize(count + 1);
        chosen[count] = -1;
        const int size = expected.size();

        std::vector<std::u32string> words;
        std::vector<bool> arabic;
        for (int i = 0; i < count; i++) {
            if (decoded[i].id >= end) continue;
            const TokenLetters &token = (*tokens)[decoded[i].id];
            if (token.space || words.empty()) {
                words.emplace_back();
                arabic.push_back(true);
            }
            if (token.arabic) words.back() += token.letters; else arabic.back() = false;
        }
        // The recognizer repeating a word over and over is stuck. Ending here saves the seconds it would loop for.
        const size_t whole = words.empty() ? 0 : words.size() - 1;
        if (whole >= 4 && std::all_of(words.begin() + whole - 4, words.begin() + whole - 1, [&](const std::u32string &word) { return word == words[whole - 1]; })) {
            for (int token = 0; token < end; token++) logits[token] = -INFINITY;
            return;
        }
        if (size == 0) return;

        // Follow the finished words through the expected ones. After a word that is none of them, the reciter may
        // be at any of a few places.
        std::vector<int> places{start};
        bool found = false;
        std::u32string carried;
        for (size_t w = 0; w < whole; w++) {
            const std::u32string word = carried + words[w];
            carried.clear();
            int next = -1;
            if (arabic[w]) {
                for (int place : places) {
                    if (place >= size) continue;
                    if (same(word, expected[place])) next = place + 1;
                    else if (place + 1 < size && same(word, expected[place] + expected[place + 1])) next = place + 2;
                    if (next >= 0) break;
                }
                // The first part of an expected word written as two, such as يا before a name.
                if (next < 0 && length(word) > 0) {
                    for (int place : places) {
                        if (place < size && begins(word, expected[place])) {
                            carried = word;
                            places = {place};
                            break;
                        }
                    }
                    if (!carried.empty()) continue;
                }
                if (next < 0 && length(word) >= 3) {
                    const int last = *std::max_element(places.begin(), places.end());
                    const int first = *std::min_element(places.begin(), places.end());
                    for (int i = last + 1; i <= last + SkipAhead && i < size && next < 0; i++) if (same(word, expected[i])) next = i + 1;
                    for (int i = first - 1; i >= first - RepeatBack && i >= 0 && next < 0; i--) if (same(word, expected[i])) next = i + 1;
                }
            }
            if (next >= 0) {
                places = {next};
                found = true;
            } else {
                places.push_back(*std::max_element(places.begin(), places.end()) + 1);
                // Until a word is found, the reciter may still be saying something before the first one, such as
                // the basmala, so the first place stays.
                if (places.size() > 3) places.erase(places.begin() + (found ? 0 : 1));
            }
        }

        // The expected words the word being written could still become, and those that could start after it.
        const bool begun = !words.empty();
        const std::u32string current = begun ? carried + words.back() : std::u32string();
        std::vector<std::u32string> continues, starts;
        if (!begun) {
            for (int place : places) addTargets(place, continues);
        } else if (arabic.back()) {
            for (int place : places) {
                std::vector<std::u32string> targets;
                addTargets(place, targets);
                for (const auto &target : targets) if (begins(current, target)) continues.push_back(target);
                if (place < size && same(current, expected[place])) addTargets(place + 1, starts);
                if (place + 1 < size && same(current, expected[place] + expected[place + 1])) addTargets(place + 2, starts);
            }
        }
        const int first = *std::min_element(places.begin(), places.end());
        if (begun && continues.empty()) {
            // The word being written is not an expected one, so the next may be any of the places or the one after.
            for (int place : places) addTargets(place, starts);
            addTargets(*std::max_element(places.begin(), places.end()) + 1, starts);
        }
        // Saying the last word or two again is common, and must not be heard as the words after them.
        addTargets(first - 1, begun ? starts : continues);
        addTargets(first - 2, begun ? starts : continues);

        int top = 0;
        for (int token = 1; token < end; token++) if (logits[token] > logits[top]) top = token;
        // The end of the speech is never overruled, or the guide would run ahead of the reciter.
        if (logits[end] > logits[top]) return;
        // A vowel mark or an alif says nothing about which word this is. It is neither overruled nor chosen, or
        // the guide would start an expected word with an alif the recognizer never heard a letter for.
        if ((*tokens)[top].arabic && (*tokens)[top].silent) return;
        int best = -1;
        for (int token = 0; token < end; token++) {
            if (logits[token] < logits[top] - GuideMargin || (best >= 0 && logits[token] <= logits[best])) continue;
            const TokenLetters &letters = (*tokens)[token];
            if (!letters.arabic || letters.silent) continue;
            bool fits = false;
            if (!begun) {
                for (const auto &target : continues) if ((fits = begins(letters.letters, target))) break;
            } else if (letters.space) {
                for (const auto &target : starts) if ((fits = begins(letters.letters, target))) break;
                // A space inside an expected word.
                if (!fits && length(current) > 0) {
                    for (const auto &target : continues) if ((fits = !same(current, target) && begins(current + letters.letters, target))) break;
                }
            } else {
                for (const auto &target : continues) if ((fits = begins(current + letters.letters, target))) break;
            }
            if (fits) best = token;
        }
        if (best < 0 || best == top) return;
        float sum = 0.0f;
        for (int token = 0; token <= end; token++) if (logits[token] > -INFINITY) sum += std::exp(logits[token] - logits[top]);
        chosen[count] = best;
        probability[count] = std::exp(logits[best] - logits[top]) / sum;
        logits[best] = logits[top] + 20.0f;
    }
};

inline void guideStep(whisper_context *context, whisper_state *, const whisper_token_data *decoded, int count, float *logits, void *guide) {
    static_cast<Guide *>(guide)->step(decoded, count, logits, whisper_token_eot(context));
}

// Transcribes 16 kHz mono [samples], guided by the [expected] skeletons, of which the reciter should say the one at
// [start] next. A [finished] piece of speech is heard more carefully than a preview of one still being said. Returns the heard words as UTF-8, one per line as "word<TAB>probability", where a word's probability
// is the lowest of its tokens, or false when recognition fails. Tokens can split a letter's bytes, so the text is
// bytes rather than a string of letters.
inline bool transcribe(
    const Recognizer &recognizer, const float *samples, int count, int threads,
    const std::vector<std::string> &expected, int start, bool finished, std::string &words) {
    whisper_context *context = recognizer.context;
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

    // Whisper encodes 30 seconds whatever the audio's length. Encode only the audio, with a margin, since the
    // encoder's time grows with its context: 2 seconds encode about ten times faster. A context only just covering
    // the audio makes the decoder repeat itself, and the model hears an ordinary voice better with more of the
    // context it was trained with, so a finished piece gets at least half of it. That takes about twice as long,
    // which a preview can't afford twice a second.
    const float seconds = static_cast<float>(count) / WHISPER_SAMPLE_RATE;
    params.audio_ctx = std::min(1500, static_cast<int>(std::ceil((seconds * 75.0f + 64.0f) / 64.0f)) * 64);
    if (finished) params.audio_ctx = std::max(params.audio_ctx, FinishedContext);
    // A recitation runs a few tokens a second, so many more means the decoder is looping.
    params.max_tokens = static_cast<int>(seconds * 30.0f) + 48;

    Guide guide;
    guide.tokens = &recognizer.tokens;
    guide.start = start;
    for (const std::string &word : expected) {
        guide.expected.emplace_back();
        decodeUtf8(word, 0, guide.expected.back());
    }
    params.logits_filter_callback = guideStep;
    params.logits_filter_callback_user_data = &guide;
    if (whisper_full(context, params, samples, count) != 0) return false;

    const whisper_token end = whisper_token_eot(context);
    std::string word;
    float lowest = 1.0f;
    auto finish = [&] {
        if (!word.empty()) words += word + "\t" + std::to_string(lowest) + "\n";
        word.clear();
        lowest = 1.0f;
    };
    size_t index = 0;
    for (int segment = 0; segment < whisper_full_n_segments(context); segment++) {
        // Segments end at word boundaries, so each starts a new word.
        finish();
        for (int token = 0; token < whisper_full_n_tokens(context, segment); token++, index++) {
            const whisper_token id = whisper_full_get_token_id(context, segment, token);
            if (id >= end) continue;
            std::string text = whisper_full_get_token_text(context, segment, token);
            if (!text.empty() && text[0] == ' ') {
                finish();
                text.erase(0, 1);
            }
            if (text.empty()) continue;
            word += text;
            // A token the guide chose keeps the probability the recognizer gave it, which is low.
            const bool guided = index < guide.chosen.size() && guide.chosen[index] == id;
            lowest = std::min(lowest, guided ? guide.probability[index] : whisper_full_get_token_p(context, segment, token));
        }
    }
    finish();
    return true;
}

}  // namespace recitation
