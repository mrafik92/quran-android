package io.github.mrafik92.quran

import androidx.compose.runtime.Composable
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

enum class Edition(
    val label: StringResource,
    val key: String,
    val version: String,
    val englishCredit: StringResource? = null,
    val isTafseer: Boolean = false,
    val provider: EditionProvider = EditionProvider.QuranEnc,
    /** The Quran.com tafsir resource, for [EditionProvider.QuranCom] editions. */
    private val quranComId: Int = 0
) {
    ROWWAD(Res.string.edition_rowwad, "english_rwwad", "1.0.21", Res.string.translation_rowwad_attribution),
    NOOR(Res.string.edition_noor, "english_saheeh", "1.1.2", Res.string.translation_noor_attribution),
    MUYASSAR(Res.string.edition_muyassar, "arabic_moyassar", "1.0.1", isTafseer = true),
    MUKHTASAR(Res.string.edition_mukhtasar, "arabic_mokhtasar", "1.0.0", isTafseer = true),
    YASEER(Res.string.edition_yaseer, "arabic_yaseer", "1.0.22", isTafseer = true),
    NAFAHAT(Res.string.edition_nafahat, "arabic_nafahat", "1.0.0", isTafseer = true),
    IBN_KATHIR(
        Res.string.edition_ibn_kathir, "ar-tafsir-ibn-kathir", "", isTafseer = true,
        provider = EditionProvider.QuranCom, quranComId = 14
    );

    companion object {
        val tafseers get() = entries.filter { it.isTafseer }
        val translations get() = entries.filterNot { it.isTafseer }
    }

    val source get() = when (provider) {
        EditionProvider.QuranEnc -> "https://quranenc.com/en/browse/$key"
        EditionProvider.QuranCom -> "https://quran.com/1:1/tafsirs/$key"
    }

    /**
     * The surah's notes by ayah. QuranEnc has a note for every ayah. Quran.com leaves out ayat its source
     * explains nowhere on their own, so those have no entry.
     */
    suspend fun read(surah: Surah): Map<Int, StudyNote> = when (provider) {
        EditionProvider.QuranEnc ->
            quranEncNotes(fetchText("https://quranenc.com/api/v1/translation/sura/$key/${surah.number}"), surah)
        EditionProvider.QuranCom -> quranComTafsirNotes(
            fetchText("https://api.quran.com/api/v4/tafsirs/$quranComId/by_chapter/${surah.number}?per_page=${surah.count}"),
            surah
        )
    }
}

/** The credit shown under a translation or tafseer and in the sources list. */
@Composable
fun editionAttribution(edition: Edition): String {
    val englishCredit = edition.englishCredit
    return when {
        englishCredit != null ->
            stringResource(Res.string.translation_attribution, stringResource(englishCredit), edition.version)
        edition.provider == EditionProvider.QuranCom ->
            stringResource(Res.string.tafseer_quran_com_attribution, stringResource(edition.label))
        else -> stringResource(
            Res.string.tafseer_attribution, stringResource(edition.label),
            arabicDigits(edition.version.replace('.', '٫'))
        )
    }
}
