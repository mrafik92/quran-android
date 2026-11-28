package io.github.mrafik92.quran

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource

internal fun arabicNumber(number: Int) = arabicDigits(number.toString())

/**
 * Separates attributes in Arabic detail lines. A middle dot next to Arabic-Indic digits reads as the
 * Arabic zero (٠), so lists use the Arabic comma. Format strings in strings.xml use the same separator.
 */
internal const val ArabicSeparator = "، "

/** Joins the non-null [parts] of a detail line with [ArabicSeparator]. */
internal fun arabicList(vararg parts: String?): String = parts.filterNotNull().joinToString(ArabicSeparator)

/** An ayah range such as ٢٨٤–٢٨٥, or a single number when the range is one ayah. */
internal fun ayahRangeLabel(first: Int, last: Int) =
    if (first == last) arabicNumber(first) else arabicNumber(first) + "–" + arabicNumber(last)

internal fun arabicDigits(text: String): String = buildString(text.length) {
    text.forEach { character ->
        append(character.digitToIntOrNull()?.let { '٠' + it } ?: character)
    }
}

/** Keeps the Western (0–9), Arabic-Indic (٠–٩) and Eastern Arabic-Indic (۰–۹) digits in [text] as Western digits. */
internal fun westernDigits(text: String): String = buildString(text.length) {
    text.forEach { character ->
        when (character) {
            in '0'..'9' -> append(character)
            in '٠'..'٩' -> append('0' + (character - '٠'))
            in '۰'..'۹' -> append('0' + (character - '۰'))
        }
    }
}

/** Reads a typed page number in any of the accepted digit sets, or null when it isn't a page from 1 to [pageCount]. */
internal fun pageNumberOrNull(text: String, pageCount: Int): Int? =
    westernDigits(text).takeIf { it.length == text.trim().length }?.toIntOrNull()?.takeIf { it in 1..pageCount }

/** Names the hizb division that starts at [key], as printed in the Madani mushaf margin. */
@Composable
internal fun Quran.quarterLabel(key: VerseKey): String? {
    val index = quarterIndex(key) ?: return null
    val label = when (index % 4) {
        0 -> R.string.hizb
        1 -> R.string.hizb_quarter
        2 -> R.string.hizb_half
        else -> R.string.hizb_three_quarters
    }
    return stringResource(label, arabicNumber(index / 4 + 1))
}

/** [quarterLabel] written with a fraction, such as "١/٢ الحزب ٣٠", for the page marker. Speech keeps the words. */
@Composable
internal fun Quran.quarterShortLabel(key: VerseKey): String? {
    val index = quarterIndex(key) ?: return null
    val label = when (index % 4) {
        0 -> R.string.hizb
        1 -> R.string.hizb_quarter_short
        2 -> R.string.hizb_half_short
        else -> R.string.hizb_three_quarters_short
    }
    return stringResource(label, arabicNumber(index / 4 + 1))
}
