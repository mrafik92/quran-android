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

// The tests read the app's bundled Tanzil text and their own resources, and the iOS recognizer test the local
// recitation models and the recordings scripts/test_recitation_host.sh fetches. iOS tests run in the simulator, from
// a working directory of their own, so they are given absolute paths.
val testAssets = tasks.register("generateTestAssetsPath") {
    val paths = mapOf(
        "TestAssetsPath" to rootProject.file("app/src/main/assets").absolutePath,
        "TestRecitationHostPath" to rootProject.file("scripts/recitation_host").absolutePath,
        "TestResourcesPath" to file("src/commonTest/resources").absolutePath
    )
    val output = layout.buildDirectory.dir("generated/testAssets/kotlin")
    inputs.property("paths", paths)
    outputs.dir(output)
    doLast {
        val file = output.get().file("io/github/mrafik92/quran/TestAssetsPath.kt").asFile
        file.parentFile.mkdirs()
        val constants = paths.entries.joinToString("\n") { (name, directory) ->
            val path = directory.replace("\\", "\\\\").replace("\"", "\\\"").replace("$", "\${'$'}")
            "const val $name = \"$path\""
        }
        file.writeText("package io.github.mrafik92.quran\n\n$constants\n")
    }
}

// The recordings for the iOS recognizer test, fetched once into the host test's ignored build directory. Only a
// checkout with the local models fetches them, and the test passes over a recording it lacks.
val recitationModels = rootProject.file("app/src/main/assets/recitation-local/ggml-base-ar-quran-q8_0.bin")
val fetchRecitationRecordings = tasks.register<Exec>("fetchRecitationRecordings") {
    description = "Fetches the recordings the iOS recognizer test transcribes."
    onlyIf("the local recitation models are present") { recitationModels.exists() }
    commandLine(rootProject.file("scripts/test_recitation_host.sh").path, "--fetch-only")
    isIgnoreExitValue = true
}

// The recitation recognizer for iOS: whisper.cpp with the C interface in app/src/main/cpp/recitation_c.h, which
// Android's JNI also calls, built by scripts/build_ios_recitation.sh. It is rebuilt when the interface, the build
// script or the pinned whisper.cpp changes, and needs Xcode and CMake, so only iOS builds run it, and only on a Mac:
// elsewhere, as on CI's Linux runner, the iOS targets don't build and a task that reaches it, such as the IDE's
// import, passes over it.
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
    onlyIf("the host is a Mac with Xcode") { org.jetbrains.kotlin.konan.target.HostManager.hostIsMac }
    environment("IOS_DEPLOYMENT_TARGET", IosDeploymentTarget)
    commandLine(rootProject.file("scripts/build_ios_recitation.sh").path)
}

// The app's logic that Android, iOS and macOS share. The interface still lives in :app, and moves here later.
kotlin {
    androidTarget {
        compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
    }
    // The iOS app links the shared code as one static framework, Shared, which embedAndSignAppleFrameworkForXcode
    // builds for the Xcode target being compiled.
    listOf(iosArm64() to "ios-arm64", iosSimulatorArm64() to "ios-arm64-simulator").forEach { (target, slice) ->
        target.compilations.getByName("main") {
            cinterops.create("recitation") {
                definitionFile.set(file("src/nativeInterop/cinterop/recitation.def"))
                includeDirs(recitationFramework.map { it.dir("$slice/Headers") })
                extraOpts("-libraryPath", recitationFramework.get().dir(slice).asFile.path)
            }
        }
        target.binaries.framework {
            baseName = "Shared"
            isStatic = true
            binaryOption("bundleId", "io.github.mrafik92.quran.shared")
        }
        // Link for the oldest iOS with the Accelerate BLAS that ggml calls, which the library is built for.
        target.binaries.configureEach {
            freeCompilerArgs += "-Xoverride-konan-properties=osVersionMin.${target.konanTarget.name}=$IosDeploymentTarget"
        }
    }
    jvmToolchain(21)

    sourceSets {
        commonMain.dependencies {
            // The app's screens. On Android these resolve to the same androidx Compose 1.8 artifacts as the app's BOM.
            api(compose.runtime)
            api(compose.foundation)
            api(compose.material3)
            api(compose.ui)
            api(compose.components.resources)
            api("org.jetbrains.kotlinx:kotlinx-coroutines-core:$coroutines")
            implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.8.1")
            api("io.ktor:ktor-client-core:$ktor")
            api("com.squareup.okio:okio:$okio")
            // Locks for caches shared between threads. The version kotlinx-coroutines already brings in.
            implementation("org.jetbrains.kotlinx:atomicfu:0.28.0")
        }
        androidMain.dependencies {
            implementation("io.ktor:ktor-client-okhttp:$ktor")
            // The system back action, as the app has always handled it.
            implementation("androidx.activity:activity-compose:1.10.1")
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
        // Screens composed and drawn in the simulator. Android's unit tests have no window to draw them in.
        iosTest.dependencies {
            @OptIn(org.jetbrains.compose.ExperimentalComposeLibrary::class)
            implementation(compose.uiTest)
        }
    }
}

// The iOS tests run in a simulator Kotlin picks, which may be one somebody is using. -PiosTestDevice=<UDID or name>
// runs them in another.
providers.gradleProperty("iosTestDevice").orNull?.let { device ->
    tasks.withType<org.jetbrains.kotlin.gradle.targets.native.tasks.KotlinNativeSimulatorTest>().configureEach {
        this.device.set(device)
    }
}

// Strings, the Amiri Quran font and the logo, shared by every platform. The generated Res class sits in the app's
// package, so screens on both sides of the module boundary reach Res.string.* without an import.
compose.resources {
    publicResClass = true
    packageOfResClass = "io.github.mrafik92.quran"
    generateResClass = always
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
tasks.matching { it.name == "iosSimulatorArm64Test" }.configureEach { dependsOn(fetchRecitationRecordings) }
