# Google Play listing

What goes into Play Console for `io.github.mrafik92.quran`. Keep it in step with the app: when a feature, permission or content source changes, update the text and answers here in the same pull request, then copy them into Play Console.

## Store listing

- **Default language:** Arabic (`ar`). **Translation:** English, United States (`en-US`).
- **Title, short description, full description:** the `.txt` files in `ar/` and `en-US/`. Limits are 30, 80 and 4,000 characters. The title is a working title until the maintainer confirms the name.
- **App icon:** `images/icon-512.png`, rendered from `images/icon.svg`, which is the launcher emblem on its background color.
- **Feature graphic:** `images/feature-1024x500.png`, rendered from `images/feature.svg`.
- **Phone screenshots:** `images/phone/`, 1080×1920, from a Play bundle install with every local asset. Play rejects a screenshot whose long side is more than twice its short side, so set `adb shell wm size 1080x1920` before capturing on a taller screen.
- **Category:** Books & Reference. **Tags:** Books & Reference.
- **Contact:** a public email is required. Website: `https://mrafik92.github.io/quran-android/`.
- **Privacy policy:** `https://mrafik92.github.io/quran-android/privacy.html`.

To render the images again: `rsvg-convert images/icon.svg -o images/icon-512.png` and `rsvg-convert images/feature.svg -o images/feature-1024x500.png`.

## App content declarations

| Section | Answer | Why |
| --- | --- | --- |
| Privacy policy | The URL above | |
| App access | All functionality is available without special access | No sign-in |
| Ads | No ads | |
| Content rating | Reference / educational, no user-generated content, no sharing of location, no purchases | Expect "Everyone" |
| Target audience | 13 and over | The app is not designed for children, which keeps it out of the Families requirements |
| News app | No | |
| Data safety: data collected | None | The app has no server and sends nothing to the developer. Recitation audio is processed on the device and discarded. Requests to content providers carry no user data beyond what any web request does |
| Data safety: data shared | None | |
| Advertising ID | Not used | |
| Government, financial, health | No to each | |

If the app ever adds accounts, analytics, crash reporting or sync, the data safety answers and the privacy policy change first.

## Foreground service declarations

Play asks for a use case and a video for each foreground service type in the manifest.

| Type | Use case to select | What the video shows |
| --- | --- | --- |
| `mediaPlayback` | Media playback: audio playback that continues when the app is in the background | Start a recitation, leave the app, and the notification and lock-screen controls keep working |
| `dataSync` | Network transfer: download that the user starts | On the Downloads screen start a reciter download, leave the app, and pause and cancel it from the progress notification |

Record each on a device with `adb shell screenrecord --time-limit 45 /sdcard/demo.mp4`, upload it somewhere Play reviewers can open, and paste the link.

## Permissions

| Permission | Shown to the user as | Used for |
| --- | --- | --- |
| `RECORD_AUDIO` | Microphone, asked when recitation practice starts, after an in-app explanation | On-device recognition of the user's recitation |
| `POST_NOTIFICATIONS` | Notifications, asked on the first download | Playback controls and download progress |
| `INTERNET`, `ACCESS_NETWORK_STATE` | — | Fetching content, and warning before large downloads on mobile data |
| `FOREGROUND_SERVICE*` | — | The two services above |

## Releases

- Upload the bundle from `./gradlew :app:bundleRelease`. See "Google Play bundle" in [AGENTS.md](../../AGENTS.md).
- A personal developer account created after 13 November 2023 needs a closed test with at least 12 testers opted in for 14 days in a row before it can apply for production.
- Play App Signing: the upload key is `quran-upload`, a different key from the one that signs the direct-install APK, and Google generates and holds the app signing key. A direct-install app therefore has to be removed before installing from Play.
