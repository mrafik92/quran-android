package io.github.mrafik92.quran

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.util.Properties

/** How much of an item is on the device: complete files, the files it needs, and the bytes it takes. */
internal data class OfflineUsage(val files: Int, val total: Int, val bytes: Long) {
    val state get() = when {
        files <= 0 && bytes <= 0L -> OfflineState.None
        files >= total -> OfflineState.Complete
        else -> OfflineState.Partial
    }
}

internal enum class OfflineState { None, Partial, Complete }

/** What was downloaded for a translation or tafseer, kept beside its text for later update checks. */
internal data class EditionRecord(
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
internal class OfflineStore(val root: File) {
    private val textDownloads = File(root, "downloads/text")
    private val audioDownloads = File(root, "downloads/audio")
    private val textCache = File(root, "cache/text")

    /** Media3's played-audio cache. Only its own evictor and [clearCache] remove files here. */
    val audioCacheDirectory = File(root, "cache/audio")

    fun downloadedNotes(edition: String, surah: Int) = File(textDownloads, "${safe(edition)}/$surah.notes")
    private fun cachedNotes(edition: String, surah: Int) = File(textCache, "${safe(edition)}/$surah.notes")

    /**
     * A surah's notes from the device when they are there, a download first and then a save from an earlier
     * reading. Otherwise [fetch] reads them online, and they are saved to the cache for next time. A file that
     * can't be read is removed and fetched again rather than shown broken.
     *
     * With [refreshAfter], a copy saved longer ago than that is read again online and replaced where it was. If
     * that fails, as it does offline, the saved copy still shows.
     */
    fun readNotes(
        edition: String,
        surah: Int,
        refreshAfter: Long? = null,
        now: Long = System.currentTimeMillis(),
        fetch: () -> Map<Int, StudyNote>
    ): Map<Int, StudyNote> {
        var stale: Pair<File, Map<Int, StudyNote>>? = null
        for (file in listOf(downloadedNotes(edition, surah), cachedNotes(edition, surah))) {
            if (!file.isFile) continue
            val saved = try {
                file.inputStream().buffered().use(::readNotes)
            } catch (_: IOException) {
                file.delete()
                continue
            }
            if (refreshAfter == null || now - file.lastModified() < refreshAfter) return saved
            stale = file to saved
            break
        }
        val notes = try {
            fetch()
        } catch (failure: Exception) {
            return stale?.second ?: throw failure
        }
        try {
            writeAtomically(stale?.first ?: cachedNotes(edition, surah)) { writeNotes(notes, it) }
        } catch (_: IOException) {
            // A full disk only costs the saved copy; the notes still show.
        }
        return notes
    }

    fun saveDownloadedNotes(edition: String, surah: Int, notes: Map<Int, StudyNote>) =
        writeAtomically(downloadedNotes(edition, surah)) { writeNotes(notes, it) }

    fun textUsage(edition: String, surahs: Int): OfflineUsage {
        val files = File(textDownloads, safe(edition)).listFiles().orEmpty()
        val notes = files.count { NotesFile.matches(it.name) }
        return OfflineUsage(notes, surahs, files.sumOf { it.length() })
    }

    fun writeEditionRecord(edition: String, record: EditionRecord) {
        val properties = Properties().apply {
            setProperty("provider", record.provider)
            setProperty("version", record.version)
            record.lastUpdate?.let { setProperty("lastUpdate", it.toString()) }
            setProperty("downloadedAt", record.downloadedAt.toString())
        }
        writeAtomically(File(textDownloads, "${safe(edition)}/edition.properties")) { properties.store(it, null) }
    }

    fun editionRecord(edition: String): EditionRecord? {
        val file = File(textDownloads, "${safe(edition)}/edition.properties")
        if (!file.isFile) return null
        val properties = Properties().apply { file.inputStream().use(::load) }
        return EditionRecord(
            properties.getProperty("provider").orEmpty(),
            properties.getProperty("version").orEmpty(),
            properties.getProperty("lastUpdate")?.toLongOrNull(),
            properties.getProperty("downloadedAt")?.toLongOrNull() ?: 0L
        )
    }

    fun deleteText(edition: String) = File(textDownloads, safe(edition)).deleteRecursively()

    fun audioFile(directory: String, surah: Int, ayah: Int) =
        File(audioDownloads, "${safe(directory)}/${audioName(surah, ayah)}")

    /** Where a download in progress keeps its bytes, so an interrupted one continues rather than starting over. */
    fun partialFile(file: File) = File(file.parentFile, file.name + ".part")

    /**
     * The downloaded file for an ayah's address on either audio host, when the whole file is on the device. Both
     * hosts carry the same files under the same directory names, so a download made from one serves the other.
     */
    fun downloadedAudio(url: String): File? {
        val match = AyahAudioUrl.matchEntire(url) ?: return null
        val (directory, surah, ayah) = match.destructured
        if (directory == "." || directory == "..") return null
        return audioFile(directory, surah.toInt(), ayah.toInt()).takeIf { it.isFile }
    }

    fun audioUsage(directory: String, ayat: Int): OfflineUsage {
        val files = File(audioDownloads, safe(directory)).listFiles().orEmpty()
        return OfflineUsage(files.count { AudioName.matches(it.name) }, ayat, files.sumOf { it.length() })
    }

    fun deleteAudio(directory: String) = File(audioDownloads, safe(directory)).deleteRecursively()

    /** The bytes of notes saved from reading. The played-audio cache reports its own size. */
    fun textCacheBytes(): Long = textCache.walkBottomUp().filter { it.isFile }.sumOf { it.length() }

    fun clearTextCache() = textCache.deleteRecursively()

    private fun safe(name: String): String {
        require(name.isNotEmpty() && name != "." && name != ".." && '/' !in name) { name }
        return name
    }

    companion object {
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
internal fun writeAtomically(file: File, write: (java.io.OutputStream) -> Unit) {
    val directory = checkNotNull(file.parentFile)
    if (!directory.isDirectory && !directory.mkdirs()) throw IOException("Can't create $directory")
    val temporary = File.createTempFile(file.name, ".tmp", directory)
    try {
        temporary.outputStream().buffered().use(write)
        if (!temporary.renameTo(file)) throw IOException("Can't replace $file")
    } finally {
        temporary.delete()
    }
}

private const val NotesFormat = 1

/**
 * Writes a surah's notes exactly as they were read, wording, footnotes and missing ayat included, so the study
 * view shows a saved surah the same way it shows one read online. Strings are length-prefixed UTF-8, since a long
 * tafseer note can pass the 64 KB limit of [DataOutputStream.writeUTF].
 */
internal fun writeNotes(notes: Map<Int, StudyNote>, output: java.io.OutputStream) {
    val data = DataOutputStream(output)
    data.writeInt(NotesFormat)
    data.writeInt(notes.size)
    notes.toSortedMap().forEach { (ayah, note) ->
        data.writeInt(ayah)
        data.writeText(note.text)
        data.writeText(note.footnotes)
    }
    data.flush()
}

internal fun readNotes(input: java.io.InputStream): Map<Int, StudyNote> {
    val data = DataInputStream(input)
    if (data.readInt() != NotesFormat) throw IOException("Unknown notes format")
    val count = data.readInt()
    if (count !in 0..1000) throw IOException("Bad note count")
    val notes = sortedMapOf<Int, StudyNote>()
    repeat(count) {
        val ayah = data.readInt()
        notes[ayah] = StudyNote(data.readText(), data.readText())
    }
    if (data.read() != -1) throw IOException("Trailing data")
    return notes
}

private fun DataOutputStream.writeText(value: String) {
    val bytes = value.toByteArray(Charsets.UTF_8)
    writeInt(bytes.size)
    write(bytes)
}

private fun DataInputStream.readText(): String {
    val size = readInt()
    if (size !in 0..(64 shl 20)) throw IOException("Bad text size")
    return ByteArray(size).also(::readFully).toString(Charsets.UTF_8)
}
