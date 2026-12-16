# iOS app

A UIKit shell that hosts the shared `QuranApp` from `:shared`, the same screens as the Android app, through
`MainViewController` in `shared/src/iosMain`. It builds for iPhone and iPad, and runs on Apple silicon Macs as a
"Designed for iPad" app.

`IosQuranPlatform` gives the shared screens the bundle's assets and page fonts, `Application Support`, the reader
settings in user defaults, connectivity from `NWPathMonitor`, VoiceOver, the idle timer, the status bar and
recitation playback. Downloads run through `IosDownloads`, and recitation from memory runs on the device as on
Android when the build carries the models (see below). The app is Arabic and right to left throughout, as on
Android, and sets the status bar for its own light or dark theme rather than the system's.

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

## Recitation playback

`IosRecitationPlayer` behaves as Android's player does through the same `RecitationPlayer` calls. `AyahQueue` holds
the ayat of one surah and moves through them as Media3's queue does: a repeat range wraps at both ends, and Previous
at the start of a queue that doesn't repeat adds the ayah before it. Each ayah is one `AVPlayerItem` in an
`AVQueuePlayer`, played from a file: the downloaded one in `Application Support/offline/downloads/audio` when it is
there, otherwise one fetched from the reciter's `AudioHost` into `Library/Caches/offline/cache/audio`.
`PlayedAudioCache` keeps those up to 250 MB, deleting the least recently played first, and a file's modification time
is when it last played. While an ayah plays, the next is fetched and queued behind it, so only the first ayah waits
for the network. Speed changes keep the pitch (`AVAudioTimePitchAlgorithmTimeDomain`).

`PlaybackSession` sets the audio session to the playback category in the spoken-audio mode, with the `audio`
background mode in `Info.plist`, so recitation continues with the screen locked. An ayah fetched while the screen
is locked runs as a background task, so the app isn't suspended between two ayat. It pauses for a call or another
app's interruption and plays again when the system says to, and pauses when headphones are unplugged. `NowPlaying`
shows the surah, ayah and reciter on the lock screen and in Control Center, and handles play, pause, next, previous
and scrubbing there. The screen stays on while recitation plays, and each ayah played becomes the reading position,
as on Android.

`PlaybackTour.testPlayback` plays 2:3 with Alafasy, changes the speed to 1.5, switches to Husary mid-ayah, loops
2:3 to 2:5, and plays again after Stop without the loop, saving screenshots of the player bar. It needs network and
plays about a minute of audio through the Mac's speakers:

```sh
TEST_RUNNER_SHOTS_DIR="$PWD/build/ios-shots" xcodebuild -project iosApp/iosApp.xcodeproj -scheme iosApp \
  -destination 'platform=iOS Simulator,name=iPhone 18 Pro' -derivedDataPath build/ios-derived test \
  -only-testing:iosAppUITests/PlaybackTour/testPlayback
```

The lock screen, a phone call and unplugging headphones need a device.

## Screen tour

The `iosAppUITests` target's `ScreenTour.testTour` walks the same screens as the Android parity tour and saves a
screenshot of each to `SHOTS_DIR`:

```sh
TEST_RUNNER_SHOTS_DIR="$PWD/build/ios-shots/tour" xcodebuild -project iosApp/iosApp.xcodeproj -scheme iosApp \
  -destination 'platform=iOS Simulator,name=iPhone 18 Pro' -derivedDataPath build/ios-derived test \
  -only-testing:iosAppUITests/ScreenTour/testTour
```

It needs network for the study view and the word card. The system back gesture is a swipe in from either edge;
it closes the full-screen Downloads dialog, the reader, the study view and practice, while sheets close with a swipe
down. Only the most recent handler takes it, so a swipe over Downloads leaves the reader beneath it open.

## Checking one screen

`scripts/run-steps.sh` writes the reader's saved settings into a simulator's `reader` defaults and runs the
`Steps.testSteps` UI test with the steps it is given: taps and waits by accessibility label, long presses, secondary
clicks, hardware keys, rotation and screenshots. Build once with `build-for-testing`, then, for the study smoke tests
in AGENTS.md:

```sh
udid=...  # A simulator of your own.
xcodebuild -project iosApp/iosApp.xcodeproj -scheme iosApp -destination "platform=iOS Simulator,id=$udid" \
  -derivedDataPath build/ios-derived build-for-testing
# 2:3–4 with Al-Mukhtasar under each ayah: one note for both, headed with the range, and 2:4 pointing back.
iosApp/scripts/run-steps.sh "$udid" 'tap?:=حسنًا|tap:الآية ٣،|tap:=دراسة السورة|sleep:6|shot:mukhtasar' \
  'surah -int 2' 'ayah -int 3' 'tafseerEdition -string arabic_mokhtasar' 'studyTafseerBeneath -bool YES'
# 86:16 with Ibn Kathir, which gives it no note of its own.
iosApp/scripts/run-steps.sh "$udid" 'tap:الآية ١٦،|sleep:6|shot:ibn-kathir|tap:=دراسة السورة|sleep:6|shot:ibn-kathir-study' \
  'surah -int 86' 'ayah -int 16' 'tafseerEdition -string ar-tafsir-ibn-kathir' 'studyTafseerBeneath -bool YES'
# Both translations with their footnotes, unfolded.
iosApp/scripts/run-steps.sh "$udid" 'tap:الآية ٣،|tap:=دراسة السورة|sleep:6|tap:=عرض المزيد|shot:saheeh' \
  'surah -int 2' 'ayah -int 3' 'translationEdition -string english_saheeh' 'studyTafseerBeneath -bool NO'
# The word card on an iPhone 18 Pro: 12:15 وَأَجْمَعُوا (gloss) and فَلَمَّا (tafseer fallback), then 1:1 بِسْمِ (phrase).
iosApp/scripts/run-steps.sh "$udid" 'press:0.70,0.156|sleep:6|shot:ajmaou|tap:=تمّ|press:0.93,0.156|sleep:6|shot:falamma' \
  'surah -int 12' 'ayah -int 15'
iosApp/scripts/run-steps.sh "$udid" 'press:0.73,0.397|sleep:6|shot:bism' 'surah -int 1' 'ayah -int 1'
```

The word positions are fractions of an iPhone 18 Pro's screen; take a screenshot first on another device. The study
view saves what it opens under `Application Support/offline`, so a check offline shows the saved notes. The iOS tests'
`OfflineStudyTest` checks the rest with the app's own HTTP client against a host that refuses connections: the failure
reaches the study view as its load error, and a saved surah still shows when its weekly refresh fails.

## Keyboard, pointer and Mac

The shared reader takes a keyboard on an iPad or a Mac. Left and Page Down turn to the next page, since the mushaf
reads right to left, Right and Page Up to the previous one, and in landscape they move between ayat. Space pauses or
resumes the reciter. Escape goes back as the edge swipe does: it closes the sheet, dialog or menu on top, then
practice, the study view and the reader. A secondary click on a word, from a mouse's right button or a two-finger
trackpad click, opens its meaning as a long press does. The arrows and Space reach the reader as Compose key events,
so a text field keeps them while it is being edited. Escape and the page keys are UIKit key commands on the app's
`KeyWindow`, which pass them to `HardwareKeys`. Compose puts each dialog's and sheet's layer straight in the window,
outside `RootViewController`, so the window is the one responder that sees them whichever layer has focus.

In the simulator `Steps` checks the arrows, Space and the secondary click (`key:left`, `rclick:x,y`). The simulator
doesn't pass Escape, Page Up or Page Down from XCUITest to the app, so `HardwareInputTest` calls `HardwareKeys` in the
iOS test host instead; check those keys on a Mac or with an iPad's keyboard.

The app runs on Apple silicon Macs as a "Designed for iPad" app. To run it there, open the project in Xcode, choose
a team under Signing & Capabilities for the `iosApp` target without committing the change, and run on "My Mac
(Designed for iPad)". Without a team, the Mac build still compiles:

```sh
xcodebuild -project iosApp/iosApp.xcodeproj -scheme iosApp \
  -destination 'platform=macOS,arch=arm64,variant=Designed for iPad' -derivedDataPath build/ios-derived-mac \
  CODE_SIGNING_ALLOWED=NO build
```

## Lifecycle

`MainViewController` follows the scene's notifications, as Android's activity reports its state. Recitation from
memory stops listening once the app is in the background and the page follows the reciter only while the app is
active. The reading position is saved to user defaults whenever the page or the study view's ayah changes, so the app
reopens where it was after iOS ends it in the background.

## Downloads

`IosDownloads` runs the Downloads screen's queue as Android's download service does: one item at a time in order,
with the queue and its paused flag in the `downloads` user defaults suite under Android's keys and ids
(`reciter:ALAFASY`, `edition:IBN_KATHIR`), so a download interrupted by the app closing continues when it opens.
Files go to `Application Support/offline` in `OfflineStore`'s layout, which is excluded from backup.

- A translation or tafseer downloads surah by surah through the shared providers into `.notes` files, with
  `edition.properties` last, while the app runs. Leaving the app asks iOS for time to finish it.
- A reciter's ayat download in a background `URLSession` (`<bundle id>.downloads`), which iOS carries on while the
  app is suspended or closed. Four files run at a time while the app is on screen. As it leaves the screen the session
  is given the next 1,024, since iOS holds back transfers an app adds from the background and runs them only when
  it sees fit; back on screen, those that haven't started are started again. The app delegate reconnects to the
  session at launch and in `handleEventsForBackgroundURLSession`, each finished file moves straight into place as
  `SSSAAA.mp3`, and a stopped transfer keeps its resume data in `Library/Caches/download-resume` for the next try.
  A 4xx other than 408 or 429 fails the item at once; other failures are tried again further apart, up to five
  times a file. Without a connection the session waits and the screen says so.
- Pause stops the transfers and keeps their resume data; cancel and delete drop it. The automatic saves the
  Downloads screen measures and clears are the study view's notes and the player's played ayat in
  `Library/Caches/offline/cache/audio`.

`DownloadChecks` in the UI tests walks through the download checks a step at a time, so a script can stop the app
between steps with `xcrun simctl terminate` and relaunch it with `xcrun simctl launch`:

```sh
for step in testDownloadText testStartReciter; do
  TEST_RUNNER_SHOTS_DIR="$PWD/build/ios-shots" xcodebuild -project iosApp/iosApp.xcodeproj -scheme iosApp \
    -destination 'platform=iOS Simulator,name=iPhone 18 Pro' -derivedDataPath build/ios-derived test \
    -only-testing:iosAppUITests/DownloadChecks/$step
done
```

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
