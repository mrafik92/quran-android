plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Google Play takes an app bundle whose base module is at most 200 MB, so a bundle build moves the page fonts and
// the recognition models into an install-time asset pack. APK builds keep them in the app.
val playBundle = gradle.startParameter.taskNames.any { it.substringAfterLast(':').startsWith("bundle") }
val localAssets = layout.projectDirectory.dir("src/main/assets")
val hasPackAssets = localAssets.file("madani-local/p1.ttf").asFile.exists() ||
    localAssets.file("recitation-local/ggml-base-ar-quran-q8_0.bin").asFile.exists()

// Google Play's upload key, which is not the key that signs the direct-install APK. It stays outside the repo,
// and without it a bundle is built unsigned.
val signingDir = File(
    providers.environmentVariable("QURAN_SIGNING_DIR").orNull
        ?: "${System.getProperty("user.home")}/.local/share/quran-android/signing"
)
val uploadKeystore = File(signingDir, "quran-upload.keystore")
val uploadPassword = File(signingDir, "quran-upload.pass")
val signBundle = playBundle && uploadKeystore.exists() && uploadPassword.exists()

android {
    namespace = "io.github.mrafik92.quran"
    compileSdk = 36
    ndkVersion = "28.2.13676358"

    defaultConfig {
        applicationId = "io.github.mrafik92.quran"
        minSdk = 24
        targetSdk = 36
        versionCode = 45
        versionName = "0.7.34"
        // The recitation recognizer is native. arm64 covers phones, and x86_64 the emulator.
        ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
        externalNativeBuild { cmake { arguments += "-DANDROID_STL=c++_static" } }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.31.6"
        }
    }
    // whisper.cpp reads the recognition model from a file, which is copied out of the APK stored uncompressed.
    androidResources {
        noCompress += "bin"
        // The app's default pattern, plus the files the asset pack carries.
        if (playBundle && hasPackAssets) {
            ignoreAssetsPattern = "!.svn:!.git:!.ds_store:!*.scc:.*:<dir>_*:!CVS:!thumbs.db:!picasa.ini:!*~:*.ttf:*.bin"
        }
    }
    if (hasPackAssets) assetPacks += ":content_pack"
    // The interface is Arabic whatever the device language, so Play must install the Arabic resources for everyone.
    bundle { language { enableSplit = false } }

    signingConfigs {
        if (signBundle) create("upload") {
            storeFile = uploadKeystore
            storeType = "pkcs12"
            storePassword = uploadPassword.readText().trim()
            keyAlias = "quran-upload"
            keyPassword = storePassword
        }
    }
    buildTypes {
        release { if (signBundle) signingConfig = signingConfigs.getByName("upload") }
    }

    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
kotlin { jvmToolchain(21) }
// The pack's files are staged before any task that reads them.
if (hasPackAssets) tasks.matching { "AssetPack" in it.name }.configureEach { dependsOn(":content_pack:stageAssets") }
tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach {
    compilerOptions.jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
}

dependencies {
    implementation(project(":shared"))
    implementation(platform("androidx.compose:compose-bom:2025.05.01"))
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.media3:media3-exoplayer:1.6.1")
    implementation("androidx.media3:media3-session:1.6.1")
    testImplementation("junit:junit:4.13.2")
}
