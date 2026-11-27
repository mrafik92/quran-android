package io.github.mrafik92.quran

import android.animation.ValueAnimator
import android.content.ComponentName
import android.content.Context
import android.content.res.Configuration
import android.graphics.Color as AndroidColor
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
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
    private var audioTitle by mutableStateOf<String?>(null)
    private var audioReciter by mutableStateOf<Reciter?>(null)
    private var audioRange by mutableStateOf<IntRange?>(null)
    private var recitingAyah by mutableStateOf<VerseKey?>(null)
    private var speed by mutableFloatStateOf(1f)
    private var darkTheme by mutableStateOf(false)
    private var readerForeground by mutableStateOf(false)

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
        recitingAyah = player.currentMediaItem?.mediaId?.let(VerseKey::parse)?.takeIf { active }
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
    private fun ThemeToggle(tint: Color, onToggled: (Boolean) -> Unit = {}) {
        IconButton(onClick = {
            darkTheme = !darkTheme
            preferences.edit().putBoolean("darkTheme", darkTheme).apply()
            applyWindowTheme()
            onToggled(darkTheme)
        }) {
            Icon(
                if (darkTheme) PlayerIcons.Sun else PlayerIcons.Moon,
                contentDescription = if (darkTheme) stringResource(R.string.light_theme) else stringResource(R.string.dark_theme),
                tint = tint
            )
        }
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
        val surahList = rememberLazyListState()
        val juzList = rememberLazyListState()
        val bookmarkList = rememberLazyListState()
        var showPassages by rememberSaveable { mutableStateOf(preferences.getBoolean("thematicShading", true)) }
        var showTajweed by rememberSaveable { mutableStateOf(preferences.getBoolean("tajweed", true)) }
        var searching by rememberSaveable { mutableStateOf(false) }
        var query by rememberSaveable { mutableStateOf("") }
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
        val notices = rememberReaderNotices(preferences)
        var reciter by rememberSaveable { mutableStateOf(Reciter.ALAFASY) }
        var studyOptions by remember {
            mutableStateOf(StudyOptions(
                display = StudyDisplay.entries.firstOrNull { it.name == preferences.getString("studyDisplay", null) }
                    ?: StudyDisplay.Tafseer,
                tafseer = Edition.tafseers.firstOrNull { it.key == preferences.getString("tafseerEdition", null) }
                    ?: Edition.MUYASSAR,
                translation = Edition.translations.firstOrNull { it.key == preferences.getString("translationEdition", null) }
                    ?: Edition.ROWWAD,
                tafseerBeneath = preferences.getBoolean("studyTafseerBeneath", false)
            ))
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
        // Tapping the surah name on a page returns to the surah list, scrolled to that surah.
        var revealSurah by rememberSaveable { mutableIntStateOf(preferences.getInt("surah", 0)) }
        fun openSurahIndex(number: Int) {
            notices.learned(ReaderHint.SurahName)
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

        Scaffold(
            topBar = {
                if (ayahMode) {
                    // Full screen: the ayah alone, with the player bar while audio is loaded.
                } else if (chapter != 0 && !study) {
                    val hasTajweed = content?.hasTajweed == true
                    val hasPassages = content?.shadedPassages != null
                    val actionCount = 3 + listOf(hasTajweed, hasPassages).count { it }
                    ReaderToolbar(actionCount, onIndex = { leaveReader() }) {
                        ReaderToggle(largeText, PlayerIcons.Zoom, stringResource(R.string.large_text)) {
                            largeText = it
                            preferences.edit().putBoolean("largeText", it).apply()
                            // The first time, the pinch hint says more than the confirmation would.
                            if (!it || ReaderHint.Pinch in notices.dismissed) {
                                notices.confirm(getString(if (it) R.string.large_text_on else R.string.large_text_off))
                            }
                        }
                        if (hasTajweed) {
                            TajweedToggle(showTajweed, onLegend = { notices.learned(ReaderHint.TajweedKey) }) {
                                showTajweed = it
                                preferences.edit().putBoolean("tajweed", it).apply()
                                if (it) {
                                    notices.confirm(getString(R.string.tajweed_on), getString(R.string.tajweed_legend_short)) {
                                        notices.showLegend = true
                                    }
                                } else {
                                    notices.confirm(getString(R.string.tajweed_off))
                                }
                            }
                        }
                        if (hasPassages) {
                            ReaderToggle(showPassages, PlayerIcons.Passages, stringResource(R.string.passages)) {
                                showPassages = it
                                preferences.edit().putBoolean("thematicShading", it).apply()
                                notices.confirm(getString(if (it) R.string.passages_on else R.string.passages_off))
                            }
                        }
                        ThemeToggle(MushafGold) {
                            notices.confirm(getString(if (it) R.string.dark_theme_on else R.string.light_theme_on))
                        }
                        IconButton(onClick = {
                            searchReturn = VerseKey(chapter, startAyah).toString()
                            searchReturnHighlight = showAyahHighlight
                            searching = true
                            repeatSurah = 0
                            chapter = 0
                        }) {
                            Icon(PlayerIcons.Search, contentDescription = stringResource(R.string.search), tint = MushafGold)
                        }
                    }
                } else {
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
                            if (study) ThemeToggle(MaterialTheme.colorScheme.onSurface)
                            if (chapter == 0) {
                                IconButton(onClick = { if (searching) closeSearch() else searching = true }) {
                                    Icon(
                                        if (searching) PlayerIcons.Close else PlayerIcons.Search,
                                        contentDescription = if (searching) stringResource(R.string.close_search) else stringResource(R.string.search)
                                    )
                                }
                                ThemeToggle(MaterialTheme.colorScheme.onSurface)
                                TextButton(onClick = { showSources = true }) { Text(stringResource(R.string.sources)) }
                            }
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
                        IconButton(onClick = { if (isPlaying) controller?.pause() else controller?.play() }) {
                            Icon(
                                if (isPlaying) PlayerIcons.Pause else PlayerIcons.Play,
                                contentDescription = if (isPlaying) stringResource(R.string.pause) else stringResource(R.string.resume),
                                tint = MaterialTheme.colorScheme.primary
                            )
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
                    fixedReader -> ReaderFooter(repeatMessage, cancelRepeat, playerControls.takeIf { showPlayer })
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
                            onSurahIndex = ::openSurahIndex
                        ) {
                            // The portrait toolbar's actions that apply to a single ayah, plus its options sheet.
                            // Large text and passage shading only change the page view, so they stay there.
                            val hasTajweed = content.hasTajweed
                            ReaderToolbar(if (hasTajweed) 4 else 3, onIndex = { leaveReader() }) {
                                IconButton(onClick = { selectAyah(VerseKey(chapter, startAyah)) }) {
                                    Icon(PlayerIcons.More, stringResource(R.string.open_ayah_options), tint = MushafGold)
                                }
                                if (hasTajweed) {
                                    TajweedToggle(showTajweed) {
                                        showTajweed = it
                                        preferences.edit().putBoolean("tajweed", it).apply()
                                    }
                                }
                                ThemeToggle(MushafGold)
                                IconButton(onClick = {
                                    searching = true
                                    repeatSurah = 0
                                    chapter = 0
                                }) {
                                    Icon(PlayerIcons.Search, contentDescription = stringResource(R.string.search), tint = MushafGold)
                                }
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
                        onZoom = { change ->
                            zoom = (zoom * change).coerceIn(MinZoom, MaxZoom)
                            notices.learned(ReaderHint.Pinch, pageIndex)
                        }
                    ) { ReaderMessages(notices, pageIndex, largeText, content.hasTajweed) } }
                    else -> key(surah.number, startAyah) {
                        val verses = content.verses.getValue(surah.number)
                        Reader(
                            surah, verses, startAyah,
                            page = { content.pageIndex(it) + 1 },
                            tajweed = showTajweed && content.hasTajweed,
                            reciter, studyOptions, ::updateStudyOptions, bookmarkKeys,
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

private val ReaderControlSize = 48.dp

private class AudioError(val message: String, val retryable: Boolean = false)

/**
 * The mushaf reader's bottom slot. It keeps one height whether it is idle, shows the player, or asks for the
 * end of a repeat range, so the page above never reflows. Choosing a repeat range takes the slot from the
 * player until the range is chosen or cancelled.
 */
@Composable
private fun ReaderFooter(
    repeatMessage: String?,
    onCancelRepeat: () -> Unit,
    playerControls: (@Composable RowScope.() -> Unit)?
) {
    Box(
        Modifier.fillMaxWidth().background(MushafPaper)
            .windowInsetsPadding(BottomAppBarDefaults.windowInsets)
            .height(playerSlotHeight())
    ) {
        when {
            repeatMessage != null -> RepeatPrompt(repeatMessage, onCancelRepeat, Modifier.fillMaxSize())
            playerControls != null -> BottomAppBar(
                modifier = Modifier.fillMaxSize(),
                windowInsets = WindowInsets(0, 0, 0, 0),
                contentPadding = PaddingValues(0.dp),
                content = playerControls
            )
        }
    }
}

/** Room for two lines of body text, as the repeat prompt, audio errors and player title wrap, and a touch target. */
@Composable
private fun playerSlotHeight(): Dp {
    val lineHeight = MaterialTheme.typography.bodyLarge.lineHeight
    return with(LocalDensity.current) { maxOf(ReaderControlSize, lineHeight.toDp() * 2) } + 8.dp
}

/**
 * The ayah being recited, over the reciter's name and, while a range repeats, a repeat icon with the range.
 * Both lines start on the reading side.
 */
@Composable
private fun PlayerTitle(title: String, reciter: Reciter?, repeatRange: IntRange?, modifier: Modifier = Modifier) {
    Column(
        modifier.heightIn(min = ReaderControlSize).padding(start = 16.dp, end = 4.dp),
        verticalArrangement = Arrangement.Center
    ) {
        Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
        val details = MaterialTheme.typography.bodySmall
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (reciter != null) {
                val fullName = stringResource(reciter.label)
                Text(
                    stringResource(reciter.shortLabel),
                    Modifier.weight(1f, fill = false).semantics { contentDescription = fullName },
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = details
                )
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReaderToolbar(actionCount: Int, onIndex: () -> Unit, actions: @Composable () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth().background(MushafPaper).statusBarsPadding()) {
        val minimumRowWidth = ReaderControlSize * (actionCount + 1)
        val compact = maxWidth < minimumRowWidth + 48.dp
        val indexButton: @Composable () -> Unit = {
            TextButton(
                onClick = onIndex,
                modifier = Modifier.widthIn(min = ReaderControlSize),
                contentPadding = if (compact) PaddingValues(horizontal = 4.dp, vertical = 8.dp)
                    else ButtonDefaults.TextButtonContentPadding
            ) {
                Text(
                    stringResource(R.string.index),
                    color = MushafGold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (maxWidth >= minimumRowWidth) {
            Row(
                Modifier.fillMaxWidth().padding(end = if (compact) 0.dp else 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Measure the icons first. The index button can take up the remaining width.
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) { indexButton() }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(if (compact) 0.dp else 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) { actions() }
            }
        } else {
            FlowRow(Modifier.fillMaxWidth(), itemVerticalAlignment = Alignment.CenterVertically) {
                indexButton()
                actions()
            }
        }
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
