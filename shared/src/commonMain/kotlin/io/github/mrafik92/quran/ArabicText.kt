package io.github.mrafik92.quran

fun arabicNumber(number: Int) = arabicDigits(number.toString())

/**
 * Separates attributes in Arabic detail lines. A middle dot next to Arabic-Indic digits reads as the
 * Arabic zero (٠), so lists use the Arabic comma. Format strings in strings.xml use the same separator.
 */
const val ArabicSeparator = "، "

/** Joins the non-null [parts] of a detail line with [ArabicSeparator]. */
fun arabicList(vararg parts: String?): String = parts.filterNotNull().joinToString(ArabicSeparator)

/** An ayah range such as ٢٨٤–٢٨٥, or a single number when the range is one ayah. */
fun ayahRangeLabel(first: Int, last: Int) =
    if (first == last) arabicNumber(first) else arabicNumber(first) + "–" + arabicNumber(last)

fun arabicDigits(text: String): String = buildString(text.length) {
    text.forEach { character ->
        append(character.digitToIntOrNull()?.let { '٠' + it } ?: character)
    }
}

/** Keeps the Western (0–9), Arabic-Indic (٠–٩) and Eastern Arabic-Indic (۰–۹) digits in [text] as Western digits. */
fun westernDigits(text: String): String = buildString(text.length) {
    text.forEach { character ->
        when (character) {
            in '0'..'9' -> append(character)
            in '٠'..'٩' -> append('0' + (character - '٠'))
            in '۰'..'۹' -> append('0' + (character - '۰'))
        }
    }
}

/** Reads a typed page number in any of the accepted digit sets, or null when it isn't a page from 1 to [pageCount]. */
fun pageNumberOrNull(text: String, pageCount: Int): Int? =
    westernDigits(text).takeIf { it.length == text.trim().length }?.toIntOrNull()?.takeIf { it in 1..pageCount }
