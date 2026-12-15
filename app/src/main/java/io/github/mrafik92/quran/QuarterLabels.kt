package io.github.mrafik92.quran

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource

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
