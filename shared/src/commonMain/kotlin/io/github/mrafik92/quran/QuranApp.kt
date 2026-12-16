package io.github.mrafik92.quran

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

/**
 * The whole app, the same on every platform: the opening, then the index, the mushaf and ayah readers, the
 * study view, search, the player and every sheet and dialog. The host gives it the [platform]'s services, the
 * saved [settings], the Quran once [quran] has loaded (or [loadError]), and the window's state. It owns the
 * window's look: [darkTheme] is the host's, which applies it to the system bars, and [onDarkTheme] reports a
 * change, already saved. [visible] is whether the app can be seen at all, and recitation from memory stops when
 * it can't. [foreground] is whether it has focus, and the page follows the reciter only then. [animateOpening]
 * plays the opening animation before the index.
 */
@Composable
fun QuranApp(
    platform: QuranPlatform,
    settings: ReaderSettings,
    quran: Quran?,
    loadError: Boolean,
    animateOpening: Boolean,
    darkTheme: Boolean,
    onDarkTheme: (Boolean) -> Unit,
    visible: Boolean,
    foreground: Boolean
) {
    val palette = if (darkTheme) DarkMushaf else LightMushaf
    CompositionLocalProvider(LocalMushafPalette provides palette, LocalQuranPlatform provides platform) {
        MaterialTheme(colorScheme = appColorScheme(palette), typography = AppTypography) {
            var animating by remember { mutableStateOf(animateOpening) }
            if (!loadError && (animating || quran == null)) {
                QuranOpening(animate = animating, onFinished = { animating = false })
            } else {
                App(platform, settings, quran, loadError, darkTheme, onDarkTheme, visible, foreground)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun App(
    platform: QuranPlatform,
    settings: ReaderSettings,
    quran: Quran?,
    loadError: Boolean,
    darkTheme: Boolean,
    onDarkTheme: (Boolean) -> Unit,
    visible: Boolean,
    foreground: Boolean
) {
    fun savedReadingPosition(quran: Quran): VerseKey? =
        quran.verses[settings.savedSurah]?.getOrNull(settings.savedAyah - 1)?.key
    fun saveReadingPosition(key: VerseKey, highlight: Boolean) = settings.saveReadingPosition(key, highlight)
    fun play(reciter: Reciter, surah: Surah, range: IntRange, repeat: Boolean) =
        platform.player.play(reciter, surah, range, repeat)
    fun changeTheme(dark: Boolean) {
        settings.darkTheme = dark
        onDarkTheme(dark)
    }
    fun changeSpeed(value: Float) {
        platform.player.setSpeed(value)
        settings.playbackSpeed = value
    }
    val audio by platform.player.state.collectAsState()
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
        mutableStateOf(restoredAyah != null && settings.highlightReadingPosition(wasInsidePage))
    }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    // One saved scroll position per index tab, kept while reading and across rotation.
    val surahGrid = rememberLazyListState()
    val juzList = rememberLazyListState()
    val bookmarkList = rememberLazyListState()
    var showPassages by rememberSaveable { mutableStateOf(settings.thematicShading) }
    var showTajweed by rememberSaveable { mutableStateOf(settings.tajweed) }
    // Recall practice lasts the session: reopening the app shows the page rather than blank slots.
    var hideWording by rememberSaveable { mutableStateOf(false) }
    var revealedWords by rememberSaveable(stateSaver = RevealedWordsSaver) { mutableStateOf(emptySet<WordRef>()) }
    var wordMarks by remember { mutableStateOf(emptyMap<WordRef, WordMark>()) }
    val recitationScope = rememberCoroutineScope()
    val recitation = remember { RecitationController(platform, recitationScope) }
    DisposableEffect(recitation) { onDispose { recitation.release() } }
    var showRecitationDebug by rememberSaveable { mutableStateOf(settings.recitationDebug) }
    val changeRecitationDebug = { show: Boolean ->
        showRecitationDebug = show
        settings.recitationDebug = show
    }
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    // Searches that led to an opened result, newest first.
    var recentSearches by remember { mutableStateOf(settings.recentSearches) }
    fun saveRecentSearches(values: List<String>) {
        recentSearches = values
        settings.recentSearches = values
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
    var largeText by rememberSaveable { mutableStateOf(settings.largeText) }
    var zoom by rememberSaveable { mutableFloatStateOf(settings.zoom) }
    // Save the pinch size once the fingers settle rather than on every frame.
    LaunchedEffect(zoom) {
        delay(400)
        settings.zoom = zoom
    }
    var showSources by rememberSaveable { mutableStateOf(false) }
    var showDownloads by rememberSaveable { mutableStateOf(false) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var showLegend by rememberSaveable { mutableStateOf(false) }
    val hints = rememberReaderHints(settings)
    val hasWords = remember { MadaniPage.hasPages(platform.assets) }
    var reciter by rememberSaveable {
        mutableStateOf(Reciter.entries.firstOrNull { it.name == settings.reciter } ?: Reciter.ALAFASY)
    }
    fun changeReciter(value: Reciter) {
        reciter = value
        settings.saveReciter(value.name)
    }
    // Recitation's few messages, such as a failed microphone, show as a toast since the reader has no snackbar.
    val messageScope = rememberCoroutineScope()
    fun tell(message: StringResource, vararg args: Any) {
        messageScope.launch { platform.showMessage(getString(message, *args)) }
    }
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
                        val label = if (mark == WordMark.Wrong) Res.string.recite_word_wrong else Res.string.recite_word_missed
                        messageScope.launch { platform.announce(getString(label, spelling)) }
                    }
                }
            },
            onMessage = { tell(it) }
        )
    }
    var studyOptions by remember {
        mutableStateOf(StudyOptions(
            display = StudyDisplay.entries.firstOrNull { it.name == settings.studyDisplay }
                ?: StudyDisplay.Tafseer,
            tafseer = Edition.tafseers.firstOrNull { it.key == settings.tafseerEdition }
                ?: Edition.MUYASSAR,
            translation = Edition.translations.firstOrNull { it.key == settings.translationEdition }
                ?: Edition.ROWWAD,
            tafseerBeneath = settings.studyTafseerBeneath,
            textScale = settings.studyTextScale.coerceIn(MinStudyTextScale, MaxStudyTextScale)
        ))
    }
    // Save the study text size once a pinch settles rather than on every frame.
    LaunchedEffect(studyOptions.textScale) {
        delay(400)
        settings.studyTextScale = studyOptions.textScale
    }
    fun updateStudyOptions(options: StudyOptions) {
        studyOptions = options
        settings.saveStudyOptions(options.display.name, options.tafseer.key, options.translation.key, options.tafseerBeneath)
    }
    var bookmarkKeys by remember { mutableStateOf(settings.bookmarks) }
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
        val key = audio.recitingAyah ?: return
        repeatSurah = 0
        open(key, highlight = true)
        jumpToken++
    }
    fun toggleBookmark(key: VerseKey) {
        val value = key.toString()
        bookmarkKeys = if (value in bookmarkKeys) bookmarkKeys - value else bookmarkKeys + value
        settings.bookmarks = bookmarkKeys
    }
    // The surah list opens scrolled to the surah last read.
    var revealSurah by rememberSaveable { mutableIntStateOf(settings.savedSurah) }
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
    LaunchedEffect(audio.recitingAyah) {
        if (audio.recitingAyah != null) showAyahHighlight = false
    }
    // Landscape shows the reader one ayah at a time, full screen.
    val landscape = isLandscape()
    val ayahMode = landscape && content != null && surah != null && !study
    LaunchedEffect(ayahMode) { platform.hideSystemBars(ayahMode) }

    val fixedReader = surah != null && !study && !ayahMode
    val repeatChapter = content?.surahs?.getOrNull(repeatSurah - 1)
    val repeatMessage = repeatChapter?.let {
        if (repeatError) {
            stringResource(Res.string.repeat_invalid, arabicNumber(repeatAyah))
        } else {
            stringResource(Res.string.repeat_range, arabicNumber(repeatAyah), it.arabic)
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
            Icon(PlayerIcons.Search, contentDescription = stringResource(Res.string.search), tint = MushafGold)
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
                settings.highlightReadingPosition(false)
            open(key, highlight = resumeHighlight)
            jumpToken++
        }
    ) {
        Scaffold(
            topBar = {
                // The mushaf and ayah readers draw their own single row, so only the index and study get an app bar.
                if (chapter == 0 || study) {
                    TopAppBar(
                        title = { Text(surah?.arabic ?: stringResource(Res.string.app_name)) },
                        navigationIcon = {
                            if (study) {
                                IconButton(onClick = { leaveReader() }) {
                                    Icon(PlayerIcons.Back, contentDescription = stringResource(Res.string.back_to_page))
                                }
                            }
                        },
                        actions = {
                            if (chapter == 0) {
                                IconButton(onClick = { if (searching) closeSearch() else searching = true }) {
                                    Icon(
                                        if (searching) PlayerIcons.Close else PlayerIcons.Search,
                                        contentDescription = if (searching) stringResource(Res.string.close_search) else stringResource(Res.string.search)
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
                val title = audio.title
                val error = audio.error
                val showPlayer = title != null || error != null
                val playerControls: @Composable RowScope.() -> Unit = {
                    if (error != null) {
                        // Dismiss stops and clears the failed queue, so no stale title or Play stays behind.
                        AudioErrorControls(stringResource(error.message), if (error.retryable) platform.player::retry else null, platform.player::stop)
                    } else {
                        PlayerTitle(
                            title.orEmpty(), audio.reciter, audio.range.takeIf { audio.repeating },
                            onReciter = { value ->
                                changeReciter(value)
                                if (value != audio.reciter) platform.player.switchReciter(value)
                            },
                            Modifier.weight(1f).clickable(
                                enabled = audio.recitingAyah != null,
                                onClickLabel = stringResource(Res.string.jump_to_recitation)
                            ) { jumpToReciter() }
                        )
                        Box {
                            var choosingSpeed by remember { mutableStateOf(false) }
                            val speedDescription = stringResource(Res.string.playback_speed, speedLabel(audio.speed))
                            TextButton(
                                onClick = { choosingSpeed = true },
                                modifier = Modifier.semantics { contentDescription = speedDescription }
                            ) { SpeedText(audio.speed) }
                            DismissOnBack(choosingSpeed) { choosingSpeed = false }
                            DropdownMenu(expanded = choosingSpeed, onDismissRequest = { choosingSpeed = false }) {
                                listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f).forEach { option ->
                                    CheckedMenuItem(text = { SpeedText(option) }, selected = option == audio.speed) {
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
                                IconButton(onClick = platform.player::previousAyah, enabled = audio.hasPreviousAyah, colors = transport) {
                                    Icon(PlayerIcons.SkipPrevious, contentDescription = stringResource(Res.string.previous_ayah))
                                }
                                IconButton(
                                    onClick = { if (audio.playing) platform.player.pause() else platform.player.resume() },
                                    colors = transport
                                ) {
                                    Icon(
                                        if (audio.playing) PlayerIcons.Pause else PlayerIcons.Play,
                                        contentDescription = if (audio.playing) stringResource(Res.string.pause) else stringResource(Res.string.resume)
                                    )
                                }
                                IconButton(
                                    onClick = { platform.player.nextAyah() },
                                    enabled = audio.hasNextAyah,
                                    colors = transport
                                ) {
                                    Icon(PlayerIcons.SkipNext, contentDescription = stringResource(Res.string.next_ayah))
                                }
                            }
                        }
                        IconButton(onClick = platform.player::stop) {
                            Icon(
                                PlayerIcons.Stop,
                                contentDescription = if (audio.repeating) stringResource(Res.string.stop_repeat) else stringResource(Res.string.stop),
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
                when {
                    fixedReader -> ReaderFooter(
                        repeatMessage, cancelRepeat, playerControls.takeIf { showPlayer },
                        hint = stringResource(Res.string.hint_word_meaning).takeIf { hasWords && !hints.wordMeaningSeen },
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
                    loadError -> Text(stringResource(Res.string.quran_load_error), Modifier.padding(24.dp))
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
                                    settings.highlightReadingPosition(false)
                                open(key, highlight = tab == 2 || resumeHighlight)
                            },
                            onToggleBookmark = ::toggleBookmark
                        )
                    }
                    ayahMode -> {
                        // Start on the ayah the reader was showing: the reciter's if it is on this page,
                        // then a tapped ayah, then the first ayah of the page.
                        val reciting = audio.recitingAyah
                        val selected = VerseKey(chapter, startAyah)
                        val initial = when {
                            reciting != null && content.pageIndex(reciting) == pageIndex -> reciting
                            showAyahHighlight && content.pageIndex(selected) == pageIndex -> selected
                            else -> content.pages[pageIndex].first().key
                        }
                        key(jumpToken) { AyahReader(
                            content,
                            initial,
                            followAyah = audio.recitingAyah.takeIf { foreground },
                            recitingAyah = audio.recitingAyah,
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
                                    Icon(PlayerIcons.More, stringResource(Res.string.open_ayah_options), tint = MushafGold)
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
                            else -> audio.recitingAyah
                        },
                        // While reciting from memory, the page turns with the reciter like it does with audio.
                        followAyah = (recitation.currentAyah ?: audio.recitingAyah).takeIf { foreground },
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
                                    val micAllowed = platform.microphone.granted()
                                    when {
                                        from == null -> Unit
                                        recitation.state != RecitationState.Idle -> recitation.retarget(content, from)
                                        recitation.available && micAllowed -> startReciting(content, from)
                                        else -> tell(Res.string.recite_start_here, arabicNumber(key.ayah))
                                    }
                                },
                                recitation = if (recitation.available) RecitationControls(
                                    recitation.state,
                                    onStart = { from -> startReciting(content, from) },
                                    onStop = recitation::stop,
                                    onDenied = { tell(Res.string.mic_denied) },
                                    debugPanel = if (showRecitationDebug) {
                                        {
                                            RecitationDebugPanel(recitation.debugLog, recitation.state != RecitationState.Idle) {
                                                changeRecitationDebug(false)
                                            }
                                        }
                                    } else null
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
    val reciteHere = hideWording && visible && content != null && surah != null && !study && !ayahMode && !searching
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
                settings.largeText = it
            },
            tajweed = showTajweed.takeIf { content?.hasTajweed == true },
            onTajweed = {
                showTajweed = it
                settings.tajweed = it
            },
            onTajweedLegend = { showLegend = true },
            passages = showPassages.takeIf { content?.shadedPassages != null },
            onPassages = {
                showPassages = it
                settings.thematicShading = it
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
