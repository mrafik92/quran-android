package io.github.mrafik92.quran

import android.content.ComponentName
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private val preferences by lazy { getSharedPreferences("reader", MODE_PRIVATE) }
    private val controllerFuture by lazy {
        MediaController.Builder(this, SessionToken(this, ComponentName(this, RecitationService::class.java)))
            .buildAsync()
    }
    private var controller by mutableStateOf<MediaController?>(null)
    private var audioError by mutableStateOf<String?>(null)
    private var isPlaying by mutableStateOf(false)
    private var audioTitle by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        controllerFuture.addListener({
            try {
                controller = controllerFuture.get().also { player ->
                    isPlaying = player.isPlaying
                    audioTitle = player.mediaMetadata.title?.toString()
                    player.addListener(object : Player.Listener {
                        override fun onEvents(player: Player, events: Player.Events) {
                            isPlaying = player.isPlaying
                            audioTitle = player.mediaMetadata.title?.toString()
                        }

                        override fun onPlayerError(error: PlaybackException) {
                            audioError = "Recitation unavailable. Check your connection and tap Play again."
                        }
                    })
                }
            } catch (_: Exception) {
                audioError = "Could not connect to the recitation player."
            }
        }, ContextCompat.getMainExecutor(this))
        setContent {
            val colors = if (isSystemInDarkTheme()) {
                darkColorScheme(primary = Color(0xFFA8D9B4))
            } else {
                lightColorScheme(
                    primary = Color(0xFF285941),
                    surface = Color(0xFFFBF9F1),
                    background = Color(0xFFFBF9F1)
                )
            }
            MaterialTheme(colorScheme = colors) { App() }
        }
    }

    override fun onDestroy() {
        MediaController.releaseFuture(controllerFuture)
        super.onDestroy()
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun App() {
        var quran by remember { mutableStateOf<Quran?>(null) }
        var loadError by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) {
            try {
                quran = withContext(Dispatchers.IO) { Quran.load(assets) }
            } catch (_: java.io.IOException) {
                loadError = true
            } catch (_: IllegalStateException) {
                loadError = true
            }
        }

        var chapter by rememberSaveable { mutableIntStateOf(0) }
        var startAyah by rememberSaveable { mutableIntStateOf(1) }
        var tab by rememberSaveable { mutableIntStateOf(0) }
        var showSources by rememberSaveable { mutableStateOf(false) }
        var reciter by rememberSaveable { mutableStateOf(Reciter.ALAFASY) }
        var edition by rememberSaveable { mutableStateOf(Edition.ROWWAD) }
        var bookmarkKeys by remember {
            mutableStateOf(preferences.getStringSet("bookmarks", emptySet()).orEmpty().toSet())
        }
        fun open(surah: Int, ayah: Int = 1) {
            startAyah = ayah
            chapter = surah
        }
        BackHandler(chapter != 0) { chapter = 0 }
        val content = quran
        val surah = content?.surahs?.getOrNull(chapter - 1)

        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text(surah?.name ?: "Quran") },
                    navigationIcon = {
                        if (chapter != 0) TextButton(onClick = { chapter = 0 }) { Text("Index") }
                    },
                    actions = { TextButton(onClick = { showSources = true }) { Text("Sources") } }
                )
            },
            bottomBar = {
                val title = audioTitle
                val error = audioError
                if (title != null || error != null) {
                    BottomAppBar {
                        Text(error ?: title.orEmpty(), Modifier.weight(1f).padding(start = 16.dp))
                        if (error != null) {
                            TextButton(onClick = { audioError = null }) { Text("Dismiss") }
                        } else {
                            TextButton(onClick = {
                                if (isPlaying) controller?.pause() else controller?.play()
                            }) { Text(if (isPlaying) "Pause" else "Resume") }
                        }
                    }
                }
            }
        ) { insets ->
            Column(Modifier.fillMaxSize().padding(insets)) {
                when {
                    loadError -> Text("The bundled Quran could not be opened.", Modifier.padding(24.dp))
                    content == null -> CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
                    surah == null -> {
                        val savedSurah = preferences.getInt("surah", 0)
                        if (savedSurah != 0) {
                            TextButton(onClick = { open(savedSurah, preferences.getInt("ayah", 1)) }) {
                                Text("Continue reading")
                            }
                        }
                        TabRow(tab) {
                            listOf("Surahs", "Juz", "Bookmarks").forEachIndexed { index, label ->
                                Tab(selected = tab == index, onClick = { tab = index }, text = { Text(label) })
                            }
                        }
                        LazyColumn(Modifier.fillMaxSize()) {
                            when (tab) {
                                0 -> items(content.surahs, key = { it.number }) { entry ->
                                    IndexRow("${entry.number}. ${entry.name}", entry.arabic) { open(entry.number) }
                                }
                                1 -> items(content.juzStarts.size) { index ->
                                    val key = content.juzStarts[index]
                                    IndexRow("Juz ${index + 1}", key.toString()) { open(key.surah, key.ayah) }
                                }
                                else -> {
                                    if (bookmarkKeys.isEmpty()) item {
                                        Text("Saved ayat will appear here.", Modifier.padding(20.dp))
                                    }
                                    val keys = bookmarkKeys.map { value ->
                                        val (surahNumber, ayah) = value.split(':')
                                        VerseKey(surahNumber.toInt(), ayah.toInt())
                                    }.sortedWith(compareBy(VerseKey::surah, VerseKey::ayah))
                                    items(keys, key = { it.toString() }) { key ->
                                        IndexRow(content.surahs[key.surah - 1].name, key.toString()) {
                                            open(key.surah, key.ayah)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    else -> key(surah.number) {
                        val verses = content.verses.getValue(surah.number)
                        Reader(
                            surah, verses, startAyah, reciter, edition, bookmarkKeys,
                            onReciter = { reciter = it },
                            onEdition = { edition = it },
                            onPosition = { ayah ->
                                preferences.edit().putInt("surah", surah.number).putInt("ayah", ayah).apply()
                            },
                            onBookmark = { key ->
                                val value = key.toString()
                                bookmarkKeys = if (value in bookmarkKeys) bookmarkKeys - value else bookmarkKeys + value
                                preferences.edit().putStringSet("bookmarks", bookmarkKeys).apply()
                            },
                            onPlay = { key ->
                                val player = controller
                                if (player == null) {
                                    audioError = "Recitation player is unavailable."
                                } else {
                                    audioError = null
                                    player.setMediaItems(verses.map { reciter.item(surah, it.key) }, key.ayah - 1, 0)
                                    player.prepare()
                                    player.play()
                                }
                            }
                        )
                    }
                }
            }
        }
        if (showSources) SourcesDialog { showSources = false }
    }
}

@Composable
private fun IndexRow(title: String, detail: String, onClick: () -> Unit) {
    TextButton(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Text(title, Modifier.weight(1f).padding(8.dp), fontSize = 16.sp)
        Text(detail, Modifier.padding(horizontal = 8.dp), color = MaterialTheme.colorScheme.onSurface)
    }
    HorizontalDivider()
}

@Composable
private fun SourcesDialog(onDismiss: () -> Unit) {
    val uri = LocalUriHandler.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Content sources") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Uthmani Quran text v1.1 · © 2007–2026 Tanzil Project")
                TextButton(onClick = { uri.openUri("https://tanzil.net/") }) { Text("Tanzil Project") }
                Edition.entries.forEach { edition ->
                    TextButton(onClick = { uri.openUri(edition.source) }) { Text(edition.attribution) }
                }
                TextButton(onClick = { uri.openUri("https://everyayah.com/") }) { Text("Recitations · EveryAyah") }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } }
    )
}
