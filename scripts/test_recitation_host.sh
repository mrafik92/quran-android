#!/usr/bin/env bash
# Tests the recognizer's C interface (app/src/main/cpp/recitation_c.h), which iOS calls through cinterop, on this
# computer: builds it with whisper.cpp for the host, then loads the models from app/src/main/assets/recitation-local/
# and checks that a few short recitations come back word for word. Needs CMake, ffmpeg, curl and the local models,
# so CI doesn't run it. The recordings are fetched once from Quran Foundation's mirror into the ignored build directory.
#
#   scripts/test_recitation_host.sh
set -euo pipefail

repo=$(cd "$(dirname "$0")/.." && pwd)
build="$repo/scripts/recitation_host/build"
models="$repo/app/src/main/assets/recitation-local"
whisper_model="$models/ggml-base-ar-quran-q8_0.bin"
vad_model="$models/ggml-silero-v6.2.0.bin"
audio_host="https://mirrors.quranicaudio.com/everyayah"

for model in "$whisper_model" "$vad_model"; do
  if [[ ! -f "$model" ]]; then
    echo "Missing $model. AGENTS.md explains how to make the recitation models." >&2
    exit 2
  fi
done
for tool in cmake ffmpeg curl; do
  command -v "$tool" >/dev/null || { echo "$tool is needed" >&2; exit 2; }
done
if [[ ! -f "$repo/third_party/whisper.cpp/CMakeLists.txt" ]]; then
  echo "Run git submodule update --init first." >&2
  exit 2
fi

cmake -S "$repo/scripts/recitation_host" -B "$build" -DCMAKE_BUILD_TYPE=Release >/dev/null
cmake --build "$build" --target host_test -j "$(sysctl -n hw.ncpu 2>/dev/null || nproc)" >/dev/null

# Reciter folder, surah and ayah, and the ayah's skeletons as RecitationMatcher.kt writes them, which
# evaluate.py's skeleton() gives.
cases=(
  "Alafasy_128kbps 112 1 قل هو لله حد"
  "Alafasy_128kbps 1 2 لحمد لله رب لعلمين"
  "Husary_128kbps 114 1 قل عوذ برب لنس"
)

mkdir -p "$build/audio"
status=0
for case in "${cases[@]}"; do
  read -r reciter surah ayah skeletons <<<"$case"
  name=$(printf '%03d%03d' "$surah" "$ayah")
  mp3="$build/audio/$reciter-$name.mp3"
  raw="$build/audio/$reciter-$name.f32"
  if [[ ! -s "$raw" ]]; then
    curl -fsSL --retry 2 -o "$mp3.part" "$audio_host/$reciter/$name.mp3"
    mv "$mp3.part" "$mp3"
    ffmpeg -loglevel error -y -i "$mp3" -ac 1 -ar 16000 -f f32le "$raw.part"
    mv "$raw.part" "$raw"
  fi
  echo "== $reciter $surah:$ayah"
  "$build/host_test" "$whisper_model" "$vad_model" "$raw" "$skeletons" || status=1
done

if [[ $status -eq 0 ]]; then echo "Recitation C interface: all recordings passed"; else echo "Recitation C interface: FAILED" >&2; fi
exit $status
