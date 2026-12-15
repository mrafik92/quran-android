package io.github.mrafik92.quran

import okio.BufferedSink
import okio.BufferedSource
import okio.FileSystem
import okio.IOException
import okio.Path
import okio.buffer
import okio.use
import kotlin.coroutines.cancellation.CancellationException
import kotlin.random.Random

/** How much of an item is on the device: complete files, the files it needs, and the bytes it takes. */
data class OfflineUsage(val files: Int, val total: Int, val bytes: Long) {
    val state get() = when {
        files <= 0 && bytes <= 0L -> OfflineState.None
        files >= total -> OfflineState.Complete
        else -> OfflineState.Partial
    }
}

enum class OfflineState { None, Partial, Complete }

/** What was downloaded for a translation or tafseer, kept beside its text for later update checks. */
data class EditionRecord(
    val provider: String,
    val version: String,
    /** The provider's last update, in seconds since 1970, when it publishes one. */
    val lastUpdate: Long?,
    val downloadedAt: Long
)

/**
 * The files behind offline use, under one [root].
 *
 * Explicit downloads and automatic saves live in separate trees. `downloads/` holds what the reader chose on the
 * Downloads screen and is removed only by deleting that item. `cache/` holds notes opened and ayat played online;
 * clearing the cache, or the played-audio cache's size limit, only ever removes files there.
 *
 * Audio files keep the hosts' `SSSAAA.mp3` names under the reciter's directory, so they stay keyed by surah and
 * ayah. Each surah's notes are one file per edition, written by [writeNotes].
 */
class OfflineStore(val root: Path, val files: FileSystem = SystemFiles) {
    private val textDownloads = root / "downloads" / "text"
    private val audioDownloads = root / "downloads" / "audio"
    private val textCache = root / "cache" / "text"

    /** The player's played-audio cache. Only its own evictor and clearing the cache remove files here. */
    val audioCacheDirectory = root / "cache" / "audio"

    fun downloadedNotes(edition: String, surah: Int) = textDownloads / safe(edition) / "$surah.notes"
    private fun cachedNotes(edition: String, surah: Int) = textCache / safe(edition) / "$surah.notes"

    /** Whether [path] is a complete file on the device. */
    fun isFile(path: Path) = files.metadataOrNull(path)?.isRegularFile == true

    private fun size(path: Path) = files.metadataOrNull(path)?.size ?: 0L

    /**
     * A surah's notes from the device when they are there, a download first and then a save from an earlier
     * reading. Otherwise [fetch] reads them online, and they are saved to the cache for next time. A file that
     * can't be read is removed and fetched again rather than shown broken.
     *
     * With [refreshAfter], a copy saved longer ago than that is read again online and replaced where it was. If
     * that fails, as it does offline, the saved copy still shows.
     */
    suspend fun readNotes(
        edition: String,
        surah: Int,
        refreshAfter: Long? = null,
        now: Long = currentTimeMillis(),
        fetch: suspend () -> Map<Int, StudyNote>
    ): Map<Int, StudyNote> {
        var stale: Pair<Path, Map<Int, StudyNote>>? = null
        for (file in listOf(downloadedNotes(edition, surah), cachedNotes(edition, surah))) {
            if (!isFile(file)) continue
            val saved = try {
                files.source(file).buffer().use(::readNotes)
            } catch (_: IOException) {
                files.delete(file, mustExist = false)
                continue
            }
            val modified = files.metadataOrNull(file)?.lastModifiedAtMillis ?: 0L
            if (refreshAfter == null || now - modified < refreshAfter) return saved
            stale = file to saved
            break
        }
        val notes = try {
            fetch()
        } catch (cancelled: CancellationException) {
            // The reader left the surah. A saved copy isn't an answer to a request nobody is waiting for.
            throw cancelled
        } catch (failure: Exception) {
            return stale?.second ?: throw failure
        }
        try {
            writeAtomically(files, stale?.first ?: cachedNotes(edition, surah)) { writeNotes(notes, it) }
        } catch (_: IOException) {
            // A full disk only costs the saved copy; the notes still show.
        }
        return notes
    }

    fun saveDownloadedNotes(edition: String, surah: Int, notes: Map<Int, StudyNote>) =
        writeAtomically(files, downloadedNotes(edition, surah)) { writeNotes(notes, it) }

    fun textUsage(edition: String, surahs: Int): OfflineUsage {
        val entries = files.listOrNull(textDownloads / safe(edition)).orEmpty()
        val notes = entries.count { NotesFile.matches(it.name) }
        return OfflineUsage(notes, surahs, entries.sumOf(::size))
    }

    fun writeEditionRecord(edition: String, record: EditionRecord) {
        val properties = buildMap {
            put("provider", record.provider)
            put("version", record.version)
            record.lastUpdate?.let { put("lastUpdate", it.toString()) }
            put("downloadedAt", record.downloadedAt.toString())
        }
        writeAtomically(files, textDownloads / safe(edition) / EditionRecordFile) { it.write(encodeProperties(properties)) }
    }

    fun editionRecord(edition: String): EditionRecord? {
        val file = textDownloads / safe(edition) / EditionRecordFile
        if (!isFile(file)) return null
        val properties = decodeProperties(files.read(file) { readByteArray() })
        return EditionRecord(
            properties["provider"].orEmpty(),
            properties["version"].orEmpty(),
            properties["lastUpdate"]?.toLongOrNull(),
            properties["downloadedAt"]?.toLongOrNull() ?: 0L
        )
    }

    fun deleteText(edition: String) = deleteRecursively(textDownloads / safe(edition))

    fun audioFile(directory: String, surah: Int, ayah: Int) = audioDownloads / safe(directory) / audioName(surah, ayah)

    /** Where a download in progress keeps its bytes, so an interrupted one continues rather than starting over. */
    fun partialFile(file: Path) = checkNotNull(file.parent) / (file.name + ".part")

    /**
     * The downloaded file for an ayah's address on either audio host, when the whole file is on the device. Both
     * hosts carry the same files under the same directory names, so a download made from one serves the other.
     */
    fun downloadedAudio(url: String): Path? {
        val match = AyahAudioUrl.matchEntire(url) ?: return null
        val (directory, surah, ayah) = match.destructured
        if (directory == "." || directory == "..") return null
        return audioFile(directory, surah.toInt(), ayah.toInt()).takeIf(::isFile)
    }

    fun audioUsage(directory: String, ayat: Int): OfflineUsage {
        val entries = files.listOrNull(audioDownloads / safe(directory)).orEmpty()
        return OfflineUsage(entries.count { AudioName.matches(it.name) }, ayat, entries.sumOf(::size))
    }

    fun deleteAudio(directory: String) = deleteRecursively(audioDownloads / safe(directory))

    /** The bytes of notes saved from reading. The played-audio cache reports its own size. */
    fun textCacheBytes(): Long {
        if (files.metadataOrNull(textCache)?.isDirectory != true) return 0L
        return files.listRecursively(textCache).filter(::isFile).sumOf(::size)
    }

    fun clearTextCache() = deleteRecursively(textCache)

    /** Removes [path] and everything under it, and reports whether nothing is left there. */
    private fun deleteRecursively(path: Path): Boolean = try {
        files.deleteRecursively(path, mustExist = false)
        true
    } catch (_: IOException) {
        false
    }

    private fun safe(name: String): String {
        require(name.isNotEmpty() && name != "." && name != ".." && '/' !in name) { name }
        return name
    }

    companion object {
        private const val EditionRecordFile = "edition.properties"
        private val AyahAudioUrl = Regex(
            """https://(?:everyayah\.com/data|mirrors\.quranicaudio\.com/everyayah)/([^/]+)/(\d{3})(\d{3})\.mp3"""
        )
        private val AudioName = Regex("""\d{6}\.mp3""")
        private val NotesFile = Regex("""\d+\.notes""")

        fun audioName(surah: Int, ayah: Int) =
            surah.toString().padStart(3, '0') + ayah.toString().padStart(3, '0') + ".mp3"
    }
}

/** Replaces [file] only once the new contents are complete, so a reader never sees half a file. */
fun writeAtomically(files: FileSystem, file: Path, write: (BufferedSink) -> Unit) {
    val directory = checkNotNull(file.parent)
    files.createDirectories(directory)
    val temporary = directory / "${file.name}${Random.nextLong().toULong()}.tmp"
    try {
        files.sink(temporary, mustCreate = true).buffer().use(write)
        files.atomicMove(temporary, file)
    } finally {
        files.delete(temporary, mustExist = false)
    }
}

private const val NotesFormat = 1

/**
 * Writes a surah's notes exactly as they were read, wording, footnotes and missing ayat included, so the study
 * view shows a saved surah the same way it shows one read online. Numbers are big-endian, as Java's
 * `DataOutputStream` wrote them, and strings are length-prefixed UTF-8, since a long tafseer note can pass the
 * 64 KB limit of `writeUTF`.
 */
fun writeNotes(notes: Map<Int, StudyNote>, output: BufferedSink) {
    output.writeInt(NotesFormat)
    output.writeInt(notes.size)
    notes.entries.sortedBy { it.key }.forEach { (ayah, note) ->
        output.writeInt(ayah)
        output.writeText(note.text)
        output.writeText(note.footnotes)
    }
    output.flush()
}

fun readNotes(input: BufferedSource): Map<Int, StudyNote> {
    if (input.readInt() != NotesFormat) throw IOException("Unknown notes format")
    val count = input.readInt()
    if (count !in 0..1000) throw IOException("Bad note count")
    val notes = mutableMapOf<Int, StudyNote>()
    repeat(count) {
        val ayah = input.readInt()
        notes[ayah] = StudyNote(input.readText(), input.readText())
    }
    if (!input.exhausted()) throw IOException("Trailing data")
    return notes.entries.sortedBy { it.key }.associate { it.key to it.value }
}

private fun BufferedSink.writeText(value: String) {
    val bytes = value.encodeToByteArray()
    writeInt(bytes.size)
    write(bytes)
}

private fun BufferedSource.readText(): String {
    val size = readInt()
    if (size !in 0..(64 shl 20)) throw IOException("Bad text size")
    return readByteArray(size.toLong()).decodeToString()
}
