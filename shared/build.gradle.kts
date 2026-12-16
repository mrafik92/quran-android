plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.multiplatform")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.compose")
}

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

// The app's logic that Android, iOS and macOS share. The interface still lives in :app, and moves here later.
kotlin {
    androidTarget {
        compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
    }
    // The iOS app links the shared code as one static framework, Shared, which embedAndSignAppleFrameworkForXcode
    // builds for the Xcode target being compiled.
    listOf(iosArm64(), iosSimulatorArm64()).forEach { target ->
        target.binaries.framework {
            baseName = "Shared"
            isStatic = true
            binaryOption("bundleId", "io.github.mrafik92.quran.shared")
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
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
