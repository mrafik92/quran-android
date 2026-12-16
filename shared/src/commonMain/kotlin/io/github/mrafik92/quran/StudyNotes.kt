package io.github.mrafik92.quran

import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext

sealed interface Notes {
    data object Loading : Notes
    data object Unavailable : Notes
    data class Ready(val values: Map<Int, StudyNote>) : Notes
}

/**
 * Recently read surahs' notes. The study view, the ayah sheet and the dialogs read the same surah, and a long
 * tafseer such as Ibn Kathir runs to megabytes for a long surah, so it is not read again for each of them. Behind
 * it, [OfflineStore] reads a downloaded or earlier-saved surah from the device, and saves one read online.
 */
private object NotesCache {
    private val values = RecentCache<Pair<Edition, Int>, Map<Int, StudyNote>>(6)

    suspend fun read(store: OfflineStore, edition: Edition, surah: Surah): Map<Int, StudyNote> {
        val key = edition to surah.number
        values[key]?.let { return it }
        return store.readNotes(edition.key, surah.number, edition.provider.refreshAfter) { edition.read(surah) }
            .also { values.put(key, it) }
    }
}

@Composable
fun notesFor(edition: Edition, surah: Surah, retry: Int): Notes {
    val downloads = LocalQuranPlatform.current.downloads
    return key(edition, surah, retry) {
        produceState<Notes>(Notes.Loading) {
            value = try {
                Notes.Ready(withContext(IoDispatcher) { NotesCache.read(downloads.store, edition, surah) })
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                Notes.Unavailable
            }
        }.value
    }
}
