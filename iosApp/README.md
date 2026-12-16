# iOS app

A UIKit shell that hosts the shared `QuranApp` from `:shared`, the same screens as the Android app, through
`MainViewController` in `shared/src/iosMain`. It builds for iPhone and iPad, and runs on Apple silicon Macs as a
"Designed for iPad" app.

`IosQuranPlatform` gives the shared screens the bundle's assets and page fonts, `Application Support`, the reader
settings in user defaults, connectivity from `NWPathMonitor`, VoiceOver, the idle timer, the status bar and
recitation playback. Downloads (#165) and recognition from memory (#166) are not ported yet: a download fails with
the Downloads screen's usual message, and practice leaves out the microphone. The app is Arabic and right to left
throughout, as on Android, and sets the status bar for its own light or dark theme rather than the system's.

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
it closes the reader, the study view and practice, while sheets close with a swipe down and the full-screen
Downloads dialog with its close button.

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
