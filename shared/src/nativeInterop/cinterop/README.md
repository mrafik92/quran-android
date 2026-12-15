# Recitation recognizer for iOS and macOS

`recitation.def` binds the C interface in `app/src/main/cpp/recitation_c.h`, which Android's JNI also calls, so both platforms run the same recognizer and speech detector on whisper.cpp. Build the library with Xcode installed:

```sh
scripts/build_ios_recitation.sh            # build/recitation-ios/Recitation.xcframework: ios-arm64, ios-arm64-simulator
scripts/build_ios_recitation.sh --macos    # adds macos-arm64
```

Each slice holds one static `librecitation.a` with whisper.cpp, ggml and the interface, and `Headers/recitation_c.h`. Point each target's cinterop at its slice:

```kotlin
val recitation = rootProject.layout.projectDirectory.dir("build/recitation-ios/Recitation.xcframework")
mapOf(iosArm64() to "ios-arm64", iosSimulatorArm64() to "ios-arm64-simulator").forEach { (target, slice) ->
    target.compilations.getByName("main").cinterops.create("recitation") {
        definitionFile.set(file("src/nativeInterop/cinterop/recitation.def"))
        includeDirs(recitation.dir("$slice/Headers"))
        extraOpts("-libraryPath", recitation.dir(slice).asFile.path)
    }
}
```

Use it as `WhisperRecognizer.kt` uses the JNI functions:

- Copy the models from `recitation-local/` in the app's resources to files, since whisper.cpp reads a path, and load them with `recitation_recognizer_load` and `recitation_speech_detector_load`. Either returns null when its model is missing or broken.
- Call `recitation_log_set(null, null)` first to silence whisper.cpp, or pass a callback that logs from `RECITATION_LOG_WARN` up.
- Pass the guide's skeletons joined by spaces with length -1, and between 1 and 4 threads. Read the result as UTF-8 lines of `word<TAB>probability` and free it with `recitation_text_free`. Null means recognition failed.
- Feed the speech detector 512-sample frames of 16 kHz mono audio. A negative probability means detection failed.
- Use each handle from one thread at a time.

The library uses the ARMv8.2 dot product and half precision instructions, like Android's arm64 build. Every Apple silicon Mac and iPhone from the A13 on has them. On an older iPhone, check that the sysctls `hw.optional.arm.FEAT_DotProd` and `hw.optional.arm.FEAT_FP16` are 1 before loading, or build with `RECITATION_ARM_ARCH=armv8-a`, which is slower. The oldest systems are iOS 16.4 and macOS 13.3, for the Accelerate BLAS that ggml calls on the encoder.

`scripts/test_recitation_host.sh` builds the same interface for this Mac and checks it on three recordings with the local models. Run it after changing `recitation_c.h`, `recitation_c.cpp` or `recitation.h`.
