# iOS app

A UIKit shell that hosts the shared `QuranApp` from `:shared`, the same screens as the Android app, through
`MainViewController` in `shared/src/iosMain`. It builds for iPhone and iPad, and runs on Apple silicon Macs as a
"Designed for iPad" app.

`IosQuranPlatform` gives the shared screens the bundle's assets and page fonts, `Application Support`, the reader
settings in user defaults, connectivity from `NWPathMonitor`, VoiceOver, the idle timer and the status bar.
Recitation playback (#164), downloads (#165) and recognition from memory (#166) are not ported yet: Play shows the
player bar's "unavailable" message, a download fails with the Downloads screen's usual message, and practice
leaves out the microphone. The app is Arabic and right to left throughout, as on Android, and sets the status bar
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
