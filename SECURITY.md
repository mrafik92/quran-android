# Security policy

## Reporting a vulnerability

Please report security issues privately through [GitHub's private vulnerability reporting](https://github.com/mrafik92/quran-android/security/advisories/new). Don't open a public issue.

Please include the affected version, the steps to reproduce, and the possible impact. You should get a reply within a week.

## Scope

The app has no accounts and no server of its own. Reading state stays on the device, and microphone audio for recitation practice is processed on the device and never uploaded. The reports most useful to us involve:

- Handling of responses from the content providers (QuranEnc, Quran.com, Quranpedia, EveryAyah).
- Storage of local data, or exposure of it to other apps.
- The native recognition code in `app/src/main/cpp/`.

Only the latest version on `main` gets security fixes.
