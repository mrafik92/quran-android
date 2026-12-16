package io.github.mrafik92.quran

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * The download queue on iOS, the counterpart of Android's `DownloadQueue`: the Downloads screen changes it and
 * [IosDownloads] works through it. The queue and the paused flag are saved in the same `downloads` preferences,
 * under the same item ids, so downloads interrupted by the app being closed continue when it opens again.
 */
internal class IosDownloadQueue(preferences: Preferences) {
    private val saved = SavedDownloadQueue(preferences)
    private val mutable = MutableStateFlow(
        DownloadsState(queue = saved.ids.mapNotNull(DownloadItem::parse).distinct(), paused = saved.paused)
    )
    val state: StateFlow<DownloadsState> = mutable.asStateFlow()

    fun download(items: List<DownloadItem>) = change { state ->
        state.copy(queue = (state.queue + items).distinct(), paused = false, failures = state.failures - items.toSet())
    }

    fun cancel(item: DownloadItem) =
        change { it.copy(queue = it.queue - item, paused = it.paused && it.queue.size > 1, changes = it.changes + 1) }

    fun cancelAll() = change { it.copy(queue = emptyList(), paused = false, changes = it.changes + 1) }

    fun pause() = change { it.copy(paused = it.queue.isNotEmpty()) }

    fun resume() = change { it.copy(paused = false) }

    fun filesChanged() = mutable.update { it.copy(changes = it.changes + 1) }

    fun started(item: DownloadItem) = mutable.update { it.copy(active = item, progress = null) }

    fun progressed(item: DownloadItem, progress: DownloadProgress) =
        mutable.update { if (it.active == item) it.copy(progress = progress) else it }

    fun waiting(value: Boolean) = mutable.update { it.copy(waitingForNetwork = value) }

    fun stopped(item: DownloadItem) =
        mutable.update { if (it.active == item) it.copy(active = null, progress = null, waitingForNetwork = false) else it }

    fun finished(item: DownloadItem) = change { it.copy(queue = it.queue - item, changes = it.changes + 1) }

    fun failed(item: DownloadItem, noSpace: Boolean) = change {
        it.copy(queue = it.queue - item, failures = it.failures + (item to noSpace), changes = it.changes + 1)
    }

    /** Whether [item] is still wanted: in the queue, paused or not. */
    fun wants(item: DownloadItem) = item in mutable.value.queue

    private fun change(transform: (DownloadsState) -> DownloadsState) {
        mutable.update(transform)
        val current = mutable.value
        saved.save(current.queue.map { it.id }, current.paused)
    }
}
