package io.github.mrafik92.quran

import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import kotlinx.coroutines.CoroutineDispatcher
import okio.FileSystem
import okio.Path

/** The wall-clock time in milliseconds since 1970. */
expect fun currentTimeMillis(): Long

/** The text in Unicode normalization form C, as `java.text.Normalizer` gives it on Android. */
expect fun String.toNfc(): String

/** The device's own files. */
expect val SystemFiles: FileSystem

/** Where the platform keeps temporary files. */
internal expect val SystemTemporaryDirectory: Path

/** An HTTP client on the platform's own networking: OkHttp on Android, NSURLSession on Apple platforms. */
internal expect fun platformHttpClient(configure: HttpClientConfig<*>.() -> Unit): HttpClient

/** The dispatcher for blocking reads and writes of files: `Dispatchers.IO` on every platform. */
expect val IoDispatcher: CoroutineDispatcher
