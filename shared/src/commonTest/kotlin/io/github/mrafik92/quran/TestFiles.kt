package io.github.mrafik92.quran

import okio.Path
import kotlin.random.Random

/** A new empty directory under the platform's temporary directory, for one test. */
fun temporaryDirectory(name: String): Path =
    (SystemTemporaryDirectory / "$name-${Random.nextLong().toULong()}").also(SystemFiles::createDirectories)
