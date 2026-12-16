# Quran Android workflows

## Work tracking

- Use the [repository](https://github.com/mrafik92/quran-android) and the maintainer's [GitHub Project](https://github.com/users/mrafik92/projects/2), which is private.
- Put new work in a repository issue with a user outcome, acceptance criteria, validation steps, and known dependencies. Add it to the Project, set priority and milestone, and attach it to the relevant epic as a sub-issue. Use parent epics to track multi-ticket outcomes. Create sub-issues with `gh issue create --parent <epic-number>` and add them to Project 2 with `gh project item-add 2 --owner mrafik92 --url <issue-url>` if they are not already present.
- Triage in Backlog, move started work to In Progress in Board, and close through a linked pull request when the acceptance criteria pass. Use Roadmap and milestones for release planning.

## Android build and delivery

- Use JDK 21, Android SDK Platform 36 and Build Tools 35.0.0. Set JAVA_HOME and ANDROID_HOME or configure the SDK in Android Studio. Use the checked-in Gradle wrapper.
- Run `./gradlew :app:lintDebug :app:testDebugUnitTest :shared:testDebugUnitTest :app:assembleDebug` and `python3 scripts/check_quran.py` before opening a PR. Install on a device with `./gradlew :app:installDebug`.
- Branch from main, keep changes scoped to the issue, and put `Closes #N` in the PR body when it completes the work. Review accessibility, RTL, content accuracy, and failure handling as applicable. Attach device verification notes or screenshots for reader and playback changes.
- CI runs on pushes to main and pull requests and stores a debug APK. The Release workflow runs after each successful CI run on main and publishes CI's debug APK as a GitHub prerelease tagged `v<versionName>`. It skips a version that already has a tag, so bump `versionName` and `versionCode` to release, and run it by hand (`gh workflow run release.yml`, optionally `-f tag=v0.7.34-alpha.1`) to release the latest green CI build on main. CI has no local assets, so these APKs lack the Madani fonts, Tajweed, Passages and recitation practice and can't update a direct-install release build. Run the device smoke tests before sharing one. If no runner is available, check the Actions job annotation and link the blocker in the release ticket. A locally verified debug APK can be attached to a private draft release for review. Use separate signing credentials for production distribution and keep them outside git.

## Local APK signing

The direct-install release uses the `quran-release` alias in a PKCS#12 keystore. Keep the keystore and password file outside the repo, with owner-only permissions and a secure backup. Reuse the same key for updates to this package and increase `versionCode` for each distributed update. Android requires a matching signing key to update an installed app, so an existing debug install with the same package ID must be removed before installing this release. Uninstalling the debug app removes its local reading state.

The maintainer keeps the alias, the password and a base64-encoded copy of the PKCS#12 keystore in a password manager. To restore them, decode the base64 copy to `quran-release.keystore` and save the password as `quran-release.pass` in the local signing directory. Set both files to mode 600 and verify the signing certificate against the fingerprint below.

### First-time key setup

On the original signing machine the key already exists. When moving to a new machine, restore the existing key and password from backup. The following setup is only for a package that has never been signed for distribution.

```sh
signing_dir="$HOME/.local/share/quran-android/signing"
(
  set -eu
  umask 077
  mkdir -p "$signing_dir"
  test ! -e "$signing_dir/quran-release.keystore"
  test ! -e "$signing_dir/quran-release.pass"
  openssl rand -hex 32 > "$signing_dir/quran-release.pass"
  "$JAVA_HOME/bin/keytool" -genkeypair -storetype PKCS12 \
    -keystore "$signing_dir/quran-release.keystore" \
    -storepass:file "$signing_dir/quran-release.pass" \
    -alias quran-release -keyalg RSA -keysize 3072 -validity 10000 \
    -dname 'CN=Quran Android Release'
)
```

### Build, verify, and send

Set `JAVA_HOME` and `ANDROID_HOME` as described above. Set `version` to the app's `versionName` and check that the target is the intended Android device before sending. Only the signed APK goes to the recipient.

```sh
(
  set -eu
  python3 scripts/check_quran.py
  ./gradlew :app:assembleRelease

  version=0.1.0
  signing_dir="$HOME/.local/share/quran-android/signing"
  tools="$ANDROID_HOME/build-tools/35.0.0"
  out=app/build/outputs/apk/release
  signed="$out/quran-android-$version-release.apk"

  "$tools/zipalign" -P 16 -f 4 "$out/app-release-unsigned.apk" "$out/app-release-aligned.apk"
  "$tools/apksigner" sign --ks "$signing_dir/quran-release.keystore" \
    --ks-key-alias quran-release --ks-pass "file:$signing_dir/quran-release.pass" \
    --out "$signed" "$out/app-release-aligned.apk"
  "$tools/zipalign" -c -P 16 4 "$signed"
  "$tools/apksigner" verify --verbose --print-certs "$signed"
  shasum -a 256 "$signed"
)
```

The release certificate SHA-256 is `b12a323549cd1c1a584336b3c8ea46f04849335ea7e94fe2644e647312097f7c`. Compare this against the certificate digest printed by `apksigner verify` before sending updates.

Send the verified APK to the device over a private channel and install it there.

## Google Play bundle

Google Play takes an app bundle, and its base module may be at most 200 MB. Any Gradle task whose name starts with `bundle` therefore builds the app without the page fonts and the recognition models, and delivers them in the install-time asset pack `play/content_pack`. The pack's files are copied from the local asset directories into the ignored `play/content_pack/src/`. The app reads them through `AssetManager` at the same paths as in an APK. APK builds keep every asset in the app, and a checkout without the local assets builds a bundle with no pack.

The bundle is signed with Play's upload key, the `quran-upload` alias in `quran-upload.keystore`, with its password in `quran-upload.pass`. Both sit in the signing directory above, with the same permissions and backup as the release key. It is a separate key from `quran-release`: Play re-signs what users install with an app signing key that Google holds, so a Play install and a direct-install APK can't update each other. Set `QURAN_SIGNING_DIR` to use another directory. Without the keystore the bundle is unsigned. To create the upload key on a machine that has none, run the first-time key setup above with `quran-upload` in place of `quran-release` and `CN=Quran Android Upload`. If the key is lost, ask Play support to reset the upload key; the app signing key is unaffected.

The upload certificate SHA-256 is `d321cc87f04a9add6241ad716a65bacf415c83d24e5159c01e9faa83c80b5f57`. The [Play release epic](https://github.com/mrafik92/quran-android/issues/136) tracks the store listing and the content terms a Play build depends on.

```sh
(
  set -eu
  python3 scripts/check_quran.py
  ./gradlew :app:bundleRelease
  aab=app/build/outputs/bundle/release/app-release.aab
  "$JAVA_HOME/bin/jarsigner" -verify "$aab"

  # Install what Play would deliver to the connected device, from https://github.com/google/bundletool/releases.
  signing_dir="$HOME/.local/share/quran-android/signing"
  java -jar bundletool.jar build-apks --bundle "$aab" --output /tmp/quran.apks --connected-device \
    --ks "$signing_dir/quran-upload.keystore" --ks-key-alias quran-upload \
    --ks-pass "file:$signing_dir/quran-upload.pass"
  java -jar bundletool.jar get-size total --apks /tmp/quran.apks --modules base
  java -jar bundletool.jar install-apks --apks /tmp/quran.apks
)
```

On the device, check a Madani page, the Tajweed and Passages toggles, and that recitation practice offers the microphone. Increase `versionCode` for every upload.

## iOS and macOS

The [iOS and macOS epic](https://github.com/mrafik92/quran-android/issues/159) runs the shared Compose app from `:shared` on iPhone, iPad and Apple silicon Macs. `iosApp/` is a UIKit shell that hosts it, and `iosApp/README.md` covers its build phases, fonts, memory and project file. Code for iOS alone goes in `shared/src/iosMain` or `iosApp/`; give a shared screen an `expect` function with an Android `actual` that keeps Android's behaviour.

- Use Xcode 26 or later with an iOS simulator runtime, plus JDK 21 and the Android SDK as above, since the Xcode build runs Gradle. Build and run on a simulator of your own rather than one somebody has open, and delete it afterwards:

  ```sh
  (
    set -eu
    udid=$(xcrun simctl create Quran-check "iPhone 17 Pro")
    xcrun simctl boot "$udid"
    xcodebuild -project iosApp/iosApp.xcodeproj -scheme iosApp -destination "platform=iOS Simulator,id=$udid" \
      -derivedDataPath build/ios-derived build
    xcrun simctl install "$udid" build/ios-derived/Build/Products/Debug-iphonesimulator/Quran.app
    xcrun simctl launch "$udid" io.github.mrafik92.quran
  )
  ```

- Before opening a PR that touches `:shared` or `iosApp/`, also run `./gradlew :shared:iosSimulatorArm64Test -PiosTestDevice=<udid>` and the simulator build. The **iOS CI** workflow runs both on macOS 26 with Xcode 26.6, without the local assets, for pull requests and pushes to main that change more than documentation, `backend/` or the other workflows. `iosApp/scripts/run-steps.sh` sets the reader's saved settings and drives one screen with taps, keys and screenshots; the README shows the study smoke tests it covers. Attach simulator screenshots for reader, study and iPad layout changes.
- The bundle copies the local Madani, passage and recitation assets when they are present, about 500 MB with all of them. The App Store takes that size, but the content terms for each asset apply to a TestFlight or App Store build as they do to a Play build.
- On a Mac the app runs as a "Designed for iPad" app (`SUPPORTS_MAC_DESIGNED_FOR_IPHONE_IPAD`). Running it there, on a device, or from TestFlight needs a signing team. Keep the team out of git: choose it in Xcode only for a local run and don't commit the project change, or pass `DEVELOPMENT_TEAM=<team id>` to `xcodebuild`.

### TestFlight

Shipping to TestFlight needs a membership in the Apple Developer Program, an App Store Connect record for the bundle ID `io.github.mrafik92.quran` with the Arabic name, the privacy answers that match `iosApp/iosApp/PrivacyInfo.xcprivacy`, and "iPhone and iPad Apps on Apple Silicon Macs" left on in the record's pricing and availability. Xcode's automatic signing creates the distribution certificate and profile in the team. Upload with an App Store Connect API key with the Admin role, or App Manager with access to cloud-managed distribution certificates, which automatic signing uses. Keep its `.p8` file in the signing directory above with mode 600 and its key ID and issuer ID in the password manager, never in git or in a workflow log. [#167](https://github.com/mrafik92/quran-android/issues/167) tracks the account, the first upload and the device checks.

Set `MARKETING_VERSION` to the app's `versionName` in `iosApp/project.yml`, increase `CURRENT_PROJECT_VERSION` for every upload, and run `xcodegen generate` in `iosApp/`. Then archive and upload:

```sh
(
  set -eu
  python3 scripts/check_quran.py
  team=XXXXXXXXXX  # The Developer Program team ID.
  key_id=XXXXXXXXXX issuer=00000000-0000-0000-0000-000000000000
  signing_dir="$HOME/.local/share/quran-android/signing"
  archive=build/ios/Quran.xcarchive
  key="$signing_dir/AuthKey_$key_id.p8"
  # The API key also lets automatic signing create the distribution certificate and profile without an Xcode login.
  xcodebuild -project iosApp/iosApp.xcodeproj -scheme iosApp -configuration Release \
    -destination 'generic/platform=iOS' -archivePath "$archive" DEVELOPMENT_TEAM="$team" -allowProvisioningUpdates \
    -authenticationKeyPath "$key" -authenticationKeyID "$key_id" -authenticationKeyIssuerID "$issuer" archive
  # Exports for App Store Connect and uploads, with iosApp/ExportOptions.plist.
  xcodebuild -exportArchive -archivePath "$archive" -exportOptionsPlist iosApp/ExportOptions.plist \
    -exportPath build/ios/export -allowProvisioningUpdates \
    -authenticationKeyPath "$key" -authenticationKeyID "$key_id" -authenticationKeyIssuerID "$issuer"
)
```

Once App Store Connect has processed the build, add it to an internal TestFlight group, then install it from TestFlight on an iPhone, an iPad and an Apple silicon Mac. Run the smoke test on the iPhone. On the iPad and the Mac, also check window resizing, the arrow and Page Up/Down keys, Escape, and right-click on a word.

## Content and playback

- Keep the Tanzil Uthmani file byte-for-byte with its original notice. On content updates, fetch from the primary provider, update the checksum after review, run the asset check, and spot-check surahs 1, 2, 9 and 114.
- QuranEnc serves the two English translations and Arabic Al-Muyassar tafseer. Preserve wording, footnotes, edition and publisher attribution. Verify provider terms and update the in-app source details when changing editions.
- Quran.com serves Tafsir Ibn Kathir (resource 14) as HTML through Quran Foundation's API, whose developer terms cap stored API content at one week. `EditionProvider.refreshAfter` makes the app read a saved or downloaded surah again once it is a week old and replace it, and show the saved copy when that fails. The terms name Content Sync as the only path for a lasting offline copy of a tafsir, and it needs a client secret on a server, so [#139](https://github.com/mrafik92/quran-android/issues/139) stays open on that. The app keeps the HTML's paragraphs and drops the markup. Quran.com sends a commentary that covers several ayat with the first ayah and leaves the rest empty, and it leaves out ayat it never explains separately. The study view sets the chosen tafseer or translation under each ayah. Consecutive ayat with the same note show it once with the range, and the later ayat point back to it. Smoke-test 2:3–4 with Al-Mukhtasar and 86:16 with Ibn Kathir.
- The long-press word card verifies the selected Madani word against Quran.com by verse, position, and glyphs, then checks the [Quranpedia](https://api.quranpedia.net/) glossaries for that ayah. Prefer an exact word match, then the shortest phrase that matches one location and contains the selection. Label phrase explanations and preserve book attribution. If neither matches, offer Al-Muyassar ayah tafseer through QuranEnc. Smoke-test an exact gloss (12:15, وَأَجْمَعُوا), a phrase (1:1, بِسْمِ), and the tafseer fallback (12:15, فَلَمَّا).
- Ayah audio comes from one of two hosts, set per reciter by `AudioHost` in `Recitation.kt`. Quran Foundation's mirror (`mirrors.quranicaudio.com/everyayah/`) carries the same files as EveryAyah for five reciters, and its [developer terms](https://api-docs.quran.foundation/legal/developer-terms/) cover streaming them and keeping them offline when the user asks, the files stay in the app's private storage, and the app credits Quran Foundation and the reciter. EveryAyah publishes no terms, so use it only for a recording Quran Foundation lacks, which today means Al-Muaiqly, Al-Ajamy and Al-Qatami ([#145](https://github.com/mrafik92/quran-android/issues/145)). Before adding a reciter, look for it on Quran Foundation's hosts first. Keep the ayah-to-file mapping keyed by surah and ayah. After adding or changing a reciter, run `python3 scripts/check_reciters.py`, which checks that each reciter's host serves the first and last ayah of each surah. On a device, check a few reciters, first and last ayat, interruptions, and lock-screen controls.
- The Downloads screen (settings sheet) keeps reciters and editions under `no_backup/offline/downloads/`, which only deleting the item removes. Notes opened and ayat played online are saved under `no_backup/offline/cache/`, with played audio capped at 250 MB and evicted oldest first. Downloaded audio keeps the hosts' `SSSAAA.mp3` names under the reciter's directory and is found by the ayah's address on either host, so add new reciters' sizes to `DownloadEstimates`. Offline storage of the EveryAyah-only reciters has no stated permission ([#12](https://github.com/mrafik92/quran-android/issues/12)); the maintainer chose to ship it, and #145 tracks moving them. After changing downloads, kill the app mid-download and check it resumes, then check playback and the study view offline.
- Android Auto browses `RecitationService`, a `MediaLibraryService`, through `CarLibrary`: surah, then ayah, then reciter, each list starting at the saved reading position and reciter, with a Continue row first. Car recitation moves the reading position ayah by ayah, and a connected car keeps recitation going when the phone app is closed. Voice requests name a surah ("سورة الكهف", "surat al kahf"); anything else resumes. Test with the [Desktop Head Unit](https://developer.android.com/training/cars/testing/dhu): a sideloaded build only appears after enabling *Unknown sources* in Android Auto's developer settings. [#155](https://github.com/mrafik92/quran-android/issues/155) tracks the car checks.
- Keep bookmarks, reading position, playback and future practice references keyed on `VerseKey`. The [memorization epic](https://github.com/mrafik92/quran-android/issues/10) tracks passage selection, repeat loops, hide/reveal recall, and local review scheduling. Keep practice progress independent of bookmarks.

## Content backend

Quran Foundation's developer terms allow a lasting offline copy of a tafsir only through Content Sync, which needs a client secret that must stay on a server. `backend/` is that server side. [#148](https://github.com/mrafik92/quran-android/issues/148) tracks moving the app's Ibn Kathir onto it. Until that lands, the app still reads Ibn Kathir from Quran.com.

- `backend/sync/content_sync.py` runs in the **Content sync** workflow. It gets an application token for the app registered in the Developer Console and, for each tafsir in the `TAFSIR_IDS` variable, follows the Content Sync protocol, lays the rows out one surah at a time as the app reads them, and uploads the surahs that changed. It stores a tafsir's sync token last, so a run that stops halfway is repeated in full, and one tafsir failing doesn't stop the others.
- `backend/worker/` is the Cloudflare Worker `quran-android-content`, served only at `https://quran-content.rafikii.co`, which is also the repository variable `CONTENT_BASE_URL`. It keeps the surahs, a manifest with each surah's checksum and the last sync time, and the sync token in Workers KV. It serves surahs and the manifest to requests that carry the app's `x-app-id`, and accepts writes only with the upload token. It never calls Quran Foundation. Two things protect its quota. A custom security rule on the `rafikii.co` zone, set in the Cloudflare dashboard, blocks requests to this hostname that lack the app's `x-app-id`, except the `/v1/admin/` paths the sync job uses. It runs before the Worker, so scanners and bots don't use the Worker's daily requests, and the `workers.dev` address is off so the rule can't be bypassed. A rate limit in `wrangler.toml` then slows a client that does send the id, but Cloudflare's count is loose and a refused read still counts. The zone's one free rate limiting rule guards other services on the domain, so leave it alone; a firm per-address limit for this hostname needs a paid plan. Past the free plan's 100,000 requests a day reads fail until midnight UTC, and the app shows its saved copies.
- Never commit the tafsir's text, upload it as a build artifact or print it in a log. The repository and its Actions logs are public, and the terms treat content there as redistribution. The workflow runs on a schedule or by hand only, so a pull request from a fork can't reach the secrets.

Settings live in the repository's Actions configuration. The secrets are `QF_CLIENT_SECRET`, `QF_PRELIVE_CLIENT_SECRET` and `CONTENT_UPLOAD_TOKEN`. The variables are `QF_CLIENT_ID`, `QF_PRELIVE_CLIENT_ID`, `CONTENT_BASE_URL`, `TAFSIR_IDS` (Quran Foundation tafsir numbers separated by commas, 14 being Ibn Kathir), and `CONTENT_SYNC_ENABLED`, which starts the daily schedule when it is `true`. `CONTENT_UPLOAD_TOKEN` must equal the Worker's `UPLOAD_TOKEN` secret, so rotate both together:

```sh
(
  set -eu
  cd backend/worker
  token=$(openssl rand -hex 32)
  printf '%s' "$token" | npx wrangler secret put UPLOAD_TOKEN
  printf '%s' "$token" | gh secret set CONTENT_UPLOAD_TOKEN
)
```

Deploy the Worker with `npx wrangler deploy` from `backend/worker` after `npx wrangler login`. Run a sync from the Actions tab or with `gh workflow run content-sync.yml -f environment=production`. Quran Foundation's prelive environment holds surahs 1 and 2 only, and a run refuses to overwrite one environment's content with the other's unless it is started with `-f replace=true`. Test with `python3 -m unittest` in `backend/sync` and `node --test` in `backend/worker`; CI runs both. After changing the sync or the Worker, run a sync by hand and check the manifest: `curl -H 'x-app-id: io.github.mrafik92.quran' "$CONTENT_BASE_URL/v1/tafsirs/14"`.

## Local Madani page assets

The local reader preview uses the [KFGQPC 1421H layout](https://qul.tarteel.ai/resources/mushaf-layout/10) and the matching QCF V2 page fonts from Quran Foundation (`https://verses.quran.foundation/fonts/quran/hafs/v2/ttf/p{1..604}.ttf`). The page JSON came from the public KFGQPC mirror at revision `dad9cf67588ab66c914c155924d8a3699704a03d`. Keep the downloaded assets in the ignored `app/src/main/assets/madani-local/` directory. Confirm the terms of the page JSON before including it in a distributed build.

Quran Foundation's [developer terms](https://api-docs.quran.foundation/legal/developer-terms/) allow bundling fonts taken from its documented CDN, as part of the app only, while the maintainer keeps an active [Developer Console](https://dev-console.quran.foundation/) account and the app credits Quran Foundation, which the Sources dialog does. Take the fonts from that CDN, not from another mirror. [QUL's version 3.2 download](https://qul.tarteel.ai/resources/font/249) is byte-identical for 602 pages, and Quran Foundation's newer `p72.ttf` and `p250.ttf` correct word glyphs in 3:170 and 13:10.

To reproduce the preview, copy the mirror's `data/pages/page-*.json` and the CDN's TTFs (`p1.ttf` through `p604.ttf`) to that directory. Run `uv run --with fonttools python scripts/check_madani.py` to validate glyph coverage and ayah order and generate the Madani page index. A checkout without the local assets uses Tanzil's page starts and the bundled Amiri Quran font.

For tajweed colors, place the QCF V4 tajweed page fonts (`https://verses.quran.foundation/fonts/quran/hafs/v4/colrv1/ttf/p{1..604}.ttf`) in `app/src/main/assets/madani-local/tajweed/`. They use the same glyph codes as the V2 page JSON and carry the Complex's tajweed colors in COLR/CPAL tables. The reader measures each word at runtime, so line justification adapts to their widths. The **التجويد** (Tajweed) toggle is available when `tajweed/p1.ttf` is present and falls back to the plain V2 font for any missing page. The same Developer Console account and in-app credit cover bundling them. QUL lists the V4 font as withdrawn pending proofreading, so check that listing before a release and report any coloring mistake to Quran Foundation.

## Thematic passage shading

For local previews, place the unmodified [Qur’an QA 2023 Task A passage collection](https://gitlab.com/bigirqu/quran-qa-2023/-/blob/main/Task-A/data/Thematic_QPC/QQA23_TaskA_QPC_v1.1.tsv) at `app/src/main/assets/thematic-local/QQA23_TaskA_QPC_v1.1.tsv`. The reader uses its verse ranges to alternate shading by passage, starting plain in each surah. Earlier ranges take precedence where published boundaries overlap. The **المقاطع** (Passages) toggle is available when the source asset is present. Keep the local dataset out of git and verify the source terms before distributing it.

## Recitation from memory

The microphone in hide-and-reveal practice runs [tarteel-ai/whisper-base-ar-quran](https://huggingface.co/tarteel-ai/whisper-base-ar-quran) (Apache 2.0) through the pinned `third_party/whisper.cpp` submodule (v1.9.5), on the CPU, with [Silero VAD](https://huggingface.co/ggml-org/whisper-vad) (MIT) for speech detection. Audio stays on the device. Run `git submodule update --init` and install NDK 28.2.13676358 and CMake 3.31.6 with `sdkmanager` before building.

The recognizer is told the words the reciter should say next (`app/src/main/cpp/recitation.h`). Where it is nearly undecided it takes the expected word, and where it clearly hears another word, that stands. The tracker flags a wrong word only when the heard word is itself a word of the Quran, and treats letters that sound alike, such as ق and ك, as the same.

The models live in the ignored `app/src/main/assets/recitation-local/` directory, and recitation is offered only when both are present. To reproduce them, convert the Hugging Face checkpoint with whisper.cpp's `models/convert-h5-to-ggml.py`, after setting `max_length` to `max_target_positions` (448) in a copy of its `config.json`, since the converter otherwise writes the wrong text context. Quantize it with `whisper-quantize` to `ggml-base-ar-quran-q8_0.bin`, because 5-bit models mishear words, and add `ggml-silero-v6.2.0.bin` from the VAD repository. The model card does not document the training data, so confirm its terms before distributing a build with it.

`RecitationMatcherTest` in `shared/src/commonTest` replays recognizer output for both EveryAyah reciters from `shared/src/commonTest/resources/recitation/`, on the JVM and in the iOS simulator. Correct recitations must reveal at least 95% of words with no flags. Before changing the recognizer, the listener or the tracker, run the evaluation in [`scripts/recitation_eval`](scripts/recitation_eval/README.md), which measures words revealed, false flags and mistakes caught on recordings of ordinary reciters, and compare with the numbers recorded there. To inspect a device session, run `adb shell setprop log.tag.Recitation DEBUG` and read `adb logcat -s Recitation`. On a device, check a skipped word, a wrong word, a one-letter slip such as تعلمون for يعلمون, a repeated ayah, starting from a long-pressed ayah on a page with two surahs, and a noisy room.

## Smoke test

Open a surah and a juz offline. Verify page 49 starts at 2:283, turn a page, and tap an ayah to open tafseer directly. Choose Repeat from here, tap the same ayah or a later ayah in the same surah, and verify the player loops only that range. Tap the stop button, then verify regular Play runs without a loop. Leave and use Continue reading. Toggle a bookmark and restart. With connectivity, switch between both translations, open tafseer and check footnotes, then play from a non-first ayah with each reciter. Lock the screen and verify pause and resume. Disable connectivity and confirm the reader stays usable and study/audio errors are visible.
