package io.github.mrafik92.quran

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

// Material error_outline (Apache 2.0).
private val ErrorIcon: ImageVector = ImageVector.Builder("Error", 24.dp, 24.dp, 24f, 24f)
    .addPath(
        addPathNodes(
            "M11,15h2v2h-2zM11,7h2v6h-2zM11.99,2C6.47,2 2,6.48 2,12s4.47,10 9.99,10C17.52,22 22,17.52 22,12S17.52,2 11.99,2z" +
                "M12,20c-4.42,0 -8,-3.58 -8,-8s3.58,-8 8,-8 8,3.58 8,8 -3.58,8 -8,8z"
        ),
        fill = SolidColor(Color.Black)
    )
    .build()

/**
 * A failed load: the message in the error color behind an error icon, with Retry as a separate outlined
 * button, so it never reads as the green attribution and source links around it.
 */
@Composable
internal fun LoadErrorRow(message: String, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ErrorMessage(message, Modifier.weight(1f))
        RetryButton(onRetry)
    }
}

/** The player bar while recitation has failed: the full message, Retry when the queue can be replayed, and Dismiss. */
@Composable
internal fun RowScope.AudioErrorControls(message: String, onRetry: (() -> Unit)?, onDismiss: () -> Unit) {
    ErrorMessage(message, Modifier.weight(1f).padding(start = 16.dp), maxLines = 2)
    if (onRetry != null) RetryButton(onRetry, Modifier.padding(start = 8.dp))
    IconButton(onClick = onDismiss) {
        Icon(PlayerIcons.Close, contentDescription = stringResource(Res.string.dismiss), tint = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun ErrorMessage(message: String, modifier: Modifier = Modifier, maxLines: Int = Int.MAX_VALUE) {
    val color = MaterialTheme.colorScheme.error
    Row(
        modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(ErrorIcon, contentDescription = null, tint = color, modifier = Modifier.size(20.dp))
        Text(
            message,
            color = color,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun RetryButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val color = MaterialTheme.colorScheme.error
    OutlinedButton(
        onClick = onClick,
        modifier = modifier,
        colors = ButtonDefaults.outlinedButtonColors(contentColor = color),
        border = BorderStroke(1.dp, color),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
    ) {
        Text(stringResource(Res.string.retry))
    }
}
