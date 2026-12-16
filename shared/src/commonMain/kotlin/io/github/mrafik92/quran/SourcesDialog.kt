package io.github.mrafik92.quran

import org.jetbrains.compose.resources.StringResource
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.platform.LocalUriHandler
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp

/** Content credits, grouped by kind. Every entry but the Tanzil notice opens the provider's website. */
@Composable
fun SourcesDialog(onDismiss: () -> Unit) {
    DismissOnBack(onDismiss = onDismiss)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.content_sources)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                SourceGroup(Res.string.source_group_text, first = true) {
                    Text(
                        stringResource(Res.string.source_tanzil_text),
                        Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    SourceLink(stringResource(Res.string.source_tanzil_link), "https://tanzil.net/")
                    SourceLink(
                        stringResource(Res.string.source_passages),
                        "https://sites.google.com/view/quran-qa-2023/task-a/task-a-dataset"
                    )
                }
                SourceGroup(Res.string.source_group_translations) {
                    Edition.translations.forEach { SourceLink(editionAttribution(it), it.source) }
                }
                SourceGroup(Res.string.source_group_tafseer) {
                    Edition.tafseers.forEach { SourceLink(editionAttribution(it), it.source) }
                }
                SourceGroup(Res.string.source_group_fonts) {
                    SourceLink(stringResource(Res.string.source_madani), "https://qul.tarteel.ai/resources/mushaf-layout/10")
                    SourceLink(stringResource(Res.string.source_madani_font), QuranFoundationFonts)
                    SourceLink(stringResource(Res.string.source_tajweed), QuranFoundationFonts)
                    SourceLink(stringResource(Res.string.source_amiri), "https://aliftype.com/amiri/english.html")
                }
                SourceGroup(Res.string.source_group_audio) {
                    // Each host is credited with the reciters it serves.
                    AudioHost.entries.forEach { host ->
                        val reciters = Reciter.entries.filter { it.host == host }.map { stringResource(it.shortLabel) }
                        if (reciters.isNotEmpty()) SourceLink(
                            stringResource(Res.string.source_recitations, reciters.joinToString("، "), stringResource(host.label)),
                            host.site
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.done)) } }
    )
}

/** Quran Foundation documents the page fonts here. Its terms ask for a credit where its fonts are bundled. */
private const val QuranFoundationFonts = "https://api-docs.quran.foundation/docs/tutorials/fonts/font-rendering/"

@Composable
private fun SourceGroup(heading: StringResource, first: Boolean = false, content: @Composable () -> Unit) {
    Text(
        stringResource(heading),
        Modifier.fillMaxWidth().padding(top = if (first) 0.dp else 16.dp, bottom = 4.dp).semantics { heading() },
        color = MaterialTheme.colorScheme.secondary,
        style = MaterialTheme.typography.titleSmall
    )
    content()
}

/**
 * A full-width link row with no inset, so its text starts on the same edge as headings and plain text.
 * English credits are laid out right-to-left too, which keeps them on that edge without reordering them.
 */
@Composable
private fun SourceLink(label: String, url: String) {
    val uri = LocalUriHandler.current
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(onClickLabel = stringResource(Res.string.open_website), role = Role.Button) { uri.openUri(url) }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            label,
            Modifier.weight(1f),
            color = MaterialTheme.colorScheme.primary,
            style = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Rtl)
        )
        Icon(OpenInNew, contentDescription = null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
    }
}

/** Material rounded "open in new", like the other app icons, mirrored in right-to-left layouts. */
val OpenInNew: ImageVector = ImageVector.Builder("OpenInNew", 24.dp, 24.dp, 24f, 24f, autoMirror = true)
    .addPath(
        addPathNodes(
            "M18,19H6c-0.55,0 -1,-0.45 -1,-1V6c0,-0.55 0.45,-1 1,-1h5c0.55,0 1,-0.45 1,-1s-0.45,-1 -1,-1H5" +
                "c-1.11,0 -2,0.9 -2,2v14c0,1.1 0.9,2 2,2h14c1.1,0 2,-0.9 2,-2v-6c0,-0.55 -0.45,-1 -1,-1s-1,0.45 -1,1v5" +
                "c0,0.55 -0.45,1 -1,1zM14,4c0,0.55 0.45,1 1,1h2.59l-9.13,9.13c-0.39,0.39 -0.39,1.02 0,1.41s1.02,0.39 1.41,0" +
                "L19,6.41V9c0,0.55 0.45,1 1,1s1,-0.45 1,-1V4c0,-0.55 -0.45,-1 -1,-1h-5c-0.55,0 -1,0.45 -1,1z"
        ),
        fill = SolidColor(Color.Black)
    )
    .build()
