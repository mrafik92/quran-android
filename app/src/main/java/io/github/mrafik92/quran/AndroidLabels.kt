package io.github.mrafik92.quran

import androidx.annotation.StringRes

/*
 * Names shown outside Compose, where the shared Compose resources can't be read synchronously: the recitation's
 * media metadata, Android Auto's lists and the download notifications. They are Android string resources with the
 * same names and text as the shared ones, which AndroidStringsTest checks.
 */

@get:StringRes
internal val Reciter.androidLabel: Int
    get() = when (this) {
        Reciter.ALAFASY -> R.string.reciter_alafasy
        Reciter.HUSARY -> R.string.reciter_husary
        Reciter.ABDUL_BASIT -> R.string.reciter_abdul_basit
        Reciter.MINSHAWI -> R.string.reciter_minshawi
        Reciter.MUAIQLY -> R.string.reciter_muaiqly
        Reciter.DOSARI -> R.string.reciter_dosari
        Reciter.AJAMY -> R.string.reciter_ajamy
        Reciter.QATAMI -> R.string.reciter_qatami
    }

@get:StringRes
internal val Edition.androidLabel: Int
    get() = when (this) {
        Edition.ROWWAD -> R.string.edition_rowwad
        Edition.NOOR -> R.string.edition_noor
        Edition.MUYASSAR -> R.string.edition_muyassar
        Edition.MUKHTASAR -> R.string.edition_mukhtasar
        Edition.YASEER -> R.string.edition_yaseer
        Edition.NAFAHAT -> R.string.edition_nafahat
        Edition.IBN_KATHIR -> R.string.edition_ibn_kathir
    }
