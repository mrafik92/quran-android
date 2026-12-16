package io.github.mrafik92.quran

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.withContext
import okio.FileSystem
import okio.IOException
import okio.Path
import okio.Path.Companion.toPath
import platform.Foundation.NSCachesDirectory
import platform.Foundation.NSDate
import platform.Foundation.NSFileManager
import platform.Foundation.NSFileModificationDate
import platform.Foundation.NSUserDomainMask

/** Ayat played online are kept up to this size, as on Android, and the least recently played go first. */
const val PlayedAudioLimit = 250_000_000L

/** A file in the played-audio cache: its size and when it was last played. */
internal data class CachedAudio(val path: Path, val bytes: Long, val lastPlayed: Long)

/**
 * The files to delete, least recently played first, to bring [entries] within [limit] bytes. Files in [keep], the
 * ayah being recited and the one queued after it, stay even when that leaves the cache over its limit.
 */
internal fun audioEvictions(entries: List<CachedAudio>, limit: Long, keep: Set<Path> = emptySet()): List<Path> {
    var total = entries.sumOf { it.bytes }
    if (total <= limit) return emptyList()
    val evicted = mutableListOf<Path>()
    for (entry in entries.sortedWith(compareBy({ it.lastPlayed }, { it.path.toString() }))) {
        if (total <= limit) break
        if (entry.path in keep) continue
        evicted += entry.path
        total -= entry.bytes
    }
    return evicted
}

/**
 * The ayat the iOS player has fetched from a reciter's host, kept for replay offline in [directory]. The player
 * fetches each ayah here and plays the file, so a recitation heard once plays again without a connection. Files
 * keep the hosts' `SSSAAA.mp3` names under the reciter's directory, as downloads do, and a file's modification time
 * is when it was last played. Only [trim] and [clear] delete files here; downloads live in the offline store.
 */
class PlayedAudioCache(
    val directory: Path = playedAudioDirectory(),
    val limit: Long = PlayedAudioLimit,
    private val files: FileSystem = SystemFiles,
    private val touch: (Path) -> Unit = ::touchFile,
    /** Downloads [url] to [target], continuing a partial file an interrupted fetch left. */
    private val download: suspend (url: String, target: Path, store: OfflineStore) -> Unit = { url, target, store ->
        fetchToFile(store, target, open = { offset, read -> openRange(url, offset, read = read) })
    },
    /** When [touch] last marked a file as played, in milliseconds. */
    private val lastPlayed: (Path) -> Long = { files.metadataOrNull(it)?.lastModifiedAtMillis ?: 0L }
) {
    /** For [fetchToFile], which keeps a fetch's partial file beside its target as downloads do. */
    private val partials = OfflineStore(directory, files)

    fun file(reciter: Reciter, key: VerseKey): Path =
        directory / reciter.directory / OfflineStore.audioName(key.surah, key.ayah)

    /** The cached file for the ayah, when the whole file is here. */
    fun cached(reciter: Reciter, key: VerseKey): Path? = file(reciter, key).takeIf { partials.isFile(it) }

    /** The ayah's file, fetched from the reciter's host first when it isn't here. Throws when the fetch fails. */
    suspend fun fetch(reciter: Reciter, key: VerseKey): Path = withContext(IoDispatcher) {
        val target = file(reciter, key)
        if (!partials.isFile(target)) download(reciter.url(key), target, partials)
        target
    }

    /** Whether [file] is one of this cache's, rather than a download. */
    fun contains(file: Path) = file.toString().startsWith("$directory/")

    /** Marks [file] as just played, so it is among the last to go. */
    fun played(file: Path) {
        if (contains(file)) runCatching { touch(file) }
    }

    /** Deletes the least recently played ayat until the cache fits its limit, sparing the files in [keep]. */
    fun trim(keep: Set<Path> = emptySet()) {
        val entries = audioFiles().mapNotNull { path ->
            val metadata = files.metadataOrNull(path) ?: return@mapNotNull null
            CachedAudio(path, metadata.size ?: 0L, lastPlayed(path))
        }
        audioEvictions(entries, limit, keep).forEach { files.delete(it, mustExist = false) }
    }

    /** The bytes the cache takes, partial fetches included. Blocks. */
    fun bytes(): Long = allFiles().sumOf { files.metadataOrNull(it)?.size ?: 0L }

    /** Deletes every cached ayah. Blocks. */
    fun clear() {
        try {
            files.deleteRecursively(directory, mustExist = false)
        } catch (_: IOException) {
            // A file the player has open stays until the next clear.
        }
    }

    private fun allFiles(): List<Path> {
        if (files.metadataOrNull(directory)?.isDirectory != true) return emptyList()
        return files.listRecursively(directory).filter { files.metadataOrNull(it)?.isRegularFile == true }.toList()
    }

    /** The complete ayah files. A partial file stays for the next fetch of its ayah to continue. */
    private fun audioFiles() = allFiles().filter { it.name.endsWith(".mp3") }
}

/**
 * `Library/Caches/offline/cache/audio`. iOS may empty Caches when the device runs short of space, which only costs
 * fetching those ayat again.
 */
@OptIn(ExperimentalForeignApi::class)
fun playedAudioDirectory(): Path {
    val caches = checkNotNull(
        NSFileManager.defaultManager.URLForDirectory(NSCachesDirectory, NSUserDomainMask, null, create = true, error = null)?.path
    ) { "No Caches directory" }
    return caches.toPath() / "offline" / "cache" / "audio"
}

/** Sets [file]'s modification time to now. */
@OptIn(ExperimentalForeignApi::class)
internal fun touchFile(file: Path) {
    NSFileManager.defaultManager.setAttributes(mapOf(NSFileModificationDate to NSDate()), ofItemAtPath = file.toString(), error = null)
}
