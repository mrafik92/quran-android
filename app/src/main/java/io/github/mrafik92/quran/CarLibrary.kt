package io.github.mrafik92.quran

import android.content.Context
import android.content.SharedPreferences
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.session.MediaConstants

/**
 * A place in the browse tree Android Auto shows: surah, then ayah, then reciter. Its media ID is what the car sends
 * back when the driver opens or plays it, so [id] and [parse] must stay inverses.
 */
sealed interface CarNode {
    val id: String

    data object Root : CarNode {
        override val id = "root"
    }

    /** Plays the last position with the last reciter. */
    data object Continue : CarNode {
        override val id = "continue"
    }

    data class SurahNode(val surah: Int) : CarNode {
        override val id get() = "surah/$surah"
    }

    data class AyahNode(val key: VerseKey) : CarNode {
        override val id get() = "ayah/${key.surah}/${key.ayah}"
    }

    data class Play(val key: VerseKey, val reciter: Reciter) : CarNode {
        override val id get() = "play/${key.surah}/${key.ayah}/${reciter.name}"
    }

    companion object {
        fun parse(id: String): CarNode? {
            val parts = id.split('/')
            fun number(index: Int) = parts.getOrNull(index)?.toIntOrNull()
            return when (parts[0]) {
                Root.id -> Root.takeIf { parts.size == 1 }
                Continue.id -> Continue.takeIf { parts.size == 1 }
                "surah" -> number(1)?.takeIf { parts.size == 2 }?.let(::SurahNode)
                "ayah" -> if (parts.size == 3) AyahNode(VerseKey(number(1) ?: return null, number(2) ?: return null)) else null
                "play" -> if (parts.size == 4) {
                    val reciter = Reciter.entries.firstOrNull { it.name == parts[3] } ?: return null
                    Play(VerseKey(number(1) ?: return null, number(2) ?: return null), reciter)
                } else null
                else -> null
            }
        }

        /** Surah numbers starting at [last] and wrapping round, so the list opens where the driver left off. */
        fun surahOrder(last: Int, total: Int = 114): List<Int> = (last..total) + (1 until last)

        /** Ayah numbers starting at [start] and wrapping round to the ayat before it. */
        fun ayahOrder(count: Int, start: Int): List<Int> = (start..count) + (1 until start)

        /** The last reciter first, then the others in the app's order. */
        fun reciterOrder(last: Reciter): List<Reciter> = listOf(last) + Reciter.entries.filter { it != last }

        /**
         * The surah a voice request names, such as "سورة الكهف", "surat al kahf" or "surah 18". A name must be a
         * whole Arabic word sequence in the request, and the longest name wins, so "ق" doesn't match "الفلق".
         */
        fun voiceSurah(query: String, surahs: List<Surah>): Surah? {
            Regex("\\d+").find(query)?.value?.toIntOrNull()?.let { return surahs.getOrNull(it - 1) }
            val arabic = " ${normalizeArabic(query)} "
            val latin = latinKey(query).replaceFirst(Regex("^sura[ht]?"), "")
            return surahs.mapNotNull { surah ->
                val english = listOf(latinKey(surah.name), latinKey(surah.tanzilName)).flatMap { listOf(it, it.removePrefix("al")) }
                val names = listOf(normalizeArabic(surah.arabic)).filter { " $it " in arabic } +
                    english.filter { latin.isNotEmpty() && it.length > 1 && it in latin }
                names.maxOfOrNull { it.length }?.let { surah to it }
            }.maxByOrNull { it.second }?.first
        }
    }
}

/**
 * The reading position and reciter the app already keeps in its `reader` preferences. Recitation in the car moves
 * the position, so Continue reading on the phone opens where the drive ended, and the car opens where reading did.
 */
class LastPosition(private val preferences: SharedPreferences) {
    fun ayah(surahs: List<Surah>): VerseKey {
        val surah = surahs.getOrNull(preferences.getInt("surah", 0) - 1) ?: return VerseKey(1, 1)
        val ayah = preferences.getInt("ayah", 1).takeIf { it in 1..surah.count } ?: 1
        return VerseKey(surah.number, ayah)
    }

    fun reciter(): Reciter =
        Reciter.entries.firstOrNull { it.name == preferences.getString("reciter", null) } ?: Reciter.ALAFASY

    fun saveReciter(reciter: Reciter) {
        preferences.edit().putString("reciter", reciter.name).apply()
    }

    /** Saved as the reader saves an ayah it follows, highlighted when the reader next opens. */
    fun saveAyah(key: VerseKey) {
        preferences.edit()
            .putInt("surah", key.surah)
            .putInt("ayah", key.ayah)
            .putBoolean("highlightReadingPosition", true)
            .apply()
    }

    companion object {
        fun of(context: Context) = LastPosition(context.getSharedPreferences("reader", Context.MODE_PRIVATE))
    }
}

/** Builds the car's browse items and its play queues from the surah list. */
@androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])
class CarLibrary(private val context: Context, private val surahs: List<Surah>, private val last: LastPosition) {
    /** Lists show as rows rather than a grid of artwork, which the app doesn't have. */
    val rootExtras = Bundle().apply {
        putInt(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_BROWSABLE, MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM)
        putInt(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_PLAYABLE, MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM)
    }

    fun root(): MediaItem = item(CarNode.Root, context.getString(R.string.app_name), browsable = true)

    /** Null for an ID the car didn't get from this library, or one pointing outside the Quran. */
    fun item(id: String): MediaItem? = when (val node = CarNode.parse(id)?.takeIf(::valid)) {
        null -> null
        CarNode.Root -> root()
        CarNode.Continue -> continueItem()
        is CarNode.SurahNode -> surahItem(surahs[node.surah - 1])
        is CarNode.AyahNode -> ayahItem(node.key)
        is CarNode.Play -> playItem(node)
    }

    fun children(id: String): List<MediaItem>? = when (val node = CarNode.parse(id)?.takeIf(::valid)) {
        CarNode.Root -> {
            val position = last.ayah(surahs)
            listOf(continueItem()) + CarNode.surahOrder(position.surah, surahs.size).map { surahItem(surahs[it - 1]) }
        }
        is CarNode.SurahNode -> {
            val surah = surahs[node.surah - 1]
            val position = last.ayah(surahs)
            val start = if (position.surah == surah.number) position.ayah else 1
            CarNode.ayahOrder(surah.count, start).map { ayahItem(VerseKey(surah.number, it)) }
        }
        is CarNode.AyahNode -> CarNode.reciterOrder(last.reciter()).map { playItem(CarNode.Play(node.key, it)) }
        else -> null
    }

    /**
     * The whole surah with [CarNode.Play.reciter], starting at the chosen ayah, so the car's previous button reaches
     * the ayat before it. Null when [item] isn't something the car can play from this library.
     */
    fun queue(item: MediaItem): Pair<List<MediaItem>, Int>? {
        item.requestMetadata.searchQuery?.let { return resumeQueue(voicePlay(it)) }
        val play = when (val node = CarNode.parse(item.mediaId)?.takeIf(::valid)) {
            CarNode.Continue -> CarNode.Play(last.ayah(surahs), last.reciter())
            is CarNode.Play -> node.also { last.saveReciter(it.reciter) }
            else -> return null
        }
        return resumeQueue(play)
    }

    /** The last position with the last reciter, for the car's play button when nothing is queued. */
    fun resume(): Pair<List<MediaItem>, Int> = resumeQueue(CarNode.Play(last.ayah(surahs), last.reciter()))

    /**
     * A named surah plays from the last position when it is the last surah, otherwise from its first ayah. A request
     * that names no surah, such as "play Quran", resumes the last position.
     */
    private fun voicePlay(query: String): CarNode.Play {
        val position = last.ayah(surahs)
        val surah = CarNode.voiceSurah(query, surahs)
        val key = if (surah == null || surah.number == position.surah) position else VerseKey(surah.number, 1)
        return CarNode.Play(key, last.reciter())
    }

    private fun resumeQueue(play: CarNode.Play): Pair<List<MediaItem>, Int> {
        val surah = surahs[play.key.surah - 1]
        val items = (1..surah.count).map { play.reciter.item(context, surah, VerseKey(surah.number, it)) }
        return items to play.key.ayah - 1
    }

    private fun valid(node: CarNode): Boolean = when (node) {
        CarNode.Root, CarNode.Continue -> true
        is CarNode.SurahNode -> node.surah in 1..surahs.size
        is CarNode.AyahNode -> validKey(node.key)
        is CarNode.Play -> validKey(node.key)
    }

    private fun validKey(key: VerseKey) = surahs.getOrNull(key.surah - 1)?.let { key.ayah in 1..it.count } == true

    private fun continueItem(): MediaItem {
        val key = last.ayah(surahs)
        return item(
            CarNode.Continue,
            context.getString(R.string.car_continue),
            subtitle = context.getString(
                R.string.car_continue_detail,
                context.getString(R.string.surah_ayah, surahs[key.surah - 1].arabic, arabicNumber(key.ayah)),
                context.getString(last.reciter().label)
            ),
            playable = true
        )
    }

    private fun surahItem(surah: Surah) = item(
        CarNode.SurahNode(surah.number),
        surah.arabic,
        subtitle = context.getString(R.string.ayah_count, arabicNumber(surah.count)),
        browsable = true
    )

    private fun ayahItem(key: VerseKey) = item(
        CarNode.AyahNode(key),
        context.getString(R.string.ayah_number, arabicNumber(key.ayah)),
        subtitle = surahs[key.surah - 1].arabic,
        browsable = true
    )

    private fun playItem(play: CarNode.Play) = item(
        play,
        context.getString(play.reciter.label),
        subtitle = context.getString(R.string.surah_ayah, surahs[play.key.surah - 1].arabic, arabicNumber(play.key.ayah)),
        playable = true
    )

    private fun item(
        node: CarNode,
        title: String,
        subtitle: String? = null,
        browsable: Boolean = false,
        playable: Boolean = false
    ): MediaItem = MediaItem.Builder()
        .setMediaId(node.id)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(title)
                .setSubtitle(subtitle)
                .setIsBrowsable(browsable)
                .setIsPlayable(playable)
                .setMediaType(if (browsable) MediaMetadata.MEDIA_TYPE_FOLDER_MIXED else MediaMetadata.MEDIA_TYPE_MUSIC)
                .build()
        )
        .build()
}
