package io.github.mrafik92.quran

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource

internal fun arabicNumber(number: Int) = arabicDigits(number.toString())

internal fun arabicDigits(text: String): String = buildString(text.length) {
    text.forEach { character ->
        append(character.digitToIntOrNull()?.let { '٠' + it } ?: character)
    }
}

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
