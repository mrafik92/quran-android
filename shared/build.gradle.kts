plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.multiplatform")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.compose")
}

val IosDeploymentTarget = "16.4"

// Built with Kotlin 2.1.21, the compiler the project uses. Newer releases of these need a newer Kotlin.
val ktor = "3.2.3"
val okio = "3.13.0"
val coroutines = "1.10.2"

// The tests read the app's bundled Tanzil text. iOS tests run in the simulator, from a working directory of its own,
// so they are given the assets' absolute path.
val testAssets = tasks.register("generateTestAssetsPath") {
    val directory = rootProject.file("app/src/main/assets").absolutePath
    val output = layout.buildDirectory.dir("generated/testAssets/kotlin")
    inputs.property("directory", directory)
    outputs.dir(output)
    doLast {
        val file = output.get().file("io/github/mrafik92/quran/TestAssetsPath.kt").asFile
        file.parentFile.mkdirs()
        val path = directory.replace("\\", "\\\\").replace("\"", "\\\"").replace("$", "\${'$'}")
        file.writeText("package io.github.mrafik92.quran\n\nconst val TestAssetsPath = \"$path\"\n")
    }
}

// The recitation recognizer for iOS: whisper.cpp with the C interface in app/src/main/cpp/recitation_c.h, which
// Android's JNI also calls, built by scripts/build_ios_recitation.sh. It is rebuilt when the interface, the build
// script or the pinned whisper.cpp changes, and needs Xcode and CMake, so only iOS builds run it.
val recitationFramework = rootProject.layout.buildDirectory.dir("recitation-ios/Recitation.xcframework")
val buildRecitation = tasks.register<Exec>("buildIosRecitation") {
    group = "build"
    description = "Builds Recitation.xcframework, the recitation recognizer for iOS."
    val cpp = rootProject.file("app/src/main/cpp")
    val whisper = rootProject.file("third_party/whisper.cpp")
    inputs.files(fileTree(cpp) { exclude("recitation_jni.cpp") }).withPropertyName("interface")
    inputs.file(rootProject.file("scripts/build_ios_recitation.sh")).withPropertyName("script")
    inputs.files(
        fileTree(whisper) { include("CMakeLists.txt", "cmake/**", "include/**", "src/**", "ggml/**"); exclude("**/.git") }
    ).withPropertyName("whisper")
    inputs.property("iosDeploymentTarget", IosDeploymentTarget)
    outputs.dir(recitationFramework)
    environment("IOS_DEPLOYMENT_TARGET", IosDeploymentTarget)
    commandLine(rootProject.file("scripts/build_ios_recitation.sh").path)
}

// The app's logic that Android, iOS and macOS share. The interface still lives in :app, and moves here later.
kotlin {
    androidTarget {
        compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
    }
    listOf(iosArm64() to "ios-arm64", iosSimulatorArm64() to "ios-arm64-simulator").forEach { (target, slice) ->
        target.compilations.getByName("main") {
            cinterops.create("recitation") {
                definitionFile.set(file("src/nativeInterop/cinterop/recitation.def"))
                includeDirs(recitationFramework.map { it.dir("$slice/Headers") })
                extraOpts("-libraryPath", recitationFramework.get().dir(slice).asFile.path)
            }
        }
        // Link for the oldest iOS with the Accelerate BLAS that ggml calls, which the library is built for.
        target.binaries.configureEach {
            freeCompilerArgs += "-Xoverride-konan-properties=osVersionMin.${target.konanTarget.name}=$IosDeploymentTarget"
        }
    }
    jvmToolchain(21)

    sourceSets {
        commonMain.dependencies {
            implementation(compose.runtime)
            api("org.jetbrains.kotlinx:kotlinx-coroutines-core:$coroutines")
            implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.8.1")
            api("io.ktor:ktor-client-core:$ktor")
            api("com.squareup.okio:okio:$okio")
        }
        androidMain.dependencies {
            implementation("io.ktor:ktor-client-okhttp:$ktor")
        }
        iosMain.dependencies {
            implementation("io.ktor:ktor-client-darwin:$ktor")
        }
        commonTest {
            kotlin.srcDir(testAssets)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:$coroutines")
            implementation("io.ktor:ktor-client-mock:$ktor")
        }
    }
}

android {
    namespace = "io.github.mrafik92.quran.shared"
    compileSdk = 36
    defaultConfig { minSdk = 24 }
    // The recitation listener logs through android.util.Log, which the unit tests' android.jar only stubs.
    testOptions { unitTests.isReturnDefaultValues = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

tasks.matching { it.name.startsWith("cinteropRecitation") }.configureEach { dependsOn(buildRecitation) }
