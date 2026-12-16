# Recitation recognizer for iOS and macOS

`recitation.def` binds the C interface in `app/src/main/cpp/recitation_c.h`, which Android's JNI also calls, so both platforms run the same recognizer and speech detector on whisper.cpp. Build the library with Xcode installed:

```sh
scripts/build_ios_recitation.sh            # build/recitation-ios/Recitation.xcframework: ios-arm64, ios-arm64-simulator
scripts/build_ios_recitation.sh --macos    # adds macos-arm64
```

Each slice holds one static `librecitation.a` with whisper.cpp, ggml and the interface, and `Headers/recitation_c.h`. `shared/build.gradle.kts` points each target's cinterop at its slice, and its `buildIosRecitation` task runs the script when the XCFramework is missing or the interface, the script or whisper.cpp has changed, so `./gradlew :shared:iosSimulatorArm64Test` or an iOS link builds it first. `kotlin.mpp.enableCInteropCommonization` in `gradle.properties` lets `iosMain` call the binding.

`shared/src/iosMain/.../WhisperRecognizer.kt` uses it as Android's `WhisperRecognizer.kt` uses the JNI functions:

- `WhisperRecognizer.load` and `SileroDetector.load` read the models in place from `assets/recitation-local/` in the app bundle, where the iOS app's build copies them,, since whisper.cpp reads a path, or from a path given. Either returns null when its model is missing or broken, or the CPU can't run it. `close()` frees the model.
- whisper.cpp's warnings and errors go to the standard error through `recitation_log_set`.
- The guide's skeletons are passed joined by spaces with length -1, on between 1 and 4 threads. The result is read as UTF-8 lines of `word<TAB>probability` and freed with `recitation_text_free`. Null means recognition failed.
- The speech detector reads 512-sample frames of 16 kHz mono audio. A negative probability means detection failed.
- Each handle is used from one thread at a time: the shared `RecitationListener` runs the recognizer on a thread of its own. `RecitationListener.stop()` returns a job that completes once the session no longer uses the recognizer and the detector; close them, or start another listener with them, only after it, as `ListenerRecognition.kt` does. `IosRecitation.kt` gives the app's practice this recognizer, detector and microphone.

The microphone (`RecitationListener.ios.kt`) records with AVAudioEngine in the play-and-record session category, turns on the input's voice processing for noise suppression, and converts to 16 kHz mono 512-sample frames with AVAudioConverter for the shared `SpeechSegmenter`. Call `requestMicrophonePermission()` first; the app's `Info.plist` needs `NSMicrophoneUsageDescription`.

The library uses the ARMv8.2 dot product and half precision instructions, like Android's arm64 build. Every Apple silicon Mac and iPhone from the A13 on has them. On an older iPhone, `WhisperRecognizer.supported` is false, since the sysctls `hw.optional.arm.FEAT_DotProd` and `hw.optional.arm.FEAT_FP16` aren't 1, and nothing loads. To run there, build with `RECITATION_ARM_ARCH=armv8-a`, which is slower. The oldest systems are iOS 16.4 and macOS 13.3, for the Accelerate BLAS that ggml calls on the encoder.

`scripts/test_recitation_host.sh` builds the same interface for this Mac and checks it on the recordings in `scripts/recitation_host/cases.txt` with the local models. Run it after changing `recitation_c.h`, `recitation_c.cpp` or `recitation.h`. `WhisperRecognizerTest` in `shared/src/iosTest` runs the same recordings in the simulator through cinterop, the speech detector and the segmenter; Gradle fetches them with `scripts/test_recitation_host.sh --fetch-only` when the models are present, and without the models the test passes over its checks with a message.
