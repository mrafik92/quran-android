package io.github.mrafik92.quran

/** One word of an ayah, by its place among the ayah's words, counted from 1. */
data class WordRef(val key: VerseKey, val position: Int) {
    override fun toString() = "$key:$position"

    companion object {
        fun parse(value: String): WordRef? {
            val split = value.lastIndexOf(':')
            if (split < 0) return null
            val key = VerseKey.parse(value.substring(0, split)) ?: return null
            return WordRef(key, value.substring(split + 1).toIntOrNull() ?: return null)
        }
    }
}

/** The first word of [order] that is still hidden, which a tap reveals next. */
fun nextHiddenWord(order: List<WordRef>, revealed: Set<WordRef>): WordRef? = order.firstOrNull { it !in revealed }

/** The hidden words of the ayah that [nextHiddenWord] belongs to, as far as [order] has them. */
fun restOfAyah(order: List<WordRef>, revealed: Set<WordRef>): List<WordRef> {
    val next = nextHiddenWord(order, revealed) ?: return emptyList()
    return order.filter { it.key == next.key && it !in revealed }
}
