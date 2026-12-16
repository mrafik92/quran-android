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

/** [value] to one decimal place in Arabic digits, with the Arabic decimal separator, such as ١٫٥. */
fun arabicDecimal(value: Double): String = arabicDigits(oneDecimal(value)).replace('.', '٫')

/**
 * [value], which is not negative, to one decimal place, as Java's `"%.1f".format(Locale.ROOT, value)` writes it:
 * the shortest decimal form of the double rounded half up, so 0.15 gives 0.2.
 */
internal fun oneDecimal(value: Double): String {
    val text = value.toString()
    val point = text.indexOf('.')
    val tenths = if (!value.isFinite() || value < 0 || point < 0 || 'E' in text) {
        kotlin.math.floor(value * 10 + 0.5).toLong()
    } else {
        val fraction = text.substring(point + 1)
        (text.substring(0, point) + fraction.first()).toLong() + if (fraction.length > 1 && fraction[1] >= '5') 1 else 0
    }
    return "${tenths / 10}.${tenths % 10}"
}
