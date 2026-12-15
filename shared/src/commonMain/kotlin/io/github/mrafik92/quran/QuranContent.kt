package io.github.mrafik92.quran

data class VerseKey(val surah: Int, val ayah: Int) {
    override fun toString() = "$surah:$ayah"

    val hasStandaloneBasmala get() = ayah == 1 && surah != 1 && surah != 9

    companion object {
        fun parse(value: String): VerseKey? {
            val (surah, ayah) = value.split(':').takeIf { it.size == 2 } ?: return null
            return VerseKey(surah.toIntOrNull() ?: return null, ayah.toIntOrNull() ?: return null)
        }
    }
}

private val TanzilBasmalaPrefix = Regex("^بّ?ِسْمِ ٱللَّهِ ٱلرَّحْمَـٰنِ ٱلرَّحِيمِ ")

data class Verse(val key: VerseKey, val text: String) {
    companion object {
        fun fromTanzilLine(line: String): Verse {
            val (surah, ayah, sourceText) = line.split('|', limit = 3)
            val key = VerseKey(surah.toInt(), ayah.toInt())
            // Tanzil prepends the opening basmala to ayah 1, with a shadda on the first letter in two surahs.
            val text = if (key.hasStandaloneBasmala) sourceText.replaceFirst(TanzilBasmalaPrefix, "") else sourceText
            return Verse(key, text)
        }
    }
}
/** [name] is the display transliteration; [tanzilName] keeps Tanzil's `tname` spelling for search. */
data class Surah(
    val number: Int,
    val name: String,
    val arabic: String,
    val count: Int,
    val revelation: String = "",
    val tanzilName: String = name
)

data class Quran(
    val surahs: List<Surah>,
    val juzStarts: List<VerseKey>,
    val verses: Map<Int, List<Verse>>,
    val pages: List<List<Verse>>,
    val shadedPassages: Set<VerseKey>?,
    val hasTajweed: Boolean,
    /** The 240 hizb quarter starts, in order. Index 0 is 1:1. */
    val quarters: List<VerseKey>
) {
    private val quarterNumbers = quarters.withIndex().associate { (index, key) -> key to index }

    fun quarterIndex(key: VerseKey) = quarterNumbers[key]?.takeIf { it > 0 }

    private val pageNumbers = buildMap {
        pages.forEachIndexed { index, page -> page.forEach { put(it.key, index) } }
    }

    fun pageIndex(key: VerseKey) = pageNumbers.getValue(key)

    companion object {
        /**
         * Puts the Quran together from the divisions in Tanzil's quran-data.xml and the lines of its Uthmani text.
         * [madaniPageStarts] are the local Madani layout's page starts, which replace Tanzil's when present.
         */
        fun assemble(
            chapters: List<Surah>,
            juzStarts: List<VerseKey>,
            pageStarts: List<VerseKey>,
            quarters: List<VerseKey>,
            tanzilLines: Sequence<String>,
            madaniPageStarts: List<VerseKey>?,
            shadedPassages: Set<VerseKey>?,
            hasTajweed: Boolean
        ): Quran {
            val verses = tanzilLines.filter { it.firstOrNull()?.isDigit() == true }
                .map(Verse::fromTanzilLine)
                .groupBy { it.key.surah }
            check(chapters.size == 114 && juzStarts.size == 30 && quarters.size == 240)
            check(chapters.all { surah ->
                verses[surah.number]?.map { it.key.ayah } == (1..surah.count).toList()
            })
            val orderedVerses = chapters.flatMap { verses.getValue(it.number) }
            val offsets = orderedVerses.mapIndexed { index, verse -> verse.key to index }.toMap()
            val activePageStarts = madaniPageStarts ?: pageStarts
            val boundaries = activePageStarts.map(offsets::getValue) + orderedVerses.size
            check(activePageStarts.size == 604 && boundaries.first() == 0)
            val pages = boundaries.zipWithNext { start, end ->
                check(end > start)
                orderedVerses.subList(start, end)
            }
            return Quran(chapters, juzStarts, verses, pages, shadedPassages, hasTajweed, quarters)
        }

        /** Reads page starts written one `surah:ayah` to a line, as in madani-local/page-starts.txt. */
        fun pageStarts(lines: Sequence<String>): List<VerseKey> = lines.map { line ->
            val (surah, ayah) = line.split(':')
            VerseKey(surah.toInt(), ayah.toInt())
        }.toList()
    }
}

/** Where an edition's text comes from. */
enum class EditionProvider(
    /**
     * How long a saved copy of this provider's text is used before it is read again online, or null when it
     * never needs to be. Quran Foundation's developer terms cap stored API content at one week.
     */
    val refreshAfter: Long? = null
) {
    QuranEnc,
    QuranCom(refreshAfter = 7 * 24 * 60 * 60 * 1000L)
}

data class StudyNote(val text: String, val footnotes: String)

/**
 * Builds notes from Quran.com's HTML tafsir rows. Quran.com gives a commentary that covers several ayat with the
 * first of them and an empty text for the rest, so an empty row repeats the note above it, the way QuranEnc does.
 */
fun quranComNotes(rows: List<Pair<Int, String>>): Map<Int, StudyNote> {
    // Filled in ayah order, so the map iterates in ayah order.
    val notes = mutableMapOf<Int, StudyNote>()
    rows.sortedBy { it.first }.forEach { (ayah, html) ->
        val text = htmlParagraphs(html)
        val note = if (text.isNotBlank()) StudyNote(text, "") else notes[ayah - 1]
        if (note != null) notes[ayah] = note
    }
    return notes
}

/**
 * Maps each ayah whose note covers more than one ayah to that range. QuranEnc repeats a commentary written for
 * several ayat on each of them, word for word. Identical notes further apart, such as for the refrain in Ar-Rahman,
 * explain repeated ayat one at a time, so only consecutive ayat are joined.
 */
fun sharedNoteRanges(notes: Map<Int, StudyNote>): Map<Int, IntRange> {
    val ranges = mutableMapOf<Int, IntRange>()
    val last = notes.keys.maxOrNull() ?: return ranges
    var first = 0
    for (ayah in 1..last + 1) {
        val note = notes[ayah]
        if (ayah > 1 && note != null && note.text.isNotBlank() && note == notes[ayah - 1]) continue
        if (first != 0 && ayah - 1 > first) (first..<ayah).forEach { ranges[it] = first..<ayah }
        first = ayah
    }
    return ranges
}

private val ParagraphBreak = Regex("""\s*(</p>|</h\d>|<br\s*/?>)\s*""", RegexOption.IGNORE_CASE)
private val HtmlTag = Regex("<[^>]+>")
private val HtmlEntity = Regex("&(#\\d+|#x[0-9a-fA-F]+|amp|lt|gt|quot|apos|nbsp);")
private val SpaceRun = Regex("[ \t]+")

/** The plain text of a tafsir's HTML, with a blank line between paragraphs. */
fun htmlParagraphs(html: String): String =
    html.replace(ParagraphBreak, "\n")
        .replace(HtmlTag, "")
        .replace(HtmlEntity) { match ->
            when (val entity = match.groupValues[1]) {
                "amp" -> "&"
                "lt" -> "<"
                "gt" -> ">"
                "quot" -> "\""
                "apos" -> "'"
                "nbsp" -> " "
                else -> {
                    val code = if (entity.startsWith("#x")) entity.drop(2).toInt(16) else entity.drop(1).toInt()
                    codePointText(code)
                }
            }
        }
        .lines()
        .map { it.replace(SpaceRun, " ").trim() }
        .filter { it.isNotEmpty() }
        .joinToString("\n\n")

/** The UTF-16 text of one Unicode code point. */
private fun codePointText(code: Int): String {
    require(code in 0..0x10FFFF) { "Not a code point: $code" }
    if (code < 0x10000) return Char(code).toString()
    val offset = code - 0x10000
    return charArrayOf(Char(0xD800 + (offset shr 10)), Char(0xDC00 + (offset and 0x3FF))).concatToString()
}
