package io.github.mrafik92.quran

import android.content.SharedPreferences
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
internal class ReaderHints(private val preferences: SharedPreferences) {
    var wordMeaningSeen by mutableStateOf(WordMeaning in saved())
        private set

    fun learnedWordMeaning() {
        if (wordMeaningSeen) return
        wordMeaningSeen = true
        preferences.edit().putStringSet(DismissedKey, saved() + WordMeaning).apply()
    }

    private fun saved() = preferences.getStringSet(DismissedKey, emptySet()).orEmpty()

    private companion object {
        // The key and value an earlier build saved its dismissed hints under.
        const val DismissedKey = "dismissedHints"
        const val WordMeaning = "WordMeaning"
    }
}

@Composable
internal fun rememberReaderHints(preferences: SharedPreferences): ReaderHints =
    remember(preferences) { ReaderHints(preferences) }
