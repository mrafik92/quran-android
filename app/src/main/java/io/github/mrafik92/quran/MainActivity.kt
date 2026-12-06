package io.github.mrafik92.quran

import android.animation.ValueAnimator
import android.Manifest
import android.content.ComponentName
import android.content.pm.PackageManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.Color as AndroidColor
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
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
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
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
import java.util.Locale

class MainActivity : ComponentActivity() {
    private val quranLoader: QuranLoader by viewModels()
    private val preferences by lazy { getSharedPreferences("reader", MODE_PRIVATE) }
    private val controllerFuture by lazy {
        MediaController.Builder(this, SessionToken(this, ComponentName(this, RecitationService::class.java)))
            .buildAsync()
    }
    private var controller by mutableStateOf<MediaController?>(null)
    private var audioError by mutableStateOf<AudioError?>(null)
    private var isPlaying by mutableStateOf(false)
    private var isRepeating by mutableStateOf(false)
    private var hasPreviousAyah by mutableStateOf(false)
    private var hasNextAyah by mutableStateOf(false)
    private var audioTitle by mutableStateOf<String?>(null)
    private var audioReciter by mutableStateOf<Reciter?>(null)
    private var audioRange by mutableStateOf<IntRange?>(null)
    private var recitingAyah by mutableStateOf<VerseKey?>(null)
    private var speed by mutableFloatStateOf(1f)
    private var darkTheme by mutableStateOf(false)
    private var readerForeground by mutableStateOf(false)
    // Recitation stops once the app is no longer visible, such as when the screen locks.
    private var appVisible by mutableStateOf(false)

    private companion object {
        var openedInProcess = false
    }

    override fun attachBaseContext(newBase: Context) {
        // Select Arabic for both app resources and the Material controls supplied by libraries.
        val arabic = Configuration().apply { setLocale(Locale.forLanguageTag("ar")) }
        super.attachBaseContext(newBase.createConfigurationContext(arabic))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Light or dark only. An earlier build saved "theme" as SYSTEM, LIGHT or DARK.
        darkTheme = preferences.getBoolean("darkTheme", preferences.getString("theme", null) == "DARK")
        applyWindowTheme()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) setTranslucent(false)
        val animateOpening = !openedInProcess && savedInstanceState == null && launchAnimationsEnabled()
        // Downloads stopped by the app being closed continue from where they were.
        DownloadQueue.restore(this)
        openedInProcess = true
        controllerFuture.addListener({
            try {
                controller = controllerFuture.get().also { player ->
                    player.setPlaybackSpeed(preferences.getFloat("playbackSpeed", 1f))
                    updatePlaybackState(player)
                    // A recreated activity (rotation, font size) reconnects to a player that may have already failed.
                    if (player.playerError != null) showRecitationError()
                    player.addListener(object : Player.Listener {
                        override fun onEvents(player: Player, events: Player.Events) {
                            updatePlaybackState(player)
                        }

                        override fun onPlayerError(error: PlaybackException) = showRecitationError()
                    })
                }
            } catch (_: Exception) {
                audioError = AudioError(getString(R.string.audio_connect_failed))
            }
        }, ContextCompat.getMainExecutor(this))
        setContent {
            val palette = if (darkTheme) DarkMushaf else LightMushaf
            CompositionLocalProvider(LocalMushafPalette provides palette) {
                MaterialTheme(colorScheme = appColorScheme(palette), typography = AppTypography) {
                    OpeningApp(animateOpening)
                }
            }
        }
    }

    private fun applyWindowTheme() {
        val palette = if (darkTheme) DarkMushaf else LightMushaf
        val transparent = AndroidColor.TRANSPARENT
        val bars = if (darkTheme) SystemBarStyle.dark(transparent) else SystemBarStyle.light(transparent, transparent)
        enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
        window.setBackgroundDrawable(ColorDrawable(palette.paper.toArgb()))
    }

    private fun launchAnimationsEnabled(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) ValueAnimator.areAnimatorsEnabled()
        else Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) != 0f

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
        // The queue's artist names the reciter actually playing, which can differ from the one now selected.
        val artist = player.mediaMetadata.artist?.toString()
        audioReciter = Reciter.entries.firstOrNull { getString(it.label) == artist }
        val count = player.mediaItemCount
        val first = if (count > 0) VerseKey.parse(player.getMediaItemAt(0).mediaId) else null
        val last = if (count > 0) VerseKey.parse(player.getMediaItemAt(count - 1).mediaId) else null
        audioRange = if (first != null && last != null) first.ayah..last.ayah else null
        // Keep the ayah marked while paused or buffering, and clear it once recitation ends or stops.
        val current = player.currentMediaItem?.mediaId?.let(VerseKey::parse)
        recitingAyah = current.takeIf { active }
        // The queue starts at the ayah that was played, so the ayah before it is added on demand.
        hasPreviousAyah = player.hasPreviousMediaItem() || (current != null && current.ayah > 1)
        hasNextAyah = player.hasNextMediaItem()
    }

    /** Moves the reciter back one ayah. A repeat range wraps to its last ayah, as the player's queue does. */
    private fun previousAyah() {
        val player = controller ?: return
        if (player.hasPreviousMediaItem()) {
            player.seekToPreviousMediaItem()
            return
        }
        val key = player.currentMediaItem?.mediaId?.let(VerseKey::parse)?.takeIf { it.ayah > 1 } ?: return
        val surah = quranLoader.quran?.surahs?.getOrNull(key.surah - 1) ?: return
        val reciter = audioReciter ?: return
        player.addMediaItem(0, reciter.item(this, surah, VerseKey(key.surah, key.ayah - 1)))
        player.seekToDefaultPosition(0)
    }

    private fun play(reciter: Reciter, surah: Surah, range: IntRange, repeat: Boolean) {
        val player = controller
        if (player == null) {
            audioError = AudioError(getString(R.string.audio_player_unavailable))
            return
        }
        audioError = null
        player.repeatMode = if (repeat) Player.REPEAT_MODE_ALL else Player.REPEAT_MODE_OFF
        player.setMediaItems(range.map { reciter.item(this, surah, VerseKey(surah.number, it)) })
        player.prepare()
        player.play()
    }

    /**
     * Plays the queue again with [reciter], from the start of the ayah being recited. The range and the repeat mode
     * stay. Another reciter's recording has different timing, so the position within the ayah can't carry over.
     */
    private fun switchReciter(reciter: Reciter) {
        val player = controller ?: return
        val keys = (0 until player.mediaItemCount).mapNotNull { VerseKey.parse(player.getMediaItemAt(it).mediaId) }
        val surah = keys.firstOrNull()?.let { quranLoader.quran?.surahs?.getOrNull(it.surah - 1) } ?: return
        if (keys.any { it.surah != surah.number }) return
        val playing = player.playWhenReady
        player.setMediaItems(keys.map { reciter.item(this, surah, it) }, player.currentMediaItemIndex.coerceAtLeast(0), 0L)
        player.prepare()
        player.playWhenReady = playing
    }

    private fun changeTheme(dark: Boolean) {
        darkTheme = dark
        preferences.edit().putBoolean("darkTheme", dark).apply()
        applyWindowTheme()
    }

    private fun changeSpeed(value: Float) {
        // ExoPlayer stretches time without changing pitch, so the reciter's voice stays natural.
        controller?.setPlaybackSpeed(value)
        preferences.edit().putFloat("playbackSpeed", value).apply()
    }

    // The player keeps the failed queue and position, so Retry can prepare it again.
    private fun showRecitationError() {
        audioError = AudioError(getString(R.string.audio_unavailable), retryable = true)
    }

    private fun retryPlayback() {
        val player = controller ?: return
        audioError = null
        player.prepare()
        player.play()
    }

    private fun stopPlayback() {
        controller?.apply {
            stop()
            clearMediaItems()
            repeatMode = Player.REPEAT_MODE_OFF
        }
        audioError = null
    }

    override fun onStart() {
        super.onStart()
        appVisible = true
    }

    override fun onStop() {
        appVisible = false
        super.onStop()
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
        // finish the activity, so playback and the lock-screen controls continue there. A connected car keeps it.
        if (isFinishing && controller?.sessionExtras?.getBoolean(CAR_CONNECTED) != true) controller?.run {
            stop()
            clearMediaItems()
        }
        MediaController.releaseFuture(controllerFuture)
        super.onDestroy()
    }

    @Composable
    private fun OpeningApp(animateOpening: Boolean) {
        var animating by remember { mutableStateOf(animateOpening) }
        val quran = quranLoader.quran
        val loadError = quranLoader.loadError
        if (!loadError && (animating || quran == null)) {
            QuranOpening(animate = animating, onFinished = { animating = false })
        } else {
            App(quran, loadError)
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
        val surahGrid = rememberLazyListState()
        val juzList = rememberLazyListState()
        val bookmarkList = rememberLazyListState()
        var showPassages by rememberSaveable { mutableStateOf(preferences.getBoolean("thematicShading", true)) }
        var showTajweed by rememberSaveable { mutableStateOf(preferences.getBoolean("tajweed", true)) }
        // Recall practice lasts the session: reopening the app shows the page rather than blank slots.
        var hideWording by rememberSaveable { mutableStateOf(false) }
        var revealedWords by rememberSaveable(stateSaver = RevealedWordsSaver) { mutableStateOf(emptySet<WordRef>()) }
        var wordMarks by remember { mutableStateOf(emptyMap<WordRef, WordMark>()) }
        val recitationScope = rememberCoroutineScope()
        val recitation = remember { RecitationController(applicationContext, recitationScope) }
        DisposableEffect(recitation) { onDispose { recitation.release() } }
        var showRecitationDebug by rememberSaveable { mutableStateOf(preferences.getBoolean("recitationDebug", false)) }
        val changeRecitationDebug = { show: Boolean ->
            showRecitationDebug = show
            preferences.edit().putBoolean("recitationDebug", show).apply()
        }
        val view = androidx.compose.ui.platform.LocalView.current
        var searching by rememberSaveable { mutableStateOf(false) }
        var query by rememberSaveable { mutableStateOf("") }
        // Searches that led to an opened result, newest first, one per line in preferences.
        var recentSearches by remember {
            mutableStateOf(preferences.getString("recentSearches", null).orEmpty().lines().filter { it.isNotBlank() })
        }
        fun saveRecentSearches(values: List<String>) {
            recentSearches = values
            preferences.edit().putString("recentSearches", values.joinToString("\n")).apply()
        }
        // The reader position search was opened from, restored when search is closed.
        var searchReturn by rememberSaveable { mutableStateOf<String?>(null) }
        var searchReturnHighlight by rememberSaveable { mutableStateOf(false) }
        // Normalizing all 6,236 ayat takes a moment, so the search index is built once in the background.
        val search by produceState<QuranSearch?>(null, quran) {
            quran?.let { value = withContext(Dispatchers.Default) { QuranSearch(it.surahs, it.verses) } }
        }
        fun closeSearch() {
            searching = false
            val key = searchReturn?.let(VerseKey::parse) ?: return
            searchReturn = null
            val content = quran ?: return
            chapter = key.surah
            startAyah = key.ayah
            pageIndex = content.pageIndex(key)
            showAyahHighlight = searchReturnHighlight
            saveReadingPosition(key, searchReturnHighlight)
        }
        BackHandler(searching && chapter == 0) { closeSearch() }
        var largeText by rememberSaveable { mutableStateOf(preferences.getBoolean("largeText", false)) }
        var zoom by rememberSaveable { mutableFloatStateOf(preferences.getFloat("zoom", 1.5f)) }
        // Save the pinch size once the fingers settle rather than on every frame.
        LaunchedEffect(zoom) {
            delay(400)
            preferences.edit().putFloat("zoom", zoom).apply()
        }
        var showSources by rememberSaveable { mutableStateOf(false) }
        var showDownloads by rememberSaveable { mutableStateOf(false) }
        var showSettings by rememberSaveable { mutableStateOf(false) }
        var showLegend by rememberSaveable { mutableStateOf(false) }
        val hints = rememberReaderHints(preferences)
        val hasWords = remember { MadaniPage.hasPages(assets) }
        var reciter by rememberSaveable {
            mutableStateOf(Reciter.entries.firstOrNull { it.name == preferences.getString("reciter", null) } ?: Reciter.ALAFASY)
        }
        fun changeReciter(value: Reciter) {
            reciter = value
            preferences.edit().putString("reciter", value.name).apply()
        }
        // Recitation's few messages, such as a failed microphone, show as a toast since the reader has no snackbar.
        fun tell(message: Int, vararg args: Any) = Toast.makeText(this@MainActivity, getString(message, *args), Toast.LENGTH_SHORT).show()
        fun startReciting(content: Quran, from: WordRef) {
            recitation.start(
                content, from,
                revealed = { revealedWords },
                apply = { shown, marks ->
                    revealedWords = shown
                    if (marks.isNotEmpty()) {
                        wordMarks = wordMarks + marks
                        // Spoken only with a screen reader on, so it doesn't talk over the reciter.
                        marks.forEach { (word, mark) ->
                            val spelling = recitationWords(content, word).firstOrNull()?.text.orEmpty()
                            val label = if (mark == WordMark.Wrong) R.string.recite_word_wrong else R.string.recite_word_missed
                            @Suppress("DEPRECATION")
                            view.announceForAccessibility(getString(label, spelling))
                        }
                    }
                },
                onMessage = { tell(it) }
            )
        }
        var studyOptions by remember {
            mutableStateOf(StudyOptions(
                display = StudyDisplay.entries.firstOrNull { it.name == preferences.getString("studyDisplay", null) }
                    ?: StudyDisplay.Tafseer,
                tafseer = Edition.tafseers.firstOrNull { it.key == preferences.getString("tafseerEdition", null) }
                    ?: Edition.MUYASSAR,
                translation = Edition.translations.firstOrNull { it.key == preferences.getString("translationEdition", null) }
                    ?: Edition.ROWWAD,
                tafseerBeneath = preferences.getBoolean("studyTafseerBeneath", false),
                textScale = preferences.getFloat("studyTextScale", 1f).coerceIn(MinStudyTextScale, MaxStudyTextScale)
            ))
        }
        // Save the study text size once a pinch settles rather than on every frame.
        LaunchedEffect(studyOptions.textScale) {
            delay(400)
            preferences.edit().putFloat("studyTextScale", studyOptions.textScale).apply()
        }
        fun updateStudyOptions(options: StudyOptions) {
            studyOptions = options
            preferences.edit().putString("studyDisplay", options.display.name)
                .putString("tafseerEdition", options.tafseer.key)
                .putString("translationEdition", options.translation.key)
                .putBoolean("studyTafseerBeneath", options.tafseerBeneath)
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
        // The surah list opens scrolled to the surah last read.
        var revealSurah by rememberSaveable { mutableIntStateOf(preferences.getInt("surah", 0)) }
        // Tapping the surah name on a page opens the surah grid over it.
        var surahPanel by rememberSaveable { mutableStateOf(false) }
        fun leaveReader() {
            when {
                repeatSurah != 0 -> repeatSurah = 0
                study -> study = false
                else -> chapter = 0
            }
        }
        BackHandler(chapter != 0) { leaveReader() }
        fun endPractice() {
            hideWording = false
            revealedWords = emptySet()
            wordMarks = emptyMap()
            recitation.release()
        }
        // Back leaves practice before it leaves the page.
        BackHandler(hideWording && chapter != 0 && !study) { endPractice() }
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

        val fixedReader = surah != null && !study && !ayahMode
        val repeatChapter = content?.surahs?.getOrNull(repeatSurah - 1)
        val repeatMessage = repeatChapter?.let {
            if (repeatError) {
                stringResource(R.string.repeat_invalid, arabicNumber(repeatAyah))
            } else {
                stringResource(R.string.repeat_range, arabicNumber(repeatAyah), it.arabic)
            }
        }
        val cancelRepeat = { repeatSurah = 0 }
        // The reader's actions. The row is for finding a place in the mushaf, so recall practice starts from an
        // ayah's sheet and ends from its own bar, and everything set once lives in the settings sheet.
        val readerActions: @Composable RowScope.() -> Unit = {
            IconButton(onClick = {
                searchReturn = VerseKey(chapter, startAyah).toString()
                searchReturnHighlight = showAyahHighlight
                searching = true
                repeatSurah = 0
                chapter = 0
            }) {
                Icon(PlayerIcons.Search, contentDescription = stringResource(R.string.search), tint = MushafGold)
            }
            SettingsButton(MushafGold) { showSettings = true }
        }

        // The surah grid slides over the reader from the reading side, from the surah name or the screen edge.
        SurahPanelHost(
            content,
            open = surahPanel && surah != null,
            onOpenChange = { surahPanel = it },
            edgeEnabled = surah != null && !study && !searching,
            savedAyah = content?.let(::savedReadingPosition),
            currentSurah = surah?.number,
            onOpen = { key ->
                repeatSurah = 0
                val resumeHighlight = key == content?.let(::savedReadingPosition) &&
                    preferences.getBoolean("highlightReadingPosition", false)
                open(key, highlight = resumeHighlight)
                jumpToken++
            }
        ) {
            Scaffold(
                topBar = {
                    // The mushaf and ayah readers draw their own single row, so only the index and study get an app bar.
                    if (chapter == 0 || study) {
                        TopAppBar(
                            title = { Text(surah?.arabic ?: stringResource(R.string.app_name)) },
                            navigationIcon = {
                                if (study) {
                                    IconButton(onClick = { leaveReader() }) {
                                        Icon(PlayerIcons.Back, contentDescription = stringResource(R.string.back_to_page))
                                    }
                                }
                            },
                            actions = {
                                if (chapter == 0) {
                                    IconButton(onClick = { if (searching) closeSearch() else searching = true }) {
                                        Icon(
                                            if (searching) PlayerIcons.Close else PlayerIcons.Search,
                                            contentDescription = if (searching) stringResource(R.string.close_search) else stringResource(R.string.search)
                                        )
                                    }
                                }
                                if (study) StudyZoomButtons(studyOptions, ::updateStudyOptions, MaterialTheme.colorScheme.onSurface)
                                SettingsButton(MaterialTheme.colorScheme.onSurface) { showSettings = true }
                            }
                        )
                    }
                },
                bottomBar = {
                    val title = audioTitle
                    val error = audioError
                    val showPlayer = title != null || error != null
                    val playerControls: @Composable RowScope.() -> Unit = {
                        if (error != null) {
                            // Dismiss stops and clears the failed queue, so no stale title or Play stays behind.
                            AudioErrorControls(error.message, if (error.retryable) ::retryPlayback else null, ::stopPlayback)
                        } else {
                            PlayerTitle(
                                title.orEmpty(), audioReciter, audioRange.takeIf { isRepeating },
                                onReciter = { value ->
                                    changeReciter(value)
                                    if (value != audioReciter) switchReciter(value)
                                },
                                Modifier.weight(1f).clickable(
                                    enabled = recitingAyah != null,
                                    onClickLabel = stringResource(R.string.jump_to_recitation)
                                ) { jumpToReciter() }
                            )
                            Box {
                                var choosingSpeed by remember { mutableStateOf(false) }
                                val speedDescription = stringResource(R.string.playback_speed, speedLabel(speed))
                                TextButton(
                                    onClick = { choosingSpeed = true },
                                    modifier = Modifier.semantics { contentDescription = speedDescription }
                                ) { SpeedText(speed) }
                                DropdownMenu(expanded = choosingSpeed, onDismissRequest = { choosingSpeed = false }) {
                                    listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f).forEach { option ->
                                        CheckedMenuItem(text = { SpeedText(option) }, selected = option == speed) {
                                            changeSpeed(option)
                                            choosingSpeed = false
                                        }
                                    }
                                }
                            }
                            // Transport controls keep their left-to-right order in an RTL layout, like the skip icons
                            // themselves: previous on the left, next on the right.
                            val transport = IconButtonDefaults.iconButtonColors(contentColor = MaterialTheme.colorScheme.primary)
                            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                Row {
                                    IconButton(onClick = ::previousAyah, enabled = hasPreviousAyah, colors = transport) {
                                        Icon(PlayerIcons.SkipPrevious, contentDescription = stringResource(R.string.previous_ayah))
                                    }
                                    IconButton(
                                        onClick = { if (isPlaying) controller?.pause() else controller?.play() },
                                        colors = transport
                                    ) {
                                        Icon(
                                            if (isPlaying) PlayerIcons.Pause else PlayerIcons.Play,
                                            contentDescription = if (isPlaying) stringResource(R.string.pause) else stringResource(R.string.resume)
                                        )
                                    }
                                    IconButton(
                                        onClick = { controller?.seekToNextMediaItem() },
                                        enabled = hasNextAyah,
                                        colors = transport
                                    ) {
                                        Icon(PlayerIcons.SkipNext, contentDescription = stringResource(R.string.next_ayah))
                                    }
                                }
                            }
                            IconButton(onClick = ::stopPlayback) {
                                Icon(
                                    PlayerIcons.Stop,
                                    contentDescription = if (isRepeating) stringResource(R.string.stop_repeat) else stringResource(R.string.stop),
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                    when {
                        fixedReader -> ReaderFooter(
                            repeatMessage, cancelRepeat, playerControls.takeIf { showPlayer },
                            hint = stringResource(R.string.hint_word_meaning).takeIf { hasWords && !hints.wordMeaningSeen },
                            onHintDismissed = hints::learnedWordMeaning,
                            // The practice controls are as tall as this slot and take its place.
                            practicing = hideWording
                        )
                        // Outside the mushaf reader the bar is as tall as the reader's slot rather than the default 80dp.
                        showPlayer -> BottomAppBar(
                            modifier = Modifier.height(
                                playerSlotHeight() +
                                    BottomAppBarDefaults.windowInsets.asPaddingValues().calculateBottomPadding()
                            ),
                            contentPadding = PaddingValues(0.dp),
                            content = playerControls
                        )
                    }
                }
            ) { insets ->
                Column(Modifier.fillMaxSize().padding(insets)) {
                    if (!fixedReader && repeatMessage != null) {
                        RepeatPrompt(repeatMessage, cancelRepeat)
                    }
                    when {
                        loadError -> Text(stringResource(R.string.quran_load_error), Modifier.padding(24.dp))
                        content == null -> CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
                        surah == null && searching -> SearchScreen(
                            content,
                            search,
                            query,
                            onQuery = { query = it },
                            recent = recentSearches,
                            onRemoveRecent = { text -> saveRecentSearches(recentSearches - text) },
                            onClearRecent = { saveRecentSearches(emptyList()) },
                            onOpen = { key ->
                                saveRecentSearches(addRecentSearch(recentSearches, query))
                                open(key, highlight = true)
                                // Highlight the result even at the top of a page, and rebuild the reader so it lands
                                // there. Large text scrolls to the highlighted ayah.
                                jumpToken++
                            }
                        )
                        surah == null -> {
                            val savedAyah = savedReadingPosition(content)
                            QuranIndex(
                                content, tab, { tab = it }, surahGrid, if (tab == 1) juzList else bookmarkList,
                                bookmarkKeys, savedAyah, revealSurah,
                                onRevealed = { revealSurah = 0 },
                                onOpen = { key ->
                                    val resumeHighlight = key == savedAyah &&
                                        preferences.getBoolean("highlightReadingPosition", false)
                                    open(key, highlight = tab == 2 || resumeHighlight)
                                },
                                onToggleBookmark = ::toggleBookmark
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
                                recitingAyah = recitingAyah,
                                tajweed = showTajweed && content.hasTajweed,
                                choosingRange = repeatSurah != 0,
                                onAyahShown = { key ->
                                    if (key != VerseKey(chapter, startAyah)) {
                                        open(key, highlight = true)
                                    }
                                },
                                onAyah = ::selectAyah,
                                onSurahIndex = { surahPanel = true }
                            ) {
                                // The page reader's actions, plus the options of the ayah on screen.
                                ReaderBar(onBack = { leaveReader() }) {
                                    Spacer(Modifier.weight(1f))
                                    IconButton(onClick = { selectAyah(VerseKey(chapter, startAyah)) }) {
                                        Icon(PlayerIcons.More, stringResource(R.string.open_ayah_options), tint = MushafGold)
                                    }
                                    readerActions()
                                }
                            } }
                        }
                        !study -> key(jumpToken) { MushafReader(
                            content,
                            pageIndex,
                            when {
                                repeatSurah != 0 -> VerseKey(repeatSurah, repeatAyah)
                                showAyahHighlight -> VerseKey(chapter, startAyah)
                                else -> recitingAyah
                            },
                            // While reciting from memory, the page turns with the reciter like it does with audio.
                            followAyah = (recitation.currentAyah ?: recitingAyah).takeIf { readerForeground },
                            shadedPassages = if (showPassages) content.shadedPassages.orEmpty() else emptySet(),
                            tajweed = showTajweed && content.hasTajweed,
                            onPage = { index ->
                                if (index != pageIndex) {
                                    val first = content.pages[index].first().key
                                    open(first)
                                }
                            },
                            onAyah = ::selectAyah,
                            onSurahIndex = { surahPanel = true },
                            zoom = if (largeText) zoom else null,
                            onZoom = { change -> zoom = (zoom * change).coerceIn(MinZoom, MaxZoom) },
                            onWord = hints::learnedWordMeaning,
                            onBack = { leaveReader() },
                            recall = if (hideWording) {
                                RecallPractice(
                                    revealedWords,
                                    tapReveals = repeatSurah == 0,
                                    marks = wordMarks,
                                    startAyah = VerseKey(chapter, startAyah),
                                    onExit = ::endPractice,
                                    onSelectStart = { key ->
                                        chapter = key.surah
                                        startAyah = key.ayah
                                        showAyahHighlight = true
                                        saveReadingPosition(key, highlight = true)
                                        val from = recitationWords(content, WordRef(key, 1)).firstOrNull { it.ref !in revealedWords }?.ref
                                        val micAllowed = ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.RECORD_AUDIO) ==
                                            PackageManager.PERMISSION_GRANTED
                                        when {
                                            from == null -> Unit
                                            recitation.state != RecitationState.Idle -> recitation.retarget(content, from)
                                            recitation.available && micAllowed -> startReciting(content, from)
                                            else -> tell(R.string.recite_start_here, arabicNumber(key.ayah))
                                        }
                                    },
                                    recitation = if (recitation.available) RecitationControls(
                                        recitation.state,
                                        onStart = { from -> startReciting(content, from) },
                                        onStop = recitation::stop,
                                        onDenied = { tell(R.string.mic_denied) },
                                        debug = recitation.debugLog.takeIf { showRecitationDebug },
                                        onCloseDebug = { changeRecitationDebug(false) }
                                    ) else null,
                                    onPrompt = { words ->
                                        wordMarks = wordMarks + words.associateWith { WordMark.Prompted }
                                        recitation.notePrompted(words.size)
                                    }
                                ) { revealedWords = it }
                            } else {
                                null
                            },
                            actions = readerActions
                        ) }
                        else -> key(surah.number, startAyah) {
                            val verses = content.verses.getValue(surah.number)
                            Reader(
                                surah, verses, startAyah,
                                page = { content.pageIndex(it) + 1 },
                                tajweed = showTajweed && content.hasTajweed,
                                studyOptions, ::updateStudyOptions, bookmarkKeys,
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
        }
        // Listen only while the page view is open and visible.
        val reciteHere = hideWording && appVisible && content != null && surah != null && !study && !ayahMode && !searching
        LaunchedEffect(reciteHere) { if (!reciteHere) recitation.stop() }
        recitation.summary?.let { summary -> RecitationSummaryDialog(summary) { recitation.summary = null } }
        if (showAyahSheet && content != null && surah != null) {
            val verse = content.verses.getValue(surah.number)[startAyah - 1]
            AyahSheet(
                surah, verse, content.pageIndex(verse.key) + 1, showTajweed,
                verse.key.toString() in bookmarkKeys, studyOptions, ::updateStudyOptions,
                onDismiss = { showAyahSheet = false },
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
                },
                // Practice hides the page view's words, so the ayah-by-ayah landscape reader doesn't offer it.
                onPractice = if (ayahMode) null else { ->
                    showAyahSheet = false
                    // Each practice starts with every word hidden, from this ayah.
                    revealedWords = emptySet()
                    wordMarks = emptyMap()
                    hideWording = true
                }
            )
        }
        if (showSettings) {
            SettingsSheet(
                dark = darkTheme,
                onDark = ::changeTheme,
                largeText = largeText,
                onLargeText = {
                    largeText = it
                    preferences.edit().putBoolean("largeText", it).apply()
                },
                tajweed = showTajweed.takeIf { content?.hasTajweed == true },
                onTajweed = {
                    showTajweed = it
                    preferences.edit().putBoolean("tajweed", it).apply()
                },
                onTajweedLegend = { showLegend = true },
                passages = showPassages.takeIf { content?.shadedPassages != null },
                onPassages = {
                    showPassages = it
                    preferences.edit().putBoolean("thematicShading", it).apply()
                },
                recitationDebug = showRecitationDebug.takeIf { recitation.available },
                onRecitationDebug = changeRecitationDebug,
                reciter = reciter,
                onReciter = ::changeReciter,
                onSources = { showSources = true },
                onDownloads = {
                    showSettings = false
                    showDownloads = true
                },
                onDismiss = { showSettings = false }
            )
        }
        if (showLegend) TajweedLegendDialog { showLegend = false }
        if (showSources) SourcesDialog { showSources = false }
        if (showDownloads && content != null) DownloadsScreen(content.surahs) { showDownloads = false }
    }
}

private class AudioError(val message: String, val retryable: Boolean = false)

/**
 * The mushaf reader's bottom slot. It keeps one height whether it is idle, shows the player, or asks for the
 * end of a repeat range, so the page above never reflows. Choosing a repeat range takes the slot from the
 * player until the range is chosen or cancelled. An idle slot can carry a one-time [hint], which keeps hints
 * off the page itself.
 */
@Composable
private fun ReaderFooter(
    repeatMessage: String?,
    onCancelRepeat: () -> Unit,
    playerControls: (@Composable RowScope.() -> Unit)?,
    hint: String?,
    onHintDismissed: () -> Unit,
    practicing: Boolean
) {
    // During recall practice an idle slot gives its room to the practice controls, which are the same height,
    // so starting and ending practice never resizes the page.
    val yielded = practicing && repeatMessage == null && playerControls == null
    Box(
        Modifier.fillMaxWidth().background(MushafPaper)
            .windowInsetsPadding(BottomAppBarDefaults.windowInsets)
            .height(if (yielded) 0.dp else playerSlotHeight())
    ) {
        when {
            repeatMessage != null -> RepeatPrompt(repeatMessage, onCancelRepeat, Modifier.fillMaxSize())
            playerControls != null -> BottomAppBar(
                modifier = Modifier.fillMaxSize(),
                windowInsets = WindowInsets(0, 0, 0, 0),
                contentPadding = PaddingValues(0.dp),
                content = playerControls
            )
            hint != null && !yielded -> Row(
                Modifier.fillMaxSize().padding(start = 16.dp).semantics { liveRegion = LiveRegionMode.Polite },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    hint, Modifier.weight(1f),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium
                )
                TextButton(onClick = onHintDismissed) { Text(stringResource(R.string.hint_got_it)) }
            }
        }
    }
}

/** Room for two lines of body text, as the repeat prompt, audio errors and player title wrap, and a touch target. */
@Composable
internal fun playerSlotHeight(): Dp {
    val lineHeight = MaterialTheme.typography.bodyLarge.lineHeight
    return with(LocalDensity.current) { maxOf(ReaderControlSize, lineHeight.toDp() * 2) } + 8.dp
}

/**
 * The ayah being recited, over the reciter's name and, while a range repeats, a repeat icon with the range.
 * Both lines start on the reading side.
 */
@Composable
private fun PlayerTitle(
    title: String,
    reciter: Reciter?,
    repeatRange: IntRange?,
    onReciter: (Reciter) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier.heightIn(min = ReaderControlSize).padding(start = 16.dp, end = 4.dp),
        verticalArrangement = Arrangement.Center
    ) {
        Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
        val details = MaterialTheme.typography.bodySmall
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (reciter != null) {
                // The reciter's name opens the list of reciters, with a chevron to show it can be changed.
                var choosing by remember { mutableStateOf(false) }
                val description = stringResource(R.string.current_choice, stringResource(R.string.reciter), stringResource(reciter.label))
                val changeLabel = stringResource(R.string.change_reciter)
                Box(Modifier.weight(1f, fill = false)) {
                    Row(
                        Modifier.clip(MaterialTheme.shapes.small)
                            .clickable(role = Role.Button, onClickLabel = changeLabel) { choosing = true }
                            .semantics { contentDescription = description }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            stringResource(reciter.shortLabel),
                            Modifier.weight(1f, fill = false).clearAndSetSemantics {},
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = details
                        )
                        val size = with(LocalDensity.current) { details.lineHeight.toDp() }
                        Icon(
                            PlayerIcons.ExpandMore, contentDescription = null, Modifier.size(size),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    DropdownMenu(expanded = choosing, onDismissRequest = { choosing = false }) {
                        Reciter.entries.forEach { option ->
                            CheckedMenuItem(text = { Text(stringResource(option.label)) }, selected = option == reciter) {
                                choosing = false
                                onReciter(option)
                            }
                        }
                    }
                }
            }
            if (repeatRange != null) {
                val range = ayahRangeLabel(repeatRange.first, repeatRange.last)
                val description = if (repeatRange.first == repeatRange.last) stringResource(R.string.repeat_active_ayah, range)
                    else stringResource(R.string.repeat_active, range)
                Row(
                    Modifier.padding(start = if (reciter != null) 8.dp else 0.dp)
                        .clearAndSetSemantics { contentDescription = description },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val size = with(LocalDensity.current) { details.lineHeight.toDp() }
                    Icon(PlayerIcons.Repeat, contentDescription = null, Modifier.size(size), tint = MaterialTheme.colorScheme.primary)
                    Text(
                        range,
                        Modifier.padding(start = 4.dp),
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        style = details
                    )
                }
            }
        }
    }
}

@Composable
private fun RepeatPrompt(message: String, onCancel: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().padding(start = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        key(message) {
            Text(message, Modifier.weight(1f).verticalScroll(rememberScrollState()))
        }
        TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) }
    }
}

private fun speedLabel(value: Float): String {
    val number = if (value % 1f == 0f) value.toInt().toString() else value.toString()
    return arabicDigits(number.replace('.', '٫')) + "×"
}

@Composable
private fun SpeedText(value: Float) {
    Text(speedLabel(value), style = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr))
}
