# Recitation evaluation

Measures recitation from memory on recordings of ordinary reciters. It runs the app's own code: the recognizer in `app/src/main/cpp/recitation.h` built for this computer, and the Kotlin tracker through `RecitationReplay` in the unit tests. Run it before and after changing the recognizer, the listener or the tracker.

## Running it

Set `JAVA_HOME` and `ANDROID_HOME` as `AGENTS.md` describes, place the models in `app/src/main/assets/recitation-local/`, and install `ffmpeg`.

```sh
cmake -S scripts/recitation_eval -B scripts/recitation_eval/build
cmake --build scripts/recitation_eval/build -j
run="uv run --with numpy --with scipy --with soundfile --with pyarrow --with huggingface_hub python scripts/recitation_eval/evaluate.py"
$run prepare            # about 1.6 GB into scripts/recitation_eval/data, which git ignores
$run live               # add --mistakes, or --noise 15
$run clips arabic       # or learners
$run pairs              # add --noise 10
```

`--model` takes another ggml Whisper model. `evaluate.py perfect FILE` checks that the whole Quran in the standard spelling reveals every word with no flags, where `FILE` has a line `surah:ayah<TAB>text` for each ayah.

## What it measures

- **live** joins each reciter's consecutive ayat into a session and hears it as the phone does: cut into pieces at pauses, previewed twice a second, the tracker guiding the recognizer. It reports words revealed, how many appeared within a second of their ayah ending, false flags, and the time recognition took.
- **clips** hears each ayah alone as one piece. It is the larger sample for mistakes.
- **pairs** has a professional reciter say an ayah while a near twin of it is expected, such as 2:48 for 2:123, which is the classic slip of memory. Here the wrong word was really said.
- **Mistakes** in `live` and `clips` are made by changing the expected text while the reciter says the right words: a word one letter away (near), an unrelated word (far), or an extra word the reciter never says (skip). The recognizer leans toward the Quran's wording, so a slip to a word that is not in the Quran is harder to catch than these.
- **Noise** adds reverberation, three other reciters and hiss at the given level below the voice, band-limits the sound and makes it quiet. It is harsher than a room with people talking.

A false flag is a word marked wrong or missed on a clip the dataset's reviewers found no mistake in. Some are real slips the reviewers let pass, such as فلهم for لهم in 84:25.

## Recordings

The recordings are downloaded by `prepare` and stay out of git. Use them for evaluation on this computer only.

| Set | Source | Terms |
| --- | --- | --- |
| `arabic`, 266 clips, 57 reciters of the last juz and al-Fatihah | [sobolev210/quran-recitation-errors](https://huggingface.co/datasets/sobolev210/quran-recitation-errors), Hafs clips with no mistake marked | MIT |
| `learners`, 186 clips by reciters who are not Arabic speakers | [RetaSy/quranic_audio_dataset](https://huggingface.co/datasets/RetaSy/quranic_audio_dataset), clips judged correct | No license stated |
| `pairs`, 100 pairs of similar ayat by three reciters | [EveryAyah](https://everyayah.com) | Usage rights unverified, as for playback |

`aligned-clips.txt` lists the clips whose sound holds exactly the words of their label. The rest run into the next ayah or stop early. It was made by keeping the clips where a larger recognizer, deepdml/whisper-small-ar-quran-mix-norm, heard the labelled number of words give or take one and at least 60% of them.

## Results

`tarteel-ai/whisper-base-ar-quran` at 8 bits, November 2026. Before is the tracker and recognizer as they were, and after adds the guided recognizer, the larger context for finished pieces, and the tracker telling a word of the Quran from a garbled one. A perfect recitation of the whole Quran still gives no flags in 77,433 words.

| Measure | Before | After |
| --- | --- | --- |
| live: words revealed, of 571 | 99.3% | 99.3% |
| live: revealed within a second of the ayah ending | 95.4% | 98.6% |
| live: false flags in 1000 words | 12.3 | 3.5 |
| live with mistakes: near caught, of 68 | 24% | 68% |
| live with mistakes: far caught, of 92 | 76% | 82% |
| live with mistakes: false flags in 1000 words | 29.2 | 7.3 |
| clips, arabic: words revealed | 94.9% | 98.3% |
| clips, arabic: false flags in 1000 words | 13.3 | 6.6 |
| clips, arabic: near, far and skip caught | 37%, 74%, 78% | 72%, 82%, 89% |
| clips, learners: words revealed | 65.4% | 82.8% |
| clips, learners: false flags in 1000 words | 17.8 | 4.4 |
| clips, learners: near, far and skip caught | 12%, 32%, 35% | 34%, 50%, 45% |
| pairs: slips caught | 86.3% | 92.3% |
| pairs, noise at 10 dB, before the tracker's last changes: words revealed with the slip, slips caught | 79.8%, 31.0% | 91.0%, 39.7% |
| recognition time for a clip, on an Apple M4 | 110 ms | 211 ms |
| live: recognition time as a share of the audio | 14% | 16% |

With noise at 15 dB on the ordinary reciters, both versions reveal about half the words. The model's hearing is the limit there, and neither a stricter speech detector nor ending pieces on a drop in loudness changed it.

### What was tried

- **Guide margin.** 3, 5 and 8 nats were tried. Words revealed rise up to 5, and at 8 more wrong words pass as recited in noise.
- **Encoder context.** A floor of 768 frames for finished pieces cut false flags from 8.5 to 5.7 in 1000 words and raised the far mistakes caught from 72% to 78%, for twice the time, on the tracker as it then was. Previews keep the short context.
- **Confidence thresholds.** Moving the near threshold between 0.9 and 0.98 and the far one between 0.7 and 0.9 changed little, because the false flags that remain are words the recognizer is sure of.
- **Beam search and temperature fallback.** A beam of 5 found 0.8 points more words for 3.6 times the time, and the fallback found none.
- **Quantization.** 8 bits matches 16-bit floats. At 5 and 4 bits the far mistakes caught fall from 72% to 71% and 68%.

### Other models

Both with the guided recognizer and the larger context for finished pieces, on `clips`. These rows were measured before the tracker's last changes, which judge each word of a pause on its own, so compare them with each other and not with the table above.

| Model | Size | arabic: revealed, false flags, near, far, skip | learners: revealed, false flags, near, far, skip | Time for a clip |
| --- | --- | --- | --- | --- |
| tarteel-ai/whisper-base-ar-quran, 8 bits | 82 MB | 98.0%, 5.7, 72%, 80%, 86% | 82.7%, 4.4, 34%, 47%, 43% | 222 ms |
| [deepdml/whisper-small-ar-quran-mix-norm](https://huggingface.co/deepdml/whisper-small-ar-quran-mix-norm) (Apache 2.0), 8 bits | 264 MB | 98.7%, 4.7, 80%, 85%, 90% | 92.8%, 4.4, 65%, 74%, 74% | 622 ms |

In `live` the small model reveals 99.6% of words, 96.0% within a second, with the same 2 false flags, and recognition takes 50% of the audio's length against 16%. On a Galaxy S25 Ultra its finished pieces took 0.7 to 0.8 seconds against 0.2 to 0.5.

The small model is converted like the base one in `AGENTS.md` and is 190 MB at 5 bits, which was not measured. Its card does not document the training data. Without guidance, `baristiran/whisper-turbo-quran` (809M parameters) found 91.5% of the arabic set's words against 90.5% for the small model and 87.5% for the base one, so models larger than small have little left to gain on these recordings.
