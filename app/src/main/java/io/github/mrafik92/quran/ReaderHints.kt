package io.github.mrafik92.quran

import android.content.SharedPreferences
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** One-time introductions to reader gestures that have no visible control, in the order they are offered. */
internal enum class ReaderHint(@StringRes val message: Int) {
    Pinch(R.string.hint_pinch),
    WordMeaning(R.string.hint_word_meaning),
    SurahName(R.string.hint_surah_name),
    TajweedKey(R.string.hint_tajweed_key)
}

/**
 * The hint to show now, or null. Pinch comes as soon as large text is on. The others are offered one at a time:
 * after one is dismissed, the next waits until the reader has moved to another page ([rested]).
 */
internal fun nextReaderHint(
    dismissed: Set<ReaderHint>,
    largeText: Boolean,
    hasWords: Boolean,
    hasTajweed: Boolean,
    rested: Boolean
): ReaderHint? {
    if (largeText && ReaderHint.Pinch !in dismissed) return ReaderHint.Pinch
    if (!rested) return null
    return listOfNotNull(
        ReaderHint.WordMeaning.takeIf { hasWords },
        ReaderHint.SurahName,
        ReaderHint.TajweedKey.takeIf { hasTajweed }
    ).firstOrNull { it !in dismissed }
}

/** Gesture hints, toggle confirmations and the tajweed key for the mushaf reader. Dismissed hints are saved. */
@Stable
internal class ReaderNotices(private val preferences: SharedPreferences, private val scope: CoroutineScope) {
    val confirmations = SnackbarHostState()
    var showLegend by mutableStateOf(false)
    var dismissed by mutableStateOf(
        preferences.getStringSet(DismissedKey, emptySet()).orEmpty()
            .mapNotNull { name -> ReaderHint.entries.firstOrNull { it.name == name } }.toSet()
    )
        private set
    /** The page on which a hint was just dismissed. The next hint waits until the reader turns to another page. */
    var dismissedOnPage by mutableStateOf<Int?>(null)
        private set

    fun pageShown(page: Int) {
        if (dismissedOnPage != page) dismissedOnPage = null
    }

    /** Marks [hint] as seen, from its card or because the reader used the gesture it describes. */
    fun learned(hint: ReaderHint, page: Int? = null) {
        if (hint in dismissed) return
        if (page != null) dismissedOnPage = page
        dismissed = dismissed + hint
        preferences.edit().putStringSet(DismissedKey, dismissed.map { it.name }.toSet()).apply()
    }

    /** A short note on what a toggle changed. A newer note replaces one still showing. */
    fun confirm(message: String, action: String? = null, onAction: () -> Unit = {}) {
        confirmations.currentSnackbarData?.dismiss()
        scope.launch {
            val result = confirmations.showSnackbar(message, action, duration = SnackbarDuration.Short)
            if (result == SnackbarResult.ActionPerformed) onAction()
        }
    }

    private companion object {
        const val DismissedKey = "dismissedHints"
    }
}

@Composable
internal fun rememberReaderNotices(preferences: SharedPreferences): ReaderNotices {
    val scope = rememberCoroutineScope()
    return remember(preferences) { ReaderNotices(preferences, scope) }
}

/**
 * Drawn over the top of the page, just below its heading, so the surah name the hint points to and the page's last
 * line stay visible.
 */
@Composable
internal fun BoxScope.ReaderMessages(notices: ReaderNotices, page: Int, largeText: Boolean, hasTajweed: Boolean) {
    val context = LocalContext.current
    val hasWords = remember(context) { MadaniPage.hasPages(context.assets) }
    LaunchedEffect(page) { notices.pageShown(page) }
    val hint = nextReaderHint(notices.dismissed, largeText, hasWords, hasTajweed, rested = notices.dismissedOnPage == null)
    // The page heading is one line of 16sp text with 8dp above, 6dp below and 4dp around the surah name, plus the
    // name's enlarged touch target. The snackbar and the hint each keep a 12dp margin of their own.
    val headingHeight = with(LocalDensity.current) { 24.sp.toDp() } + 18.dp
    // A confirmation briefly covers the hint rather than pushing it down, so the hint stays put.
    Box(Modifier.align(Alignment.TopCenter).widthIn(max = 560.dp).fillMaxWidth().padding(top = headingHeight)) {
        AnimatedContent(hint, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "hint") { current ->
            if (current != null) HintCard(
                stringResource(current.message),
                onLegend = if (current == ReaderHint.TajweedKey) ({
                    notices.learned(current, page)
                    notices.showLegend = true
                }) else null,
                onDismiss = { notices.learned(current, page) }
            )
        }
        SnackbarHost(notices.confirmations)
    }
    if (notices.showLegend) TajweedLegendDialog { notices.showLegend = false }
}

@Composable
private fun HintCard(message: String, onLegend: (() -> Unit)?, onDismiss: () -> Unit) {
    Surface(
        Modifier.fillMaxWidth().padding(12.dp).semantics { liveRegion = LiveRegionMode.Polite },
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shadowElevation = 3.dp
    ) {
        Row(Modifier.padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(message, Modifier.weight(1f).padding(vertical = 14.dp), style = MaterialTheme.typography.bodyMedium)
            if (onLegend != null) {
                TextButton(onClick = onLegend) { Text(stringResource(R.string.tajweed_legend_short)) }
            }
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.hint_got_it)) }
        }
    }
}
