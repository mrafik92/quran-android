package io.github.mrafik92.quran

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue

/**
 * The one-time introduction to long-pressing a word, the reader's only gesture without a visible control. It is
 * shown in the reader's idle footer, never over the page, until it is dismissed or the gesture is used.
 */
@Stable
internal class ReaderHints(private val settings: ReaderSettings) {
    var wordMeaningSeen by mutableStateOf(WordMeaning in settings.dismissedHints)
        private set

    fun learnedWordMeaning() {
        if (wordMeaningSeen) return
        wordMeaningSeen = true
        settings.dismissedHints = settings.dismissedHints + WordMeaning
    }

    private companion object {
        // The value an earlier build saved under its dismissed hints.
        const val WordMeaning = "WordMeaning"
    }
}

@Composable
internal fun rememberReaderHints(settings: ReaderSettings): ReaderHints =
    remember(settings) { ReaderHints(settings) }
