# Quran Android

[![Android CI](https://github.com/mrafik92/quran-android/actions/workflows/android.yml/badge.svg)](https://github.com/mrafik92/quran-android/actions/workflows/android.yml)
[![License: GPL v3](https://img.shields.io/badge/license-GPLv3-blue.svg)](LICENSE)

An open-source Android app for reading the Quran. It is built with Kotlin and Jetpack Compose and has an Arabic, right-to-left interface. The Uthmani text, the 604-page mushaf, the index, search and bookmarks all work offline. Study notes and recitation stream when a connection is available.

<p align="center">
  <img src="docs/screenshots/index.png" width="200" alt="Surah index grouped by juz">
  <img src="docs/screenshots/page.png" width="200" alt="Mushaf page showing Al-Baqarah 1 to 5">
  <img src="docs/screenshots/ayah-sheet.png" width="200" alt="Ayah sheet for Al-Baqarah 3 with play, repeat, bookmark, study and review actions">
  <img src="docs/screenshots/study.png" width="200" alt="Study view with an English translation and footnotes under each ayah">
</p>

The screenshots show a clean checkout, which uses the bundled Amiri Quran font. See [Optional local assets](#optional-local-assets) for the Madani page calligraphy.

> [!NOTE]
> This is a personal project before version 1.0. There is no Play Store release yet; the [release epic](https://github.com/mrafik92/quran-android/issues/136) tracks it. To try it, build it yourself or download the `quran-debug` APK from a [CI run](https://github.com/mrafik92/quran-android/actions/workflows/android.yml) (you must be signed in to GitHub).

## Features

**Reading**
- All 114 surahs on 604 mushaf pages, with surah and juz indexes and page numbers that match the printed Madani mushaf. A surah picker grouped by juz opens over the page.
- Swipe to turn pages, tap the page number to jump to a page, and pick up from where you stopped with Continue reading.
- Search surah names and Arabic words, then go straight to the matching ayah. Recent searches are remembered.
- Bookmarks with ayah previews, a large-text mode, a landscape ayah view, and a dark theme.
- Screen readers can read and select the page ayah by ayah.

**Study** (needs a connection)
- Tap an ayah to see its tafseer at once: At-Tafsir Al-Muyassar, Al-Mukhtasar, At-Tafsir Al-Yaseer or An-Nafahat Al-Makkiyyah from [QuranEnc](https://quranenc.com/), or Tafsir Ibn Kathir from [Quran.com](https://quran.com/).
- Choose either of two English translations, from the Rowwad Translation Center or Noor International, with their footnotes.
- A study view shows your chosen tafseer or translation under each ayah of the surah. When consecutive ayat share one note, it appears once. Long notes fold, and the text can be zoomed.
- Long-press a word to see its meaning from the [Quranpedia](https://quranpedia.net/) glossaries. If the glossaries have no entry for that word, the app offers the ayah's tafseer instead.

**Listening and memorization**
- Stream recitation from any ayah by any of eight reciters, including Mishary Alafasy, Mahmoud Khalil Al-Hussary, Abdul Basit, Al-Minshawi and Maher Al-Muaiqly. Switch reciters from the player bar, and control playback from the lock screen.
- Repeat a passage: choose Repeat from here on its first ayah, then tap its last ayah.
- Hide the page and reveal it word by word to test your recall.
- Recite from memory into the microphone, and hidden words appear as you say them. Recognition runs fully on the device with [whisper.cpp](https://github.com/ggml-org/whisper.cpp). It needs the optional local models below.

## Build

You need JDK 21, Android SDK Platform 36, Build Tools 35.0.0, NDK 28.2.13676358 and CMake 3.31.6. Set `JAVA_HOME` and `ANDROID_HOME`, or open the project in Android Studio.

```sh
git clone --recurse-submodules https://github.com/mrafik92/quran-android.git
cd quran-android
python3 scripts/check_quran.py      # verify the bundled Quran text against its pinned checksum
./gradlew :app:lintDebug :app:testDebugUnitTest :shared:testDebugUnitTest :app:assembleDebug
./gradlew :app:installDebug         # install on a connected device or emulator
```

If you cloned without `--recurse-submodules`, run `git submodule update --init` before building.

## Optional local assets

Some assets can't be redistributed yet, or their terms are still being checked. They are kept out of git. Without them, the app still builds and runs, and the features that need them are hidden.

| Feature | What it needs | Directory |
| --- | --- | --- |
| Madani page calligraphy | KFGQPC 1421H page layout from [QUL](https://qul.tarteel.ai/resources/mushaf-layout/10) and QCF V2 page fonts from [Quran Foundation](https://api-docs.quran.foundation/docs/tutorials/fonts/font-rendering/) | `app/src/main/assets/madani-local/` |
| Tajweed colors | QCF V4 COLRv1 page fonts from Quran Foundation | `app/src/main/assets/madani-local/tajweed/` |
| Thematic passage shading | [Qur’an QA 2023](https://gitlab.com/bigirqu/quran-qa-2023) Task A passage collection | `app/src/main/assets/thematic-local/` |
| Recitation from memory | [tarteel-ai/whisper-base-ar-quran](https://huggingface.co/tarteel-ai/whisper-base-ar-quran) converted to GGML, plus [Silero VAD](https://huggingface.co/ggml-org/whisper-vad) | `app/src/main/assets/recitation-local/` |

[AGENTS.md](AGENTS.md) explains how to fetch, convert and validate each one.

## Project layout

```
app/src/main/java/…/quran/   Compose UI, reader, study, playback and recitation
app/src/main/cpp/            JNI bridge to whisper.cpp and the guided recognizer
app/src/main/assets/         Tanzil text, Quran metadata, Amiri font license
app/src/test/                Unit tests, including recorded recognizer replays
shared/src/commonMain/       Kotlin Multiplatform logic for Android and iOS: Quran model, search, recitation tracking
                             and listening, provider requests (Ktor), offline files (okio) and settings
shared/src/androidMain/      Android's side of it: SharedPreferences, assets, OkHttp, the Unicode normalizer, AudioRecord
shared/src/iosMain/          The Apple side: user defaults, NSURLSession, Foundation's normalizer, AVAudioEngine and
                             the recognizer through cinterop
shared/src/commonTest/       Unit tests of the shared logic, which also run on the iOS simulator
shared/src/iosTest/          Simulator tests, including the recognizer on recordings when the local models are present
scripts/                     Content checks and the recitation evaluation harness
backend/                     Content Sync job and the Cloudflare Worker that serves its result to the app
third_party/whisper.cpp      Pinned submodule (v1.9.5)
```

## Privacy

The app has no accounts, ads or analytics, and recitation audio never leaves the device. See the [privacy policy](docs/privacy.md) and the [terms of use](docs/terms.md), published at <https://mrafik92.github.io/quran-android/>.

## Contributing

Bug reports, content corrections and pull requests are welcome. Please read [CONTRIBUTING.md](CONTRIBUTING.md) first. If you report a content error, include the surah and ayah, the edition or reciter, and the upstream source if you can.

## Content sources and licenses

The app's source code is licensed under the [GNU General Public License v3.0](LICENSE). The bundled and streamed content stays under its own terms:

- **Quran text**: [Tanzil](https://tanzil.net/) Uthmani text v1.1, © 2007–2026 Tanzil Project, licensed under Creative Commons Attribution 3.0 with the conditions in its notice ([Tanzil text license](https://tanzil.net/docs/Text_License)). The file is kept unchanged with its original notice and is checked against a pinned SHA-256.
- **Typeface**: [Amiri Quran](https://aliftype.com/amiri/), © 2010–2022 The Amiri Quran Project Authors, under the SIL Open Font License 1.1 ([license](app/src/main/assets/amiri-quran-OFL.txt)).
- **Translations and tafseer**: [QuranEnc](https://quranenc.com/) (Rowwad Translation Center, Noor International Center, and the Arabic tafseer editions) and [Quran.com](https://quran.com/) (Tafsir Ibn Kathir). The app fetches these when needed and credits each edition in the app.
- **Word meanings**: [Quranpedia](https://quranpedia.net/) glossaries, with each book credited.
- **Recitation audio**: five reciters from [Quran Foundation](https://quranicaudio.com/)'s audio host, and Al-Muaiqly, Al-Ajamy and Al-Qatami from [EveryAyah](https://everyayah.com/). `scripts/check_reciters.py` checks that each reciter's host serves every surah's first and last ayah.
- **Speech recognition**: [whisper.cpp](https://github.com/ggml-org/whisper.cpp) (MIT), included as a submodule.

The app's Sources dialog lists every provider with a link. If you redistribute a build, check each provider's terms first, especially for the optional local assets above.
