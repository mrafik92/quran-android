# Quran Android workflows

## Work tracking

- Use the private [repository](https://github.com/mrafik92/quran-android) and [GitHub Project](https://github.com/users/mrafik92/projects/2).
- Put new work in a repository issue with a user outcome, acceptance criteria, validation steps, and known dependencies. Add it to the Project, set priority and milestone, and attach it to the relevant epic as a sub-issue. Use parent epics to track multi-ticket outcomes. Create sub-issues with `gh issue create --parent <epic-number>` and add them to Project 2 with `gh project item-add 2 --owner mrafik92 --url <issue-url>` if they are not already present.
- Triage in Backlog, move started work to In Progress in Board, and close through a linked pull request when the acceptance criteria pass. Use Roadmap and milestones for release planning.

## Android build and delivery

- Use JDK 21, Android SDK Platform 35 and Build Tools 35.0.0. Set JAVA_HOME and ANDROID_HOME or configure the SDK in Android Studio. Use the checked-in Gradle wrapper.
- Run `./gradlew :app:lintDebug :app:testDebugUnitTest :app:assembleDebug` and `python3 scripts/check_quran.py` before opening a PR. Install on a device with `./gradlew :app:installDebug`.
- Branch from main, keep changes scoped to the issue, and put `Closes #N` in the PR body when it completes the work. Review accessibility, RTL, content accuracy, and failure handling as applicable. Attach device verification notes or screenshots for reader and playback changes.
- CI runs on pushes to main and pull requests and stores a debug APK. To distribute an internal preview, run the release workflow against main with a new version tag after CI passes and the device smoke tests are complete. If no runner is available, check the Actions job annotation and link the blocker in the release ticket. A locally verified debug APK can be attached to a private draft release for review. Use separate signing credentials for production distribution and keep them outside git.

## Content and playback

- Keep the Tanzil Uthmani file byte-for-byte with its original notice. On content updates, fetch from the primary provider, update the checksum after review, run the asset check, and spot-check surahs 1, 2, 9 and 114.
- QuranEnc serves the two English translations and Arabic Al-Muyassar tafseer. Preserve wording, footnotes, edition and publisher attribution. Verify provider terms and update the in-app source details when changing editions.
- EveryAyah serves ayah audio over HTTPS. Verify usage rights before expanding distribution or adding downloads. Keep the ayah-to-file mapping keyed by surah and ayah. Check both reciters, first and last ayat, interruptions, and lock-screen controls on a device.
- Keep bookmarks, reading position, playback and future practice references keyed on `VerseKey`. The [memorization epic](https://github.com/mrafik92/quran-android/issues/10) tracks passage selection, repeat loops, hide/reveal recall, and local review scheduling. Keep practice progress independent of bookmarks.

## Smoke test

Open a surah and a juz offline. Scroll, leave, and use Continue reading. Toggle a bookmark and restart. With connectivity, switch between both translations, open tafseer and check footnotes, then play from a non-first ayah with each reciter. Lock the screen and verify pause and resume. Disable connectivity and confirm the reader stays usable and study/audio errors are visible.
