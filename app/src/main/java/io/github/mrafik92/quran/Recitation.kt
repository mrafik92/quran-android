package io.github.mrafik92.quran

import android.content.Intent
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService

enum class Reciter(val label: String, private val directory: String) {
    ALAFASY("Mishary Rashid Alafasy", "Alafasy_128kbps"),
    HUSARY("Mahmoud Khalil Al-Hussary", "Husary_128kbps");

    fun item(surah: Surah, key: VerseKey): MediaItem {
        val file = key.surah.toString().padStart(3, '0') + key.ayah.toString().padStart(3, '0')
        return MediaItem.Builder()
            .setMediaId(key.toString())
            .setUri("https://everyayah.com/data/$directory/$file.mp3")
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle("${surah.arabic} · الآية ${arabicNumber(key.ayah)}")
                    .setArtist(label)
                    .build()
            )
            .build()
    }
}

class RecitationService : MediaSessionService() {
    private lateinit var session: MediaSession

    override fun onCreate() {
        super.onCreate()
        val attributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
            .build()
        val player = ExoPlayer.Builder(this).build().apply {
            setAudioAttributes(attributes, true)
            setHandleAudioBecomingNoisy(true)
        }
        session = MediaSession.Builder(this, player).build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = session

    // Swiping the app away from Recents ends recitation instead of leaving it playing in the background.
    override fun onTaskRemoved(rootIntent: Intent?) {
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
}
