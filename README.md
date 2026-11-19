# Quran Android

Native Android reader for the Uthmani Quran. All 114 surahs, 604 mushaf pages, juz entry points, bookmarks and reading position work offline. Search surah names and Arabic words from the index. Swipe to turn pages, tap the page number to jump, and tap an ayah for immediate tafseer and playback controls. To loop a passage, choose Repeat from here on its first ayah, then tap the last ayah in the same surah. The loop continues until you tap the stop button. With a connection, choose one of two English translations, open Arabic Al-Muyassar tafseer for an ayah, or stream a surah from a selected ayah with Mishary Alafasy or Mahmoud Khalil Al-Hussary.

## Build and install

Use JDK 21 and Android SDK Platform 35 with Build Tools 35.0.0. Open the repository in Android Studio or run the wrapper with `JAVA_HOME` and `ANDROID_HOME` set.

```sh
python3 scripts/check_quran.py
./gradlew :app:lintDebug :app:testDebugUnitTest :app:assembleDebug
./gradlew :app:installDebug
```

The debug APK is available as the `quran-debug` artifact of a successful [Android CI run](https://github.com/mrafik92/quran-android/actions). The [GitHub Project](https://github.com/users/mrafik92/projects/2) tracks epics, issue priorities, release milestones, and the planned memorization features. See [AGENTS.md](AGENTS.md) for contribution, testing, content, and release workflows.

## Content sources

- [Tanzil](https://tanzil.net/docs/Text_License) supplies the Uthmani text v1.1 and Quran navigation metadata. The bundled text retains Tanzil’s original copyright notice and is checked against its pinned digest.
- The local layout preview uses [KFGQPC 1421H page layouts and QPC V2 calligraphy](https://qul.tarteel.ai/resources/mushaf-layout/10). See [AGENTS.md](AGENTS.md) for the local asset workflow.
- [Amiri Quran](https://aliftype.com/amiri/english.html) provides the page typeface under the SIL Open Font License. The app bundles its license.
- [QuranEnc](https://quranenc.com/en/home/api/) supplies English translations from the Rowwad Translation Center and Noor International Center and the Arabic At-Tafsir Al-Muyassar. Study requests use the QuranEnc API. Edition credits and links appear in the app.
- [EveryAyah](https://everyayah.com/) serves both reciters over HTTPS. The app streams files on demand. The distribution review is tracked in GitHub Issues.
