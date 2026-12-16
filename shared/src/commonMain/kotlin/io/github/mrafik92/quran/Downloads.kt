package io.github.mrafik92.quran

/** Something the Downloads screen can keep on the device. */
sealed interface DownloadItem {
    val id: String

    data class Recitation(val reciter: Reciter) : DownloadItem {
        override val id get() = "reciter:${reciter.name}"
    }

    data class Text(val edition: Edition) : DownloadItem {
        override val id get() = "edition:${edition.name}"
    }

    companion object {
        /** The item saved as [id], or null for one this build no longer offers, such as a removed reciter. */
        fun parse(id: String): DownloadItem? {
            val (kind, name) = id.split(':', limit = 2).takeIf { it.size == 2 } ?: return null
            return when (kind) {
                "reciter" -> Reciter.entries.firstOrNull { it.name == name }?.let(::Recitation)
                "edition" -> Edition.entries.firstOrNull { it.name == name }?.let(::Text)
                else -> null
            }
        }
    }
}

fun DownloadItem.usage(store: OfflineStore, surahs: List<Surah>): OfflineUsage = when (this) {
    is DownloadItem.Recitation -> store.audioUsage(reciter.directory, surahs.sumOf { it.count })
    is DownloadItem.Text -> store.textUsage(edition.key, surahs.size)
}

fun DownloadItem.delete(store: OfflineStore) = when (this) {
    is DownloadItem.Recitation -> store.deleteAudio(reciter.directory)
    is DownloadItem.Text -> store.deleteText(edition.key)
}

/**
 * Sizes measured from the providers, for the Downloads screen before anything is downloaded: EveryAyah's file
 * listing for each reciter's 6,236 ayat, which Quran Foundation's mirror matches, and the stored notes of every surah for each edition. An item missing here
 * shows no estimate until it is on the device.
 */
object DownloadEstimates {
    private val recitations = mapOf(
        "Alafasy_128kbps" to 1_706_672_026L,
        "Husary_128kbps" to 2_471_643_510L,
        "Abdul_Basit_Murattal_192kbps" to 2_679_668_090L,
        "Minshawy_Murattal_128kbps" to 1_656_713_666L,
        "MaherAlMuaiqly128kbps" to 1_204_312_492L,
        "Yasser_Ad-Dussary_128kbps" to 1_495_802_496L,
        "Ahmed_ibn_Ali_al-Ajamy_128kbps_ketaballah.net" to 1_551_292_971L,
        "Nasser_Alqatami_128kbps" to 1_175_429_446L
    )
    private val editions = mapOf(
        "english_rwwad" to 1_161_024L,
        "english_saheeh" to 1_106_434L,
        "arabic_moyassar" to 2_585_293L,
        "arabic_mokhtasar" to 1_979_067L,
        "arabic_yaseer" to 2_987_630L,
        "arabic_nafahat" to 3_459_811L,
        "ar-tafsir-ibn-kathir" to 15_281_957L
    )

    fun of(item: DownloadItem): Long? = when (item) {
        is DownloadItem.Recitation -> recitations[item.reciter.directory]
        is DownloadItem.Text -> editions[item.edition.key]
    }
}

data class DownloadProgress(val done: Int, val total: Int, val bytes: Long) {
    val fraction get() = if (total == 0) 0f else done.toFloat() / total
}

data class DownloadsState(
    /** Waiting downloads in order. The first one runs unless [paused]. */
    val queue: List<DownloadItem> = emptyList(),
    val paused: Boolean = false,
    /** The item the download service is working on, until its work has fully stopped. */
    val active: DownloadItem? = null,
    val progress: DownloadProgress? = null,
    val waitingForNetwork: Boolean = false,
    /** Items whose last download failed, and whether it failed for lack of space. */
    val failures: Map<DownloadItem, Boolean> = emptyMap(),
    /** Bumped whenever files on the device change, so the Downloads screen measures them again. */
    val changes: Int = 0
)
