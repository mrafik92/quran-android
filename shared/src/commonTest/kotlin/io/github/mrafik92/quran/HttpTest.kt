package io.github.mrafik92.quran

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.HttpTimeoutCapability
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import okio.IOException
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class HttpTest {
    private val requests = mutableListOf<HttpRequestData>()

    private fun client(respond: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData) =
        HttpClient(MockEngine { request -> requests += request; respond(request) }) {
            install(HttpTimeout)
            expectSuccess = false
        }

    private fun HttpRequestData.timeouts() = checkNotNull(getCapabilityOrNull(HttpTimeoutCapability))

    @Test
    fun textIsReadAsUtf8WithTenSecondTimeouts() = runTest {
        val client = client { respond("الفاتحة".encodeToByteArray(), HttpStatusCode.OK) }
        assertEquals("الفاتحة", fetchText("https://quranenc.com/api/v1/translations/list", client = client))
        val timeouts = requests.single().timeouts()
        assertEquals(10_000L, timeouts.connectTimeoutMillis)
        assertEquals(10_000L, timeouts.socketTimeoutMillis)
    }

    @Test
    fun wordLookupsWaitEightSeconds() = runTest {
        val client = client { respond("[]", HttpStatusCode.OK) }
        fetchText("https://api.quranpedia.net/v1/ayah/1/1/meanings", WordTimeoutMillis, client)
        assertEquals(8_000L, requests.single().timeouts().socketTimeoutMillis)
        assertEquals(8_000L, requests.single().timeouts().connectTimeoutMillis)
    }

    @Test
    fun anErrorStatusFailsTextAsAnIoErrorThatIsRetried() = runTest {
        val client = client { respond("", HttpStatusCode.NotFound) }
        val error = assertFailsWith<IOException> { fetchText("https://example.com/missing", client = client) }
        // Only audio downloads give up on a 4xx at once, as before.
        assertEquals(false, error is HttpStatusException)
    }

    @Test
    fun aRangedDownloadAsksForTheRestUncompressed() = runTest {
        val content = ByteArray(100_000) { it.toByte() }
        val client = client {
            respond(
                content.copyOfRange(400, content.size), HttpStatusCode.PartialContent,
                headersOf(HttpHeaders.ContentRange, "bytes 400-99999/100000")
            )
        }
        var received: ByteArray? = null
        var status = 0
        var fileLength: Long? = null
        openRange("https://mirrors.quranicaudio.com/everyayah/Alafasy_128kbps/002286.mp3", 400, client) { body ->
            status = body.status
            fileLength = body.fileLength
            val output = okio.Buffer()
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = body.stream.read(buffer)
                if (count < 0) break
                output.write(buffer, 0, count)
            }
            received = output.readByteArray()
        }
        val request = requests.single()
        assertEquals("bytes=400-", request.headers[HttpHeaders.Range])
        assertEquals("identity", request.headers[HttpHeaders.AcceptEncoding])
        assertEquals(15_000L, request.timeouts().connectTimeoutMillis)
        assertEquals(20_000L, request.timeouts().socketTimeoutMillis)
        assertEquals(206, status)
        assertEquals(100_000L, fileLength)
        assertContentEquals(content.copyOfRange(400, content.size), received)
    }

    @Test
    fun aFreshDownloadSendsNoRangeAndAnErrorHasNoBody() = runTest {
        val client = client { respond("Not here", HttpStatusCode.NotFound) }
        var count = 0
        openRange("https://everyayah.com/data/Nasser_Alqatami_128kbps/001001.mp3", 0, client) { body ->
            assertEquals(404, body.status)
            count = body.stream.read(ByteArray(16))
        }
        assertNull(requests.single().headers[HttpHeaders.Range])
        assertEquals(-1, count)
    }
}
