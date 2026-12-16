package io.github.mrafik92.quran

import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.engine.darwin.Darwin
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import okio.FileSystem
import okio.Path
import platform.Foundation.NSDate
import platform.Foundation.NSString
import platform.Foundation.precomposedStringWithCanonicalMapping
import platform.Foundation.timeIntervalSince1970

actual fun currentTimeMillis(): Long = (NSDate().timeIntervalSince1970 * 1000).toLong()

@Suppress("CAST_NEVER_SUCCEEDS")
actual fun String.toNfc(): String = (this as NSString).precomposedStringWithCanonicalMapping

actual val IoDispatcher: CoroutineDispatcher get() = Dispatchers.IO

actual val SystemFiles: FileSystem get() = FileSystem.SYSTEM

internal actual val SystemTemporaryDirectory: Path get() = FileSystem.SYSTEM_TEMPORARY_DIRECTORY

internal actual fun platformHttpClient(configure: HttpClientConfig<*>.() -> Unit): HttpClient = HttpClient(Darwin, configure)
