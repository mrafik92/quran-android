package io.github.mrafik92.quran

import android.content.res.AssetManager

/** The 114 surahs alone, for callers such as the car's browse list that don't need the text or the pages. */
fun loadSurahs(assets: AssetManager): List<Surah> = loadSurahs(AndroidAssets(assets))

/** Reads the Quran from the bundled Tanzil files and the local Madani layout, when it is present. */
fun Quran.Companion.load(assets: AssetManager): Quran = load(AndroidAssets(assets), MadaniPage.hasTajweed(assets))
