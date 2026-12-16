package io.github.mrafik92.quran

import kotlinx.coroutines.test.runTest
import okio.IOException
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

class FetchToFileTest {
    private val root = temporaryDirectory("downloads")
    private val store = OfflineStore(root)
    private val files = store.files

    @AfterTest
    fun cleanUp() {
        files.deleteRecursively(root)
    }

    /** The bytes of [content] from [from] on, as a response body. */
    private fun bytes(content: ByteArray, from: Int = 0): BodyStream {
        var position = from
        return BodyStream { buffer ->
            if (position >= content.size) return@BodyStream -1
            val count = minOf(buffer.size, content.size - position)
            content.copyInto(buffer, 0, position, position + count)
            position += count
            count
        }
    }

    private fun write(path: okio.Path, content: ByteArray) {
        files.createDirectories(path.parent!!)
        files.write(path) { write(content) }
    }

    private fun read(path: okio.Path) = files.read(path) { readByteArray() }

    @Test
    fun anInterruptedFileContinuesFromItsPartialBytes() = runTest {
        val content = ByteArray(1000) { it.toByte() }
        val target = store.audioFile("Alafasy_128kbps", 2, 286)
        write(store.partialFile(target), content.copyOf(400))
        val offsets = mutableListOf<Long>()
        fetchToFile(store, target, { offset, read ->
            offsets += offset
            read(HttpBody(206, content.size - offset, bytes(content, offset.toInt())))
        })
        assertEquals(listOf(400L), offsets)
        assertContentEquals(content, read(target))
        assertFalse(files.exists(store.partialFile(target)))
    }

    @Test
    fun aServerThatIgnoresTheRangeReplacesThePartialFile() = runTest {
        val content = ByteArray(300) { (it * 7).toByte() }
        val target = store.audioFile("Alafasy_128kbps", 1, 1)
        write(store.partialFile(target), ByteArray(120) { 9 })
        fetchToFile(store, target, { _, read -> read(HttpBody(200, content.size.toLong(), bytes(content))) })
        assertContentEquals(content, read(target))
    }

    @Test
    fun aDroppedConnectionKeepsWhatArrivedForTheNextAttempt() = runTest {
        val content = ByteArray(500) { it.toByte() }
        val target = store.audioFile("Alafasy_128kbps", 1, 7)
        var position = 0
        val dropping = BodyStream { buffer ->
            if (position >= 200) throw IOException("reset")
            val count = minOf(buffer.size, 200 - position)
            content.copyInto(buffer, 0, position, position + count)
            position += count
            count
        }
        assertFailsWith<IOException>("The dropped connection should fail this attempt") {
            fetchToFile(store, target, { _, read -> read(HttpBody(200, content.size.toLong(), dropping)) })
        }
        assertFalse(files.exists(target))
        assertEquals(200L, files.metadata(store.partialFile(target)).size)
        fetchToFile(store, target, { offset, read ->
            assertEquals(200L, offset)
            read(HttpBody(206, content.size - offset, bytes(content, offset.toInt())))
        })
        assertContentEquals(content, read(target))
    }

    @Test
    fun aPartialFileStoppedJustBeforeItsMoveIsKept() = runTest {
        val content = ByteArray(256) { it.toByte() }
        val target = store.audioFile("Alafasy_128kbps", 10, 95)
        write(store.partialFile(target), content)
        fetchToFile(store, target, { offset, read ->
            assertEquals(256L, offset)
            read(HttpBody(416, 0, bytes(ByteArray(0)), fileLength = 256))
        })
        assertContentEquals(content, read(target))
    }

    @Test
    fun aPartialFileTheServerDoesNotRecognizeStartsAgain() = runTest {
        val target = store.audioFile("Alafasy_128kbps", 10, 96)
        write(store.partialFile(target), ByteArray(300))
        assertFailsWith<IOException>("A partial file longer than the server's should be dropped") {
            fetchToFile(store, target, { _, read -> read(HttpBody(416, 0, bytes(ByteArray(0)), fileLength = 256)) })
        }
        assertFalse(files.exists(store.partialFile(target)))
        assertFalse(files.exists(target))
    }

    @Test
    fun aShortResponseIsNotTakenAsComplete() = runTest {
        val target = store.audioFile("Alafasy_128kbps", 1, 2)
        assertFailsWith<IOException>("A short body should fail") {
            fetchToFile(store, target, { _, read -> read(HttpBody(200, 100, bytes(ByteArray(60)))) })
        }
        assertFalse(files.exists(target))
    }

    @Test
    fun anErrorStatusFailsWithoutWritingTheFile() = runTest {
        val target = store.audioFile("Alafasy_128kbps", 1, 3)
        val error = assertFailsWith<HttpStatusException>("404 should fail") {
            fetchToFile(store, target, { _, read -> read(HttpBody(404, null, bytes(ByteArray(0)))) })
        }
        assertEquals(404, error.status)
        assertFalse(files.exists(target))
    }
}
