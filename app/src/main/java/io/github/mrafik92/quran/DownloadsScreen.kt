package io.github.mrafik92.quran

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** What the Downloads screen measured on the device. */
private class DeviceStorage(
    val usage: Map<DownloadItem, OfflineUsage>,
    val cacheBytes: Long,
    val freeBytes: Long
)

/**
 * Lists every reciter and every translation and tafseer with its size and whether it is on the device, and
 * downloads or deletes each. Reached from the settings sheet.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DownloadsScreen(surahs: List<Surah>, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by DownloadQueue.state.collectAsState()
    val items = remember {
        Reciter.entries.map(DownloadItem::Recitation) +
            (Edition.tafseers + Edition.translations).map(DownloadItem::Text)
    }
    var measured by remember { mutableIntStateOf(0) }
    val storage by produceState<DeviceStorage?>(null, state.changes, measured) {
        value = withContext(Dispatchers.IO) {
            val store = Offline.store(context)
            DeviceStorage(
                items.associateWith { it.usage(store, surahs) },
                Offline.cacheBytes(context),
                Offline.freeBytes(context)
            )
        }
    }
    var confirmDelete by remember { mutableStateOf<DownloadItem?>(null) }
    var confirmClear by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<List<DownloadItem>?>(null) }
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}

    fun start(chosen: List<DownloadItem>) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        DownloadQueue.download(context, chosen)
    }

    fun remaining(chosen: List<DownloadItem>): Long? {
        val usage = storage?.usage ?: return null
        return chosen.sumOf { item ->
            val estimate = DownloadEstimates.of(item) ?: return null
            (estimate - (usage[item]?.bytes ?: 0L)).coerceAtLeast(0L)
        }
    }

    fun request(chosen: List<DownloadItem>) {
        val warnings = downloadWarnings(remaining(chosen), Offline.freeBytes(context), Offline.onMeteredNetwork(context))
        if (warnings.isEmpty()) start(chosen) else pending = chosen
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column {
                TopAppBar(
                    title = { Text(stringResource(Res.string.downloads)) },
                    navigationIcon = {
                        IconButton(onClick = onDismiss) {
                            Icon(PlayerIcons.Close, contentDescription = stringResource(Res.string.dismiss))
                        }
                    }
                )
                LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                    item { StorageSummary(storage, state, onClear = { confirmClear = true }) }
                    if (state.queue.isNotEmpty()) item { QueueControls(state) }
                    item { SectionHeading(stringResource(Res.string.downloads_reciters)) }
                    items(items.filterIsInstance<DownloadItem.Recitation>(), key = { it.id }) { item ->
                        DownloadRow(item, storage?.usage?.get(item), state, { request(listOf(item)) }) { confirmDelete = item }
                    }
                    item {
                        val missing = items.filterIsInstance<DownloadItem.Text>()
                            .filter { storage?.usage?.get(it)?.state != OfflineState.Complete && it !in state.queue }
                        Row(
                            Modifier.fillMaxWidth().padding(start = 24.dp, end = 16.dp, top = 16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                stringResource(Res.string.downloads_text),
                                Modifier.weight(1f).semantics { heading() },
                                color = MaterialTheme.colorScheme.secondary,
                                style = MaterialTheme.typography.titleSmall
                            )
                            TextButton(onClick = { request(missing) }, enabled = storage != null && missing.isNotEmpty()) {
                                Text(stringResource(if (storage != null && missing.isEmpty()) Res.string.downloads_all_text_done else Res.string.downloads_all_text))
                            }
                        }
                    }
                    items(items.filterIsInstance<DownloadItem.Text>(), key = { it.id }) { item ->
                        DownloadRow(item, storage?.usage?.get(item), state, { request(listOf(item)) }) { confirmDelete = item }
                    }
                }
            }
        }
        pending?.let { chosen ->
            DownloadWarningDialog(context, remaining(chosen), onConfirm = {
                pending = null
                start(chosen)
            }) { pending = null }
        }
        confirmDelete?.let { item ->
            val bytes = storage?.usage?.get(item)?.bytes ?: 0L
            AlertDialog(
                onDismissRequest = { confirmDelete = null },
                title = { Text(stringResource(Res.string.download_delete_title, itemLabel(item))) },
                text = { Text(stringResource(Res.string.download_delete_body, formatBytes(context, bytes))) },
                confirmButton = {
                    TextButton(onClick = {
                        confirmDelete = null
                        scope.launch {
                            DownloadQueue.cancel(context, item)
                            // Let the download stop writing before its files go.
                            withTimeoutOrNull(10_000) { DownloadQueue.state.first { it.active != item } }
                            withContext(Dispatchers.IO) { item.delete(Offline.store(context)) }
                            DownloadQueue.filesChanged()
                        }
                    }) { Text(stringResource(Res.string.delete)) }
                },
                dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text(stringResource(Res.string.cancel)) } }
            )
        }
        if (confirmClear) {
            AlertDialog(
                onDismissRequest = { confirmClear = false },
                title = { Text(stringResource(Res.string.downloads_clear_cache_title)) },
                text = { Text(stringResource(Res.string.downloads_clear_cache_body, formatBytes(context, storage?.cacheBytes ?: 0L))) },
                confirmButton = {
                    TextButton(onClick = {
                        confirmClear = false
                        scope.launch {
                            withContext(Dispatchers.IO) { Offline.clearCache(context) }
                            measured++
                        }
                    }) { Text(stringResource(Res.string.downloads_clear_cache)) }
                },
                dismissButton = { TextButton(onClick = { confirmClear = false }) { Text(stringResource(Res.string.cancel)) } }
            )
        }
    }
}

@Composable
private fun itemLabel(item: DownloadItem) = stringResource(
    when (item) {
        is DownloadItem.Recitation -> item.reciter.label
        is DownloadItem.Text -> item.edition.label
    }
)

@Composable
private fun SectionHeading(text: String) {
    Text(
        text,
        Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 16.dp, bottom = 4.dp).semantics { heading() },
        color = MaterialTheme.colorScheme.secondary,
        style = MaterialTheme.typography.titleSmall
    )
}

@Composable
private fun StorageSummary(storage: DeviceStorage?, state: DownloadsState, onClear: () -> Unit) {
    val context = LocalContext.current
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp)) {
        Text(
            stringResource(Res.string.downloads_hint),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium
        )
        Spacer(Modifier.height(12.dp))
        // Live progress adds what the running download has written since the screen last measured.
        val downloaded = storage?.usage?.entries?.sumOf { (item, usage) ->
            if (item == state.active) maxOf(usage.bytes, state.progress?.bytes ?: 0L) else usage.bytes
        }
        Row(Modifier.semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(Res.string.downloads_storage), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            Text(downloaded?.let { formatBytes(context, it) } ?: "…", style = MaterialTheme.typography.bodyLarge)
        }
        storage?.let {
            Text(
                stringResource(Res.string.downloads_free, formatBytes(context, it.freeBytes)),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium
            )
        }
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
                Row {
                    Text(stringResource(Res.string.downloads_cache), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    Text(storage?.let { formatBytes(context, it.cacheBytes) } ?: "…", style = MaterialTheme.typography.bodyLarge)
                }
                Text(
                    stringResource(Res.string.downloads_cache_hint, formatBytes(context, Offline.PlayedAudioLimit)),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            TextButton(onClick = onClear, enabled = (storage?.cacheBytes ?: 0L) > 0L, modifier = Modifier.padding(start = 8.dp)) {
                Text(stringResource(Res.string.downloads_clear_cache))
            }
        }
    }
}

@Composable
private fun QueueControls(state: DownloadsState) {
    val context = LocalContext.current
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            stringResource(
                when {
                    state.paused -> Res.string.downloads_paused
                    state.waitingForNetwork -> Res.string.download_waiting_network
                    else -> Res.string.downloads_running
                }
            ),
            Modifier.weight(1f),
            style = MaterialTheme.typography.bodyLarge
        )
        if (state.paused) {
            TextButton(onClick = { DownloadQueue.resume(context) }) { Text(stringResource(Res.string.download_resume)) }
        } else {
            TextButton(onClick = { DownloadQueue.pause(context) }) { Text(stringResource(Res.string.download_pause)) }
        }
        TextButton(onClick = { DownloadQueue.cancelAll(context) }) { Text(stringResource(Res.string.download_cancel_all)) }
    }
}

@Composable
private fun DownloadRow(
    item: DownloadItem,
    usage: OfflineUsage?,
    state: DownloadsState,
    onDownload: () -> Unit,
    onDelete: () -> Unit
) {
    val context = LocalContext.current
    val label = itemLabel(item)
    val queued = item in state.queue
    val live = state.progress.takeIf { item == state.active }
    val fraction = live?.fraction ?: usage?.let { if (it.total == 0) 0f else it.files.toFloat() / it.total }
    val bytes = maxOf(live?.bytes ?: 0L, usage?.bytes ?: 0L)
    val estimate = DownloadEstimates.of(item)
    val status = when {
        usage == null -> "…"
        queued && state.paused -> stringResource(Res.string.download_state_paused, percent(fraction ?: 0f))
        queued && item == state.active && state.waitingForNetwork -> stringResource(Res.string.download_waiting_network)
        queued && item == state.active -> stringResource(Res.string.download_state_running, percent(fraction ?: 0f), formatBytes(context, bytes))
        queued -> stringResource(Res.string.download_state_queued)
        usage.state == OfflineState.Complete -> stringResource(Res.string.download_state_complete, formatBytes(context, bytes))
        usage.state == OfflineState.Partial ->
            stringResource(Res.string.download_state_partial, percent(fraction ?: 0f), formatBytes(context, bytes))
        estimate != null -> stringResource(Res.string.download_state_none, formatBytes(context, estimate))
        else -> stringResource(Res.string.download_state_none_unknown)
    }
    val failure = state.failures[item]
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(start = 24.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            Text(status, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            if (queued || usage?.state == OfflineState.Partial) {
                LinearProgressIndicator(
                    progress = { fraction ?: 0f },
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
                )
            }
            if (failure != null && !queued) {
                Text(
                    stringResource(if (failure) Res.string.download_no_space else Res.string.download_failed_detail),
                    Modifier.padding(top = 4.dp),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }
        if (queued) {
            IconButton(onClick = { DownloadQueue.cancel(context, item) }) {
                Icon(PlayerIcons.Close, contentDescription = stringResource(Res.string.download_item_cancel, label))
            }
        } else if (usage != null && usage.state != OfflineState.Complete) {
            IconButton(onClick = onDownload) {
                Icon(
                    PlayerIcons.Download,
                    contentDescription = stringResource(
                        if (usage.state == OfflineState.Partial) Res.string.download_item_resume else Res.string.download_item,
                        label
                    ),
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        }
        if (!queued && usage != null && usage.state != OfflineState.None) {
            IconButton(onClick = onDelete) {
                Icon(PlayerIcons.Delete, contentDescription = stringResource(Res.string.download_item_delete, label))
            }
        }
    }
}

@Composable
private fun DownloadWarningDialog(context: Context, remaining: Long?, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val free = remember { Offline.freeBytes(context) }
    val warnings = remember { downloadWarnings(remaining, free, Offline.onMeteredNetwork(context)) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.download_warning_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                warnings.forEach { warning ->
                    Text(
                        when (warning) {
                            DownloadWarning.MobileData -> remaining?.let {
                                stringResource(Res.string.download_warning_mobile, formatBytes(context, it))
                            } ?: stringResource(Res.string.download_warning_mobile_unknown)
                            DownloadWarning.LowSpace -> stringResource(
                                Res.string.download_warning_space, formatBytes(context, free), formatBytes(context, remaining ?: 0L)
                            )
                        }
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onConfirm) { Text(stringResource(Res.string.download_anyway)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) } }
    )
}
