# iOS app

A UIKit shell that hosts the shared `QuranApp` from `:shared`, the same screens as the Android app, through
`MainViewController` in `shared/src/iosMain`. It builds for iPhone and iPad, and runs on Apple silicon Macs as a
"Designed for iPad" app.

`IosQuranPlatform` gives the shared screens the bundle's assets and page fonts, `Application Support`, the reader
settings in user defaults, connectivity from `NWPathMonitor`, VoiceOver, the idle timer and the status bar.
Recitation playback (#164) and downloads (#165) are not ported yet: Play shows the player bar's "unavailable"
message, and a download fails with the Downloads screen's usual message. Recitation from memory runs on the device
as on Android, when the build carries the models (see below). The app is Arabic and right to left throughout, as on Android, and sets the status bar
for its own light or dark theme rather than the system's.

## Build

Needs Xcode, JDK 21 and the Android SDK (Gradle configures the Android app too). The build phase finds JDK 21 in
`JAVA_HOME`, `/usr/libexec/java_home`, Homebrew's `openjdk@21` or Android Studio, and the SDK in `local.properties`,
`ANDROID_HOME`, `~/Library/Android/sdk` or Homebrew's `android-commandlinetools`.

```sh
xcodebuild -project iosApp/iosApp.xcodeproj -scheme iosApp \
  -destination 'platform=iOS Simulator,name=iPhone 18 Pro' -derivedDataPath build/ios-derived build
xcrun simctl install booted build/ios-derived/Build/Products/Debug-iphonesimulator/Quran.app
xcrun simctl launch booted io.github.mrafik92.quran
```

For a device build without signing, use `-destination 'generic/platform=iOS' CODE_SIGNING_ALLOWED=NO`.

Two build phases do the work outside Swift:

- `scripts/build-shared.sh` runs `./gradlew :shared:embedAndSignAppleFrameworkForXcode`, which builds the static
  `Shared.framework` for the SDK and architecture being built.
- `scripts/copy-assets.sh` copies the Tanzil text and metadata and the Amiri licence from `app/src/main/assets` to
  the bundle's `assets/` directory, and the interface fonts to `fonts/`. When the git-ignored `madani-local`,
  `thematic-local` and `recitation-local` directories are present it copies them too, following symlinks, so the
  shared code reads every file at the path it has in the APK. Amiri Quran, the strings and the logo come with the
  shared module's Compose resources, which the Gradle task copies into `compose-resources/`.

Offline data lives in `Application Support/offline`, excluded from backup, and the reader settings in the
`reader` user defaults suite.

## Interface fonts

Android draws the interface in Roboto with Noto Naskh Arabic UI for Arabic. Compose on iOS takes all of a text's
glyphs from one font and falls back to the system font, not to another font of the family, so
`scripts/make-interface-fonts.py` merges Roboto's Latin with Noto Naskh Arabic UI's Arabic into
`fonts/QuranInterface-Regular.ttf` and `-Medium.ttf`. Both are under the SIL Open Font License 1.1, whose texts sit
beside them. To rebuild them, run `uv run --with fonttools python iosApp/scripts/make-interface-fonts.py` from the
repository root.

## Screen tour

The `iosAppUITests` target's `ScreenTour.testTour` walks the same screens as the Android parity tour and saves a
screenshot of each to `SHOTS_DIR`:

```sh
TEST_RUNNER_SHOTS_DIR="$PWD/build/ios-shots/tour" xcodebuild -project iosApp/iosApp.xcodeproj -scheme iosApp \
  -destination 'platform=iOS Simulator,name=iPhone 18 Pro' -derivedDataPath build/ios-derived test \
  -only-testing:iosAppUITests/ScreenTour/testTour
```

It needs network for the study view and the word card. The system back gesture is a swipe in from either edge;
it closes the reader, the study view and practice, while sheets close with a swipe down and the full-screen
Downloads dialog with its close button.

## Recitation from memory

`IosRecitation.kt` runs the shared `RecitationListener` over whisper.cpp and Silero through cinterop
(`shared/src/nativeInterop/cinterop/README.md`) and the AVAudioEngine microphone. The microphone in recall practice
appears when the bundle has `assets/recitation-local/`, which `copy-assets.sh` copies from a checkout with the
models, and the CPU has the ARMv8.2 instructions the library uses. The first tap explains why the app wants the
microphone, then iOS asks with `NSMicrophoneUsageDescription`. Listening ends when the app goes to the background.
While listening the audio session plays and records; afterwards the microphone puts back the category, mode and
options it found, and deactivates the session only if it activated it and the player isn't playing.
`-RecitationDebug YES` in the launch arguments logs what the recognizer hears, and `RecitationLog` in user defaults
the tracker's decisions, both under "Recitation:" in the console.

A debug build plays the file given by the launch argument `-RecitationClip /path/to/clip.wav` in place of the
microphone, at its recorded pace, then silence, so recitation can be checked in the simulator without a voice.
`RecitationPractice` in `iosAppUITests` uses it: it hides Al-Ikhlas from 112:1, goes through the explanation and
the system prompt, recites the clip and waits for the summary, and checks that listening stops in the background.
Make the clip from Quran Foundation's mirror of EveryAyah into an ignored directory, then run it:

```sh
mkdir -p build/recitation-clips && cd build/recitation-clips
for a in 1 2 3 4; do curl -fsSLO "https://mirrors.quranicaudio.com/everyayah/Alafasy_128kbps/11200$a.mp3"; done
ffmpeg -i 112001.mp3 -i 112002.mp3 -i 112003.mp3 -i 112004.mp3 \
  -filter_complex 'concat=n=4:v=0:a=1' -ac 1 -ar 16000 alafasy-112.wav
cd ../..
xcrun simctl privacy booted reset microphone io.github.mrafik92.quran
TEST_RUNNER_SHOTS_DIR="$PWD/build/ios-shots" TEST_RUNNER_RECITATION_CLIP="$PWD/build/recitation-clips/alafasy-112.wav" \
  xcodebuild -project iosApp/iosApp.xcodeproj -scheme iosApp \
  -destination 'platform=iOS Simulator,name=iPhone 18 Pro' -derivedDataPath build/ios-derived test \
  -only-testing:iosAppUITests/RecitationPractice
```

## Memory

Every mushaf page has its own font. Compose on iOS keeps each font a font resolver loads registered with Skia for
as long as that resolver lives, so `BytePageFonts` gives each page font a resolver of its own and the font goes
with its page. `PageTurns.testTurnPages` turns through pages for watching the app's memory while it does, for
example with `footprint -p "$(pgrep -f 'Quran.app/Quran( |$)')"` on the host:

```sh
TEST_RUNNER_PAGE_TURNS=300 xcodebuild -project iosApp/iosApp.xcodeproj -scheme iosApp \
  -destination 'platform=iOS Simulator,name=iPhone 18 Pro' -derivedDataPath build/ios-derived test \
  -only-testing:iosAppUITests/PageTurns/testTurnPages
```

In a debug build on the simulator the footprint levels off at about 460 to 600 MB after a hundred pages, most of
it CoreGraphics glyph outlines for the hundred or so page fonts Skia still holds. With one resolver for all fonts it
grew by about 4 MB a page without limit.

## Privacy manifest

`iosApp/PrivacyInfo.xcprivacy` declares no tracking and no collected data, and the reasons for the required-reason
APIs in the app binary: user defaults (`CA92.1`), file timestamps from `stat` in okio and the Kotlin runtime
(`C617.1`), and free disk space, which Downloads shows and checks before a download (`85F4.1`, `E174.1`). After
adding a dependency, check the binary with `nm -u` for the APIs Apple lists.

## Project file

`iosApp.xcodeproj` is generated by [XcodeGen](https://github.com/yonaskolb/XcodeGen) from `project.yml` and committed,
so a build needs only Xcode. To change the project, edit `project.yml` and run `xcodegen generate` in this directory.
