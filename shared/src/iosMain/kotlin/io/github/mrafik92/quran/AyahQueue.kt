package io.github.mrafik92.quran

/**
 * The ayat the iOS player recites, one surah's, and the one being recited. It moves the way Media3's queue moves on
 * Android with the same calls: a repeat range wraps at both ends, and stepping back from the first ayah of a queue
 * that doesn't repeat adds the ayah before it.
 */
internal data class AyahQueue(
    val reciter: Reciter,
    val surah: Surah,
    val ayat: List<Int>,
    val index: Int,
    val repeat: Boolean
) {
    init {
        require(ayat.isNotEmpty() && index in ayat.indices) { "No ayah $index in $ayat" }
    }

    val current get() = VerseKey(surah.number, ayat[index])

    /** The ayat of the queue, within its surah. */
    val range get() = ayat.first()..ayat.last()

    /** Where the queue goes when the ayah ends or Next is pressed: on, back to the start of a repeat, or nowhere. */
    val nextIndex: Int?
        get() = when {
            index + 1 < ayat.size -> index + 1
            repeat -> 0
            else -> null
        }

    private val previousIndex: Int?
        get() = when {
            index > 0 -> index - 1
            repeat -> ayat.lastIndex
            else -> null
        }

    val hasNext get() = nextIndex != null

    /** As Android reports it: an earlier ayah in the queue, or one before the queue's start that can be added. */
    val hasPrevious get() = previousIndex != null || ayat[index] > 1

    fun next(): AyahQueue? = nextIndex?.let { copy(index = it) }

    fun previous(): AyahQueue? {
        previousIndex?.let { return copy(index = it) }
        val ayah = ayat[index]
        if (ayah <= 1) return null
        return copy(ayat = listOf(ayah - 1) + ayat, index = 0)
    }

    /** The key of the ayah at [position] in the queue. */
    fun key(position: Int) = VerseKey(surah.number, ayat[position])

    companion object {
        fun of(reciter: Reciter, surah: Surah, range: IntRange, repeat: Boolean): AyahQueue? {
            val ayat = range.filter { it in 1..surah.count }
            if (ayat.isEmpty()) return null
            return AyahQueue(reciter, surah, ayat, 0, repeat)
        }
    }
}
