package io.github.mrafik92.quran

import org.jetbrains.compose.resources.StringResource

/**
 * Where a reciter's ayah files are fetched from. Both hosts lay them out as `directory/SSSAAA.mp3`.
 *
 * Quran Foundation's mirror carries the same files as EveryAyah for the reciters it has, and its developer terms
 * cover streaming them and keeping them for offline listening. EveryAyah publishes no terms, so a reciter stays
 * there only while Quran Foundation lacks the recording.
 */
enum class AudioHost(val label: StringResource, val site: String, val base: String) {
    QuranFoundation(Res.string.audio_host_quran_foundation, "https://quranicaudio.com/", "https://mirrors.quranicaudio.com/everyayah"),
    EveryAyah(Res.string.audio_host_everyayah, "https://everyayah.com/", "https://everyayah.com/data")
}

enum class Reciter(
    val label: StringResource,
    val shortLabel: StringResource,
    val directory: String,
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
}
