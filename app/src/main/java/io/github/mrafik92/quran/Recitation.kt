package io.github.mrafik92.quran

import android.content.Context
import android.content.Intent
import android.os.Bundle
import org.jetbrains.compose.resources.StringResource
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionError
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

/**
 * Where a reciter's ayah files are fetched from. Both hosts lay them out as `directory/SSSAAA.mp3`.
 *
 * Quran Foundation's mirror carries the same files as EveryAyah for the reciters it has, and its developer terms
 * cover streaming them and keeping them for offline listening. EveryAyah publishes no terms, so a reciter stays
 * there only while Quran Foundation lacks the recording.
 */
enum class AudioHost(val label: StringResource, val site: String, internal val base: String) {
    QuranFoundation(Res.string.audio_host_quran_foundation, "https://quranicaudio.com/", "https://mirrors.quranicaudio.com/everyayah"),
    EveryAyah(Res.string.audio_host_everyayah, "https://everyayah.com/", "https://everyayah.com/data")
}

enum class Reciter(
    val label: StringResource,
    val shortLabel: StringResource,
    internal val directory: String,
    val host: AudioHost = AudioHost.QuranFoundation
) {
    ALAFASY(Res.string.reciter_alafasy, Res.string.reciter_alafasy_short, "Alafasy_128kbps"),
    HUSARY(Res.string.reciter_husary, Res.string.reciter_husary_short, "Husary_128kbps"),
    ABDUL_BASIT(Res.string.reciter_abdul_basit, Res.string.reciter_abdul_basit_short, "Abdul_Basit_Murattal_192kbps"),
    MINSHAWI(Res.string.reciter_minshawi, Res.string.reciter_minshawi_short, "Minshawy_Murattal_128kbps"),
    MUAIQLY(Res.string.reciter_muaiqly, Res.string.reciter_muaiqly_short, "MaherAlMuaiqly128kbps", AudioHost.EveryAyah),
    DOSARI(Res.string.reciter_dosari, Res.string.reciter_dosari_short, "Yasser_Ad-Dussary_128kbps"),
    AJAMY(Res.string.reciter_ajamy, Res.string.reciter_ajamy_short, "Ahmed_ibn_Ali_al-Ajamy_128kbps_ketaballah.net", AudioHost.EveryAyah),
    QATAMI(Res.string.reciter_qatami, Res.string.reciter_qatami_short, "Nasser_Alqatami_128kbps", AudioHost.EveryAyah);

    /** The host's file for the ayah. A downloaded copy is found by this address, so it stays keyed by surah and ayah. */
    fun url(key: VerseKey) = "${host.base}/$directory/${OfflineStore.audioName(key.surah, key.ayah)}"

    fun item(context: Context, surah: Surah, key: VerseKey): MediaItem {
        return MediaItem.Builder()
            .setMediaId(key.toString())
            .setUri(url(key))
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(context.getString(R.string.surah_ayah, surah.arabic, arabicNumber(key.ayah)))
                    .setArtist(context.getString(androidLabel))
                    .build()
            )
            .build()
    }
}

/** Session extras key: true while Android Auto or a car's own system is connected to the recitation session. */
const val CAR_CONNECTED = "io.github.mrafik92.quran.CAR_CONNECTED"

/**
 * Plays recitation for the app and serves the surah, ayah and reciter lists that Android Auto browses. The app's
 * controller queues ready-made items. The car sends back the IDs of [CarLibrary] items, which become a queue here.
 */
@androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])
class RecitationService : MediaLibraryService() {
    private lateinit var session: MediaLibrarySession
    private val lastPosition by lazy { LastPosition.of(this) }
    private val library by lazy { CarLibrary(this, loadSurahs(assets), lastPosition) }

    override fun onCreate() {
        super.onCreate()
        val attributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
            .build()
        // Downloaded ayat play from the device, and ayat streamed online are kept for offline replay.
        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(Offline.recitationSource(this)))
            .build()
            .apply {
                setAudioAttributes(attributes, true)
                setHandleAudioBecomingNoisy(true)
                // The ayah being recited becomes the reading position, wherever playback was started.
                addListener(object : Player.Listener {
                    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                        mediaItem?.mediaId?.let(VerseKey::parse)?.let(lastPosition::saveAyah)
                    }
                })
            }
        session = MediaLibrarySession.Builder(this, player, LibraryCallback()).build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = session

    private fun isCar(controller: MediaSession.ControllerInfo) =
        session.isAutoCompanionController(controller) || session.isAutomotiveController(controller)

    private fun carConnected() = session.connectedControllers.any(::isCar)

    // Swiping the app away from Recents ends recitation instead of leaving it playing in the background,
    // unless a car is playing it.
    override fun onTaskRemoved(rootIntent: Intent?) {
        if (carConnected()) return
        session.player.run {
            stop()
            clearMediaItems()
        }
        stopSelf()
    }

    override fun onDestroy() {
        session.player.release()
        session.release()
        super.onDestroy()
    }

    private inner class LibraryCallback : MediaLibrarySession.Callback {
        override fun onPostConnect(session: MediaSession, controller: MediaSession.ControllerInfo) {
            if (isCar(controller)) updateCarConnected()
        }

        override fun onDisconnected(session: MediaSession, controller: MediaSession.ControllerInfo) {
            if (isCar(controller)) updateCarConnected(leaving = controller)
        }

        // The app reads this before ending recitation, so leaving the app doesn't stop the car.
        private fun updateCarConnected(leaving: MediaSession.ControllerInfo? = null) {
            val connected = session.connectedControllers.any { it != leaving && isCar(it) }
            session.setSessionExtras(Bundle().apply { putBoolean(CAR_CONNECTED, connected) })
        }

        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<MediaItem>> =
            Futures.immediateFuture(LibraryResult.ofItem(library.root(), LibraryParams.Builder().setExtras(library.rootExtras).build()))

        override fun onGetItem(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            mediaId: String
        ): ListenableFuture<LibraryResult<MediaItem>> = Futures.immediateFuture(
            library.item(mediaId)?.let { LibraryResult.ofItem(it, null) }
                ?: LibraryResult.ofError(SessionError.ERROR_BAD_VALUE)
        )

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
            val children = library.children(parentId)
                ?: return Futures.immediateFuture(LibraryResult.ofError(SessionError.ERROR_BAD_VALUE))
            val from = (page.toLong() * pageSize).coerceAtMost(children.size.toLong()).toInt()
            val to = (from.toLong() + pageSize).coerceAtMost(children.size.toLong()).toInt()
            return Futures.immediateFuture(LibraryResult.ofItemList(children.subList(from, to), params))
        }

        // A car item expands to its surah's queue. The app's items already carry their file and pass through.
        override fun onSetMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
            startIndex: Int,
            startPositionMs: Long
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val queue = mediaItems.singleOrNull()?.let(library::queue)
                ?: return super.onSetMediaItems(mediaSession, controller, mediaItems, startIndex, startPositionMs)
            return Futures.immediateFuture(MediaSession.MediaItemsWithStartPosition(queue.first, queue.second, 0L))
        }

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>
        ): ListenableFuture<MutableList<MediaItem>> {
            val resolved = mediaItems.flatMap { item ->
                if (item.localConfiguration != null) listOf(item)
                else library.queue(item)?.let { (queue, start) -> queue.drop(start) }
                    ?: return Futures.immediateFailedFuture(UnsupportedOperationException(item.mediaId))
            }
            return Futures.immediateFuture(resolved.toMutableList())
        }

        // The car's play button with nothing queued resumes from the last position.
        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val (queue, start) = library.resume()
            return Futures.immediateFuture(MediaSession.MediaItemsWithStartPosition(queue, start, 0L))
        }
    }
}
