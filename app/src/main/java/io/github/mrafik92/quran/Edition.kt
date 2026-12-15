package io.github.mrafik92.quran

import androidx.annotation.StringRes
import org.json.JSONObject

enum class Edition(
    @StringRes val label: Int,
    val key: String,
    val version: String,
    @StringRes val englishCredit: Int? = null,
    val isTafseer: Boolean = false,
    val provider: EditionProvider = EditionProvider.QuranEnc,
    /** The Quran.com tafsir resource, for [EditionProvider.QuranCom] editions. */
    private val quranComId: Int = 0
) {
    ROWWAD(R.string.edition_rowwad, "english_rwwad", "1.0.21", R.string.translation_rowwad_attribution),
    NOOR(R.string.edition_noor, "english_saheeh", "1.1.2", R.string.translation_noor_attribution),
    MUYASSAR(R.string.edition_muyassar, "arabic_moyassar", "1.0.1", isTafseer = true),
    MUKHTASAR(R.string.edition_mukhtasar, "arabic_mokhtasar", "1.0.0", isTafseer = true),
    YASEER(R.string.edition_yaseer, "arabic_yaseer", "1.0.22", isTafseer = true),
    NAFAHAT(R.string.edition_nafahat, "arabic_nafahat", "1.0.0", isTafseer = true),
    IBN_KATHIR(
        R.string.edition_ibn_kathir, "ar-tafsir-ibn-kathir", "", isTafseer = true,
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
    fun read(surah: Surah): Map<Int, StudyNote> = when (provider) {
        EditionProvider.QuranEnc -> readQuranEnc(surah)
        EditionProvider.QuranCom -> readQuranCom(surah)
    }

    private fun readQuranEnc(surah: Surah): Map<Int, StudyNote> {
        val results = JSONObject(fetchText("https://quranenc.com/api/v1/translation/sura/$key/${surah.number}"))
            .getJSONArray("result")
        val notes = buildMap {
            for (index in 0 until results.length()) {
                val row = results.getJSONObject(index)
                check(row.getInt("sura") == surah.number)
                val footnotes = if (row.isNull("footnotes")) "" else row.getString("footnotes")
                put(row.getInt("aya"), StudyNote(row.getString("translation"), footnotes))
            }
        }
        check(notes.keys == (1..surah.count).toSet())
        return notes
    }

    private fun readQuranCom(surah: Surah): Map<Int, StudyNote> {
        val response = JSONObject(
            fetchText("https://api.quran.com/api/v4/tafsirs/$quranComId/by_chapter/${surah.number}?per_page=${surah.count}")
        )
        check(response.getJSONObject("pagination").getInt("total_pages") == 1)
        val rows = response.getJSONArray("tafsirs")
        return quranComNotes((0 until rows.length()).map { index ->
            val row = rows.getJSONObject(index)
            val key = checkNotNull(VerseKey.parse(row.getString("verse_key")))
            check(key.surah == surah.number && key.ayah in 1..surah.count)
            key.ayah to row.getString("text")
        })
    }
}
