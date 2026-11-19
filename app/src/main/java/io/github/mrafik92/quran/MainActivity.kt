package io.github.mrafik92.quran

import android.content.ComponentName
import android.content.res.Configuration
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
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
    private var isRepeating by mutableStateOf(false)
    private var audioTitle by mutableStateOf<String?>(null)
    private var recitingAyah by mutableStateOf<VerseKey?>(null)
    private var speed by mutableFloatStateOf(1f)
    private var darkTheme by mutableStateOf(false)
    private var readerForeground by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Light or dark only. An earlier build saved "theme" as SYSTEM, LIGHT or DARK.
        darkTheme = preferences.getBoolean("darkTheme", preferences.getString("theme", null) == "DARK")
        enableEdgeToEdge()
        controllerFuture.addListener({
            try {
                controller = controllerFuture.get().also { player ->
                    player.setPlaybackSpeed(preferences.getFloat("playbackSpeed", 1f))
                    updatePlaybackState(player)
                    player.addListener(object : Player.Listener {
                        override fun onEvents(player: Player, events: Player.Events) {
                            updatePlaybackState(player)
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
            val dark = darkTheme
            val palette = if (dark) DarkMushaf else LightMushaf
            // System bar icons follow the chosen theme, not the phone's, so they stay readable on the page.
            LaunchedEffect(dark) {
                val transparent = android.graphics.Color.TRANSPARENT
                val bars = if (dark) SystemBarStyle.dark(transparent) else SystemBarStyle.light(transparent, transparent)
                enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
            }
            CompositionLocalProvider(LocalMushafPalette provides palette) {
                MaterialTheme(colorScheme = appColorScheme(palette)) {
                    OpeningApp(skipIntro = savedInstanceState != null)
                }
            }
        }
    }

    private fun updatePlaybackState(player: Player) {
        isPlaying = player.isPlaying
        val active = player.playbackState == Player.STATE_READY || player.playbackState == Player.STATE_BUFFERING
        // Keep the page visible while recitation runs, including buffering between ayat.
        // Pausing or finishing hands the timeout back to the system.
        if (player.playWhenReady && active) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        isRepeating = player.repeatMode == Player.REPEAT_MODE_ALL
        speed = player.playbackParameters.speed
        audioTitle = player.mediaMetadata.title?.toString()
        // Keep the ayah marked while paused or buffering, and clear it once recitation ends or stops.
        recitingAyah = player.currentMediaItem?.mediaId?.let(VerseKey::parse)?.takeIf { active }
    }

    private fun play(reciter: Reciter, surah: Surah, range: IntRange, repeat: Boolean) {
        val player = controller
        if (player == null) {
            audioError = "Recitation player is unavailable."
            return
        }
        audioError = null
        player.repeatMode = if (repeat) Player.REPEAT_MODE_ALL else Player.REPEAT_MODE_OFF
        player.setMediaItems(range.map { reciter.item(surah, VerseKey(surah.number, it)) })
        player.prepare()
        player.play()
    }

    /** A reader toolbar icon whose filled background shows only while the option is on. */
    @Composable
    private fun ReaderToggle(checked: Boolean, icon: ImageVector, description: String, onChange: (Boolean) -> Unit) {
        ReaderToggle(checked, onChange) { Icon(icon, contentDescription = description) }
    }

    @Composable
    private fun ReaderToggle(checked: Boolean, onChange: (Boolean) -> Unit, content: @Composable () -> Unit) {
        IconToggleButton(
            checked = checked,
            onCheckedChange = onChange,
            colors = IconButtonDefaults.iconToggleButtonColors(
                containerColor = Color.Transparent,
                checkedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MushafGold,
                checkedContentColor = MushafGold
            )
        ) {
            content()
        }
    }

    /** Switches between the light and dark page. The moon offers dark, the sun offers light. */
    @Composable
    private fun ThemeToggle(tint: Color) {
        IconButton(onClick = {
            darkTheme = !darkTheme
            preferences.edit().putBoolean("darkTheme", darkTheme).apply()
        }) {
            Icon(
                if (darkTheme) PlayerIcons.Sun else PlayerIcons.Moon,
                contentDescription = if (darkTheme) "Switch to light theme" else "Switch to dark theme",
                tint = tint
            )
        }
    }

    private fun changeSpeed(value: Float) {
        // ExoPlayer stretches time without changing pitch, so the reciter's voice stays natural.
        controller?.setPlaybackSpeed(value)
        preferences.edit().putFloat("playbackSpeed", value).apply()
    }

    private fun stopPlayback() {
        controller?.apply {
            stop()
            clearMediaItems()
            repeatMode = Player.REPEAT_MODE_OFF
        }
        audioError = null
    }

    override fun onResume() {
        super.onResume()
        readerForeground = true
    }

    override fun onPause() {
        readerForeground = false
        super.onPause()
    }

    override fun onDestroy() {
        // Leaving the app with Back ends recitation too. Locking the screen or going Home does not
        // finish the activity, so playback and the lock-screen controls continue there.
        if (isFinishing) controller?.run {
            stop()
            clearMediaItems()
        }
        MediaController.releaseFuture(controllerFuture)
        super.onDestroy()
    }

    @Composable
    private fun OpeningApp(skipIntro: Boolean) {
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

        var opening by remember { mutableStateOf(!skipIntro) }
        when {
            opening -> QuranOpening(onFinished = { opening = false })
            quran == null && !loadError -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            else -> App(quran, loadError)
        }
    }

    private fun savedReadingPosition(quran: Quran): VerseKey? =
        quran.verses[preferences.getInt("surah", 0)]
            ?.getOrNull(preferences.getInt("ayah", 1) - 1)?.key

    private fun saveReadingPosition(key: VerseKey, highlight: Boolean) {
        preferences.edit()
            .putInt("surah", key.surah)
            .putInt("ayah", key.ayah)
            .putBoolean("highlightReadingPosition", highlight)
            .apply()
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun App(quran: Quran?, loadError: Boolean) {
        val restoredAyah = remember(quran) { quran?.let(::savedReadingPosition) }
        var chapter by rememberSaveable { mutableIntStateOf(restoredAyah?.surah ?: 0) }
        var startAyah by rememberSaveable { mutableIntStateOf(restoredAyah?.ayah ?: 1) }
        var pageIndex by rememberSaveable { mutableIntStateOf(restoredAyah?.let { quran?.pageIndex(it) } ?: 0) }
        var study by rememberSaveable { mutableStateOf(false) }
        var showAyahSheet by rememberSaveable { mutableStateOf(false) }
        var repeatSurah by rememberSaveable { mutableIntStateOf(0) }
        var repeatAyah by rememberSaveable { mutableIntStateOf(1) }
        var repeatError by rememberSaveable { mutableStateOf(false) }
        var showAyahHighlight by rememberSaveable {
            val wasInsidePage = restoredAyah != null && restoredAyah != quran?.pages?.get(pageIndex)?.first()?.key
            mutableStateOf(restoredAyah != null && preferences.getBoolean("highlightReadingPosition", wasInsidePage))
        }
        var tab by rememberSaveable { mutableIntStateOf(0) }
        // One saved scroll position per index tab, kept while reading and across rotation.
        val surahList = rememberLazyListState()
        val juzList = rememberLazyListState()
        val bookmarkList = rememberLazyListState()
        var showPassages by rememberSaveable { mutableStateOf(preferences.getBoolean("thematicShading", true)) }
        var showTajweed by rememberSaveable { mutableStateOf(preferences.getBoolean("tajweed", true)) }
        var searching by rememberSaveable { mutableStateOf(false) }
        var query by rememberSaveable { mutableStateOf("") }
        // Normalizing all 6,236 ayat takes a moment, so the search index is built once in the background.
        val search by produceState<QuranSearch?>(null, quran) {
            quran?.let { value = withContext(Dispatchers.Default) { QuranSearch(it.surahs, it.verses) } }
        }
        BackHandler(searching && chapter == 0) { searching = false }
        var largeText by rememberSaveable { mutableStateOf(preferences.getBoolean("largeText", false)) }
        var zoom by rememberSaveable { mutableFloatStateOf(preferences.getFloat("zoom", 1.5f)) }
        // Save the pinch size once the fingers settle rather than on every frame.
        LaunchedEffect(zoom) {
            delay(400)
            preferences.edit().putFloat("zoom", zoom).apply()
        }
        var showSources by rememberSaveable { mutableStateOf(false) }
        var reciter by rememberSaveable { mutableStateOf(Reciter.ALAFASY) }
        var studyOptions by remember {
            mutableStateOf(StudyOptions(
                display = StudyDisplay.entries.firstOrNull { it.name == preferences.getString("studyDisplay", null) }
                    ?: StudyDisplay.Tafseer,
                tafseer = Edition.tafseers.firstOrNull { it.key == preferences.getString("tafseerEdition", null) }
                    ?: Edition.MUYASSAR,
                translation = Edition.translations.firstOrNull { it.key == preferences.getString("translationEdition", null) }
                    ?: Edition.ROWWAD
            ))
        }
        fun updateStudyOptions(options: StudyOptions) {
            studyOptions = options
            preferences.edit().putString("studyDisplay", options.display.name)
                .putString("tafseerEdition", options.tafseer.key)
                .putString("translationEdition", options.translation.key)
                .apply()
        }
        var bookmarkKeys by remember {
            mutableStateOf(preferences.getStringSet("bookmarks", emptySet()).orEmpty().toSet())
        }
        // Bumped to rebuild the reader at a new position, since its pager otherwise keeps its own page.
        var jumpToken by remember { mutableIntStateOf(0) }
        fun open(key: VerseKey, highlight: Boolean = false) {
            val content = quran ?: return
            startAyah = key.ayah
            chapter = key.surah
            pageIndex = content.pageIndex(key)
            showAyahHighlight = highlight || key != content.pages[pageIndex].first().key
            study = false
            saveReadingPosition(key, showAyahHighlight)
        }
        fun jumpToReciter() {
            val key = recitingAyah ?: return
            repeatSurah = 0
            open(key, highlight = true)
            jumpToken++
        }
        fun toggleBookmark(key: VerseKey) {
            val value = key.toString()
            bookmarkKeys = if (value in bookmarkKeys) bookmarkKeys - value else bookmarkKeys + value
            preferences.edit().putStringSet("bookmarks", bookmarkKeys).apply()
        }
        // Tapping the surah name on a page returns to the surah list, scrolled to that surah.
        var revealSurah by rememberSaveable { mutableIntStateOf(preferences.getInt("surah", 0)) }
        fun openSurahIndex(number: Int) {
            repeatSurah = 0
            study = false
            tab = 0
            revealSurah = number
            chapter = 0
        }
        fun leaveReader() {
            when {
                repeatSurah != 0 -> repeatSurah = 0
                study -> study = false
                else -> chapter = 0
            }
        }
        BackHandler(chapter != 0) { leaveReader() }
        val content = quran
        val surah = content?.surahs?.getOrNull(chapter - 1)
        fun selectAyah(key: VerseKey) {
            when {
                repeatSurah == 0 -> {
                    chapter = key.surah
                    startAyah = key.ayah
                    showAyahHighlight = true
                    saveReadingPosition(key, highlight = true)
                    showAyahSheet = true
                }
                key.surah != repeatSurah || key.ayah < repeatAyah -> repeatError = true
                else -> {
                    play(reciter, content!!.surahs[key.surah - 1], repeatAyah..key.ayah, repeat = true)
                    repeatSurah = 0
                }
            }
        }
        // An ayah chosen from search or by tapping is highlighted until the reciter moves to its next ayah.
        LaunchedEffect(recitingAyah) {
            if (recitingAyah != null) showAyahHighlight = false
        }
        // Landscape shows the reader one ayah at a time, full screen.
        val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
        val ayahMode = landscape && content != null && surah != null && !study
        LaunchedEffect(ayahMode) {
            WindowCompat.getInsetsController(window, window.decorView).run {
                systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                if (ayahMode) hide(WindowInsetsCompat.Type.systemBars()) else show(WindowInsetsCompat.Type.systemBars())
            }
        }

        Scaffold(
            topBar = {
                if (ayahMode) {
                    // Full screen: the ayah alone, with the player bar while audio is loaded.
                } else if (chapter != 0 && !study) {
                    Row(
                        Modifier.fillMaxWidth().background(MushafPaper).statusBarsPadding().padding(end = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(onClick = { leaveReader() }) { Text("الفهرس", color = MushafGold) }
                        Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                            ReaderToggle(largeText, PlayerIcons.Zoom, "Large text, pinch to resize") {
                                largeText = it
                                preferences.edit().putBoolean("largeText", it).apply()
                            }
                            if (content?.hasTajweed == true) {
                                ReaderToggle(showTajweed, onChange = {
                                    showTajweed = it
                                    preferences.edit().putBoolean("tajweed", it).apply()
                                }) {
                                    // تج in two tajweed colors while on, plain gold while off.
                                    Text(
                                        buildAnnotatedString {
                                            withStyle(SpanStyle(color = if (showTajweed) Color(0xFFD03A2B) else MushafGold)) { append("ت") }
                                            withStyle(SpanStyle(color = if (showTajweed) Color(0xFF2E9E44) else MushafGold)) { append("ج") }
                                        },
                                        Modifier.semantics { contentDescription = "التجويد · Tajweed colors" },
                                        fontSize = 19.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                            if (content?.shadedPassages != null) {
                                ReaderToggle(showPassages, PlayerIcons.Passages, "المقاطع · Thematic passages") {
                                    showPassages = it
                                    preferences.edit().putBoolean("thematicShading", it).apply()
                                }
                            }
                            ThemeToggle(MushafGold)
                            IconButton(onClick = {
                                searching = true
                                repeatSurah = 0
                                chapter = 0
                            }) {
                                Icon(PlayerIcons.Search, contentDescription = "Search", tint = MushafGold)
                            }
                        }
                    }
                } else {
                    TopAppBar(
                        title = { Text(surah?.name ?: "Quran") },
                        navigationIcon = {
                            if (study) TextButton(onClick = { leaveReader() }) { Text("Page") }
                        },
                        actions = {
                            if (chapter == 0) {
                                IconButton(onClick = { searching = !searching }) {
                                    Icon(
                                        if (searching) PlayerIcons.Close else PlayerIcons.Search,
                                        contentDescription = if (searching) "Close search" else "Search"
                                    )
                                }
                                ThemeToggle(MaterialTheme.colorScheme.onSurface)
                                TextButton(onClick = { showSources = true }) { Text("Sources") }
                            }
                        }
                    )
                }
            },
            bottomBar = {
                val title = audioTitle
                val error = audioError
                if (title != null || error != null) {
                    BottomAppBar {
                        Text(
                            error ?: (title.orEmpty() + if (isRepeating) " · تكرار" else ""),
                            Modifier.weight(1f)
                                .clickable(
                                    enabled = error == null && recitingAyah != null,
                                    onClickLabel = "Go to the ayah being recited"
                                ) { jumpToReciter() }
                                .padding(start = 16.dp, top = 12.dp, bottom = 12.dp),
                            maxLines = 1
                        )
                        if (error != null) {
                            TextButton(onClick = { audioError = null }) { Text("Dismiss") }
                        } else {
                            Box {
                                var choosingSpeed by remember { mutableStateOf(false) }
                                TextButton(
                                    onClick = { choosingSpeed = true },
                                    modifier = Modifier.semantics { contentDescription = "Playback speed ${speedLabel(speed)}" }
                                ) { Text(speedLabel(speed)) }
                                DropdownMenu(expanded = choosingSpeed, onDismissRequest = { choosingSpeed = false }) {
                                    listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f).forEach { option ->
                                        DropdownMenuItem(
                                            text = { Text(if (option == speed) "${speedLabel(option)} ✓" else speedLabel(option)) },
                                            onClick = {
                                                changeSpeed(option)
                                                choosingSpeed = false
                                            }
                                        )
                                    }
                                }
                            }
                            IconButton(onClick = { if (isPlaying) controller?.pause() else controller?.play() }) {
                                Icon(
                                    if (isPlaying) PlayerIcons.Pause else PlayerIcons.Play,
                                    contentDescription = if (isPlaying) "Pause" else "Resume",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                            IconButton(onClick = ::stopPlayback) {
                                Icon(
                                    PlayerIcons.Stop,
                                    contentDescription = if (isRepeating) "Stop repeat" else "Stop",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
            }
        ) { insets ->
            Column(Modifier.fillMaxSize().padding(insets)) {
                if (repeatSurah != 0) {
                    Row(Modifier.fillMaxWidth().padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (repeatError) "Choose ayah $repeatAyah or later in the same surah."
                            else "Repeat from $repeatSurah:$repeatAyah. Tap the last ayah.",
                            Modifier.weight(1f)
                        )
                        TextButton(onClick = { repeatSurah = 0 }) { Text("Cancel") }
                    }
                }
                when {
                    loadError -> Text("The bundled Quran could not be opened.", Modifier.padding(24.dp))
                    content == null -> CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
                    surah == null && searching -> SearchScreen(
                        content,
                        search,
                        query,
                        onQuery = { query = it },
                        onOpen = { key ->
                            open(key, highlight = true)
                            // Highlight the result even at the top of a page, and rebuild the reader so it lands
                            // there. Large text scrolls to the highlighted ayah.
                            jumpToken++
                        }
                    )
                    surah == null -> {
                        val savedAyah = savedReadingPosition(content)
                        QuranIndex(
                            content, tab, { tab = it }, listOf(surahList, juzList, bookmarkList)[tab],
                            bookmarkKeys, savedAyah, revealSurah,
                            onRevealed = { revealSurah = 0 },
                            onOpen = { key ->
                                val resumeHighlight = key == savedAyah &&
                                    preferences.getBoolean("highlightReadingPosition", false)
                                open(key, highlight = tab == 2 || resumeHighlight)
                            }
                        )
                    }
                    ayahMode -> {
                        // Start on the ayah the reader was showing: the reciter's if it is on this page,
                        // then a tapped ayah, then the first ayah of the page.
                        val reciting = recitingAyah
                        val selected = VerseKey(chapter, startAyah)
                        val initial = when {
                            reciting != null && content.pageIndex(reciting) == pageIndex -> reciting
                            showAyahHighlight && content.pageIndex(selected) == pageIndex -> selected
                            else -> content.pages[pageIndex].first().key
                        }
                        key(jumpToken) { AyahReader(
                            content,
                            initial,
                            followAyah = recitingAyah.takeIf { readerForeground },
                            tajweed = showTajweed && content.hasTajweed,
                            onAyahShown = { key ->
                                if (key != VerseKey(chapter, startAyah)) {
                                    open(key, highlight = true)
                                }
                            },
                            onAyah = ::selectAyah,
                            onSurahIndex = ::openSurahIndex
                        ) }
                    }
                    !study -> key(jumpToken) { MushafReader(
                        content,
                        pageIndex,
                        when {
                            repeatSurah != 0 -> VerseKey(repeatSurah, repeatAyah)
                            showAyahHighlight -> VerseKey(chapter, startAyah)
                            else -> recitingAyah
                        },
                        followAyah = recitingAyah.takeIf { readerForeground },
                        shadedPassages = if (showPassages) content.shadedPassages.orEmpty() else emptySet(),
                        tajweed = showTajweed && content.hasTajweed,
                        onPage = { index ->
                            if (index != pageIndex) {
                                val first = content.pages[index].first().key
                                open(first)
                            }
                        },
                        onAyah = ::selectAyah,
                        onSurahIndex = ::openSurahIndex,
                        zoom = if (largeText) zoom else null,
                        onZoom = { change -> zoom = (zoom * change).coerceIn(MinZoom, MaxZoom) }
                    ) }
                    else -> key(surah.number, startAyah) {
                        val verses = content.verses.getValue(surah.number)
                        Reader(
                            surah, verses, startAyah, reciter, studyOptions, ::updateStudyOptions, bookmarkKeys,
                            onReciter = { reciter = it },
                            onPosition = { ayah ->
                                saveReadingPosition(VerseKey(surah.number, ayah), highlight = true)
                            },
                            onBookmark = ::toggleBookmark,
                            onPlay = { key -> play(reciter, surah, key.ayah..surah.count, repeat = false) }
                        )
                    }
                }
            }
        }
        if (showAyahSheet && content != null && surah != null) {
            val verse = content.verses.getValue(surah.number)[startAyah - 1]
            AyahSheet(
                surah, verse, content.pageIndex(verse.key) + 1, showTajweed,
                reciter, verse.key.toString() in bookmarkKeys, studyOptions, ::updateStudyOptions,
                onDismiss = { showAyahSheet = false },
                onReciter = { reciter = it },
                onBookmark = { toggleBookmark(verse.key) },
                onPlay = {
                    showAyahSheet = false
                    showAyahHighlight = false
                    play(reciter, surah, verse.key.ayah..surah.count, repeat = false)
                },
                onRepeat = {
                    showAyahSheet = false
                    repeatSurah = verse.key.surah
                    repeatAyah = verse.key.ayah
                    repeatError = false
                },
                onStudy = {
                    showAyahSheet = false
                    study = true
                }
            )
        }
        if (showSources) SourcesDialog { showSources = false }
    }
}

private fun speedLabel(value: Float) =
    (if (value % 1f == 0f) value.toInt().toString() else value.toString()) + "×"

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
                TextButton(onClick = { uri.openUri("https://qul.tarteel.ai/resources/mushaf-layout/10") }) {
                    Text("Madani layout and calligraphy · King Fahd Quran Printing Complex / QUL")
                }
                TextButton(onClick = { uri.openUri("https://api-docs.quran.foundation/docs/tutorials/fonts/font-rendering/") }) {
                    Text("Tajweed colors · QCF V4 · King Fahd Quran Printing Complex / Quran Foundation")
                }
                TextButton(onClick = { uri.openUri("https://sites.google.com/view/quran-qa-2023/task-a/task-a-dataset") }) {
                    Text("Thematic passages · Qur’an QA 2023")
                }
                TextButton(onClick = { uri.openUri("https://aliftype.com/amiri/english.html") }) {
                    Text("Amiri Quran · SIL Open Font License")
                }
                TextButton(onClick = { uri.openUri("https://everyayah.com/") }) { Text("Recitations · EveryAyah") }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } }
    )
}
