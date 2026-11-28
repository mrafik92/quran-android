package io.github.mrafik92.quran

import android.content.Context
import android.content.Intent
import androidx.annotation.StringRes
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService

enum class Reciter(@StringRes val label: Int, @StringRes val shortLabel: Int, private val directory: String) {
    ALAFASY(R.string.reciter_alafasy, R.string.reciter_alafasy_short, "Alafasy_128kbps"),
    HUSARY(R.string.reciter_husary, R.string.reciter_husary_short, "Husary_128kbps"),
    ABDUL_BASIT(R.string.reciter_abdul_basit, R.string.reciter_abdul_basit_short, "Abdul_Basit_Murattal_192kbps"),
    MINSHAWI(R.string.reciter_minshawi, R.string.reciter_minshawi_short, "Minshawy_Murattal_128kbps"),
    SUDAIS(R.string.reciter_sudais, R.string.reciter_sudais_short, "Abdurrahmaan_As-Sudais_192kbps"),
    SHURAYM(R.string.reciter_shuraym, R.string.reciter_shuraym_short, "Saood_ash-Shuraym_128kbps"),
    MUAIQLY(R.string.reciter_muaiqly, R.string.reciter_muaiqly_short, "MaherAlMuaiqly128kbps"),
    DOSARI(R.string.reciter_dosari, R.string.reciter_dosari_short, "Yasser_Ad-Dussary_128kbps"),
    AJAMY(R.string.reciter_ajamy, R.string.reciter_ajamy_short, "Ahmed_ibn_Ali_al-Ajamy_128kbps_ketaballah.net"),
    QATAMI(R.string.reciter_qatami, R.string.reciter_qatami_short, "Nasser_Alqatami_128kbps");

    fun item(context: Context, surah: Surah, key: VerseKey): MediaItem {
        val file = key.surah.toString().padStart(3, '0') + key.ayah.toString().padStart(3, '0')
        return MediaItem.Builder()
            .setMediaId(key.toString())
            .setUri("https://everyayah.com/data/$directory/$file.mp3")
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(context.getString(R.string.surah_ayah, surah.arabic, arabicNumber(key.ayah)))
                    .setArtist(context.getString(label))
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
