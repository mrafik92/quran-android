// Runs the app's recitation recognizer on a computer, for evaluate.py. It reads one command a line on standard
// input and answers each with one line, keeping the models loaded. Audio files are raw 16 kHz mono float32.
//
//   vad <file>                                  the speech probability of each 512-sample frame
//   hear|preview <file> <from> <to> <next> <skeletons>  milliseconds taken, then the heard words as text|probability
//
// <from> and <to> are sample offsets, and <skeletons> the expected words separated by commas, as in recitation.h.
// `hear` is for a finished piece of speech and `preview` for one still being said.
#include <chrono>
#include <fstream>
#include <iostream>
#include <sstream>
#include "recitation.h"

static void quiet(ggml_log_level, const char *, void *) {}

static std::vector<std::string> split(const std::string &text, char separator) {
    std::vector<std::string> parts;
    std::stringstream stream(text);
    for (std::string part; std::getline(stream, part, separator);) parts.push_back(part);
    return parts;
}

int main(int argc, char **argv) {
    if (argc < 3) {
        std::cerr << "usage: recognize <whisper model> <silero model> [threads]\n";
        return 2;
    }
    whisper_log_set(quiet, nullptr);
    whisper_context_params contextParams = whisper_context_default_params();
    contextParams.use_gpu = false;
    whisper_context *context = whisper_init_from_file_with_params(argv[1], contextParams);
    whisper_vad_context_params vadParams = whisper_vad_default_context_params();
    vadParams.n_threads = 1;
    vadParams.use_gpu = false;
    whisper_vad_context *vad = whisper_vad_init_from_file_with_params(argv[2], vadParams);
    if (!context || !vad) return 1;
    const int threads = argc > 3 ? std::stoi(argv[3]) : 4;
    recitation::Recognizer recognizer(context);

    std::string path;
    std::vector<float> audio;
    for (std::string line; std::getline(std::cin, line);) {
        const auto parts = split(line, '\t');
        if (parts.size() < 2) continue;
        if (parts[1] != path) {
            path = parts[1];
            std::ifstream file(path, std::ios::binary | std::ios::ate);
            audio.assign(static_cast<size_t>(file.tellg()) / sizeof(float), 0.0f);
            file.seekg(0);
            file.read(reinterpret_cast<char *>(audio.data()), audio.size() * sizeof(float));
        }
        std::string answer;
        if (parts[0] == "vad") {
            whisper_vad_reset_state(vad);
            for (size_t at = 0; at + 512 <= audio.size(); at += 512) {
                whisper_vad_detect_speech_no_reset(vad, audio.data() + at, 512);
                answer += std::to_string(whisper_vad_probs(vad)[whisper_vad_n_probs(vad) - 1]) + " ";
            }
        } else if ((parts[0] == "hear" || parts[0] == "preview") && parts.size() >= 5) {
            const int from = std::stoi(parts[2]);
            const int to = std::min<int>(std::stoi(parts[3]), audio.size());
            const auto expected = parts.size() > 5 ? split(parts[5], ',') : std::vector<std::string>();
            std::string words;
            const auto began = std::chrono::steady_clock::now();
            recitation::transcribe(recognizer, audio.data() + from, to - from, threads, expected, std::stoi(parts[4]), parts[0] == "hear", words);
            answer = std::to_string(std::chrono::duration<double, std::milli>(std::chrono::steady_clock::now() - began).count()) + "\t";
            for (const auto &word : split(words, '\n')) {
                const auto tab = word.rfind('\t');
                if (tab != std::string::npos) answer += word.substr(0, tab) + "|" + word.substr(tab + 1) + " ";
            }
        }
        std::cout << answer << std::endl;
    }
    return 0;
}
