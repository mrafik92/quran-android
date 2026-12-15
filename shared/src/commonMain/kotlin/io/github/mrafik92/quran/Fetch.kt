package io.github.mrafik92.quran

import okio.IOException
import okio.Path
import okio.use

/** A response body, read a chunk at a time. [read] fills the start of the buffer and returns the count, or -1 at the end. */
fun interface BodyStream {
    suspend fun read(buffer: ByteArray): Int
}

/**
 * A response body for [fetchToFile]: its status, the length of this response, and the whole file's length when the
 * server names it in `Content-Range`.
 */
class HttpBody(val status: Int, val length: Long?, val stream: BodyStream, val fileLength: Long? = null)

class HttpStatusException(val status: Int) : IOException("HTTP $status")

/**
 * Downloads one file into its partial file and moves it into place once complete. Bytes already in the partial file
 * from an interrupted attempt are asked for again only if the server can't continue from them. [open] receives the
 * offset to ask for and hands the response to its second argument. [onBytes] receives each chunk's size, and may
 * throw to stop.
 */
suspend fun fetchToFile(
    store: OfflineStore,
    target: Path,
    open: suspend (offset: Long, read: suspend (HttpBody) -> Unit) -> Unit,
    onBytes: (Int) -> Unit = {}
) {
    val files = store.files
    val partial = store.partialFile(target)
    files.createDirectories(checkNotNull(target.parent))
    val offset = files.metadataOrNull(partial)?.takeIf { it.isRegularFile }?.size ?: 0L
    open(offset) { body ->
        val append = when (body.status) {
            206 -> offset > 0
            200 -> false
            416 -> {
                // Stopped after the last byte but before the move, the partial file is the whole file. Otherwise
                // the server can't continue from these bytes, so they don't belong to its file. Start again.
                if (offset > 0 && body.fileLength == offset) null
                else {
                    files.delete(partial, mustExist = false)
                    throw IOException("Range not satisfiable")
                }
            }
            else -> throw HttpStatusException(body.status)
        }
        if (append == null) return@open
        var written = 0L
        files.openReadWrite(partial).use { output ->
            // Each chunk goes straight to the file, so bytes that arrived survive a dropped connection.
            var position = if (append) output.size() else 0L.also { output.resize(0) }
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = body.stream.read(buffer)
                if (count < 0) break
                output.write(position, buffer, 0, count)
                position += count
                written += count
                onBytes(count)
            }
            // Flushing a file handle syncs it to the disk.
            output.flush()
        }
        if (body.length != null && written != body.length) throw IOException("Incomplete download")
    }
    files.atomicMove(partial, target)
}
