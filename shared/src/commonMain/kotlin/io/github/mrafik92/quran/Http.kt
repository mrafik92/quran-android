package io.github.mrafik92.quran

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.timeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.HttpHeaders
import io.ktor.utils.io.readAvailable
import okio.IOException

/** Study text: a surah of a translation or tafseer, and the provider's list of editions. */
const val TextTimeoutMillis = 10_000L

/** The long-press word card's lookups, which the reader waits on. */
const val WordTimeoutMillis = 8_000L

/** Ayah audio for downloads: how long to wait for the connection, and then for each read. */
const val DownloadConnectTimeoutMillis = 15_000L
const val DownloadReadTimeoutMillis = 20_000L

/** The app's one HTTP client. Each request sets its own timeouts. */
object Http {
    val client: HttpClient by lazy {
        platformHttpClient {
            install(HttpTimeout)
            // Error responses are read by the callers, as their status, rather than thrown.
            expectSuccess = false
        }
    }
}

/** Downloads text from [url], waiting up to [timeoutMillis] to connect and then for each read. */
suspend fun fetchText(url: String, timeoutMillis: Long = TextTimeoutMillis, client: HttpClient = Http.client): String {
    val response = client.get(url) {
        timeout {
            connectTimeoutMillis = timeoutMillis
            socketTimeoutMillis = timeoutMillis
        }
    }
    val status = response.status.value
    if (status >= 400) throw IOException("HTTP $status for $url")
    return response.body<ByteArray>().decodeToString()
}

/** Opens [url] for [fetchToFile], asking for the bytes from [offset] on, and hands the response to [read]. */
suspend fun openRange(
    url: String,
    offset: Long,
    client: HttpClient = Http.client,
    read: suspend (HttpBody) -> Unit
) {
    client.prepareGet(url) {
        timeout {
            connectTimeoutMillis = DownloadConnectTimeoutMillis
            socketTimeoutMillis = DownloadReadTimeoutMillis
        }
        // Compressed responses would make the byte offsets and lengths meaningless.
        header(HttpHeaders.AcceptEncoding, "identity")
        if (offset > 0) header(HttpHeaders.Range, "bytes=$offset-")
    }.execute { response ->
        val status = response.status.value
        val length = response.headers[HttpHeaders.ContentLength]?.toLongOrNull()
        val fileLength = response.headers[HttpHeaders.ContentRange]?.substringAfterLast('/')?.toLongOrNull()
        val stream = if (status in 200..299) {
            val channel = response.bodyAsChannel()
            BodyStream { buffer -> channel.readAvailable(buffer, 0, buffer.size) }
        } else {
            BodyStream { -1 }
        }
        read(HttpBody(status, length, stream, fileLength))
    }
}
