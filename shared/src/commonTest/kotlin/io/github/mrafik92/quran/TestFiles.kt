package io.github.mrafik92.quran

import okio.Path
import okio.Path.Companion.toPath
import kotlin.random.Random

/** A new empty directory under the platform's temporary directory, for one test. */
fun temporaryDirectory(name: String): Path =
    (SystemTemporaryDirectory / "$name-${Random.nextLong().toULong()}").also(SystemFiles::createDirectories)

/** The lines of the app's bundled Tanzil Uthmani text. */
fun bundledTanzilLines(): List<String> =
    SystemFiles.read(TestAssetsPath.toPath() / "quran-uthmani.txt") { generateSequence { readUtf8Line() }.toList() }
