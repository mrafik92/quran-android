# Contributing

Thank you for helping improve Quran Android. Bug reports, content corrections, accessibility fixes and focused pull requests are all welcome.

## Reporting issues

- **Content errors** are the most important reports. Include the surah and ayah, the screen where you saw the error (page, tafseer, translation, word card or audio), the edition or reciter, and a link to the upstream source if you have one. Errors that come from a provider such as QuranEnc, Quran.com, Quranpedia or EveryAyah may need to be fixed upstream, but please report them here as well.
- **Bugs**: include the app version (Android Settings → Apps → القرآن (Quran) → App info), your Android version and device, and the steps that reproduce the problem.
- **Security issues**: please don't open a public issue. See [SECURITY.md](SECURITY.md).

## Pull requests

1. Open an issue first or comment on an existing one, unless the change is small. That way we can agree on the approach before you write the code.
2. Branch from `main` and keep the change limited to that one issue.
3. Before pushing, run the same checks as CI:

   ```sh
   python3 scripts/check_quran.py
   ./gradlew :app:lintDebug :app:testDebugUnitTest :shared:testDebugUnitTest :app:assembleDebug
   ```

4. In the pull request, describe what changed and how you tested it, and add `Closes #N` if it completes an issue. For changes to the reader, the study view or playback, attach a screenshot or short notes from testing on a device.

Check your change for right-to-left layout, screen reader support and failure handling (offline, timeouts, missing optional assets). [AGENTS.md](AGENTS.md) has the full workflow notes, including the content rules, the optional local assets, the recitation evaluation harness and the smoke test.

## Content rules

- Never edit the bundled Tanzil text. It is kept byte for byte with its copyright notice, and `scripts/check_quran.py` checks its digest.
- Keep translation and tafseer wording, footnotes and attributions exactly as the provider publishes them.
- Don't commit the optional local assets (Madani fonts, tajweed fonts, passage data, recognition models). Their directories are git-ignored on purpose.

## License

By contributing, you agree that your contributions are licensed under the [GNU General Public License v3.0](LICENSE).
