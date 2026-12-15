package io.github.mrafik92.quran

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/*
 * The providers' responses, read the way Android's org.json read them before: a string field takes any value as
 * text, JSON null included as "null", and a number field takes a number or a numeric string. QuranEnc, for one,
 * sends its surah and ayah numbers as strings.
 */

private fun parseObject(json: String): JsonObject = Json.parseToJsonElement(json).asObject("response")

private fun parseArray(json: String): JsonArray =
    Json.parseToJsonElement(json) as? JsonArray ?: error("The response is not an array")

private fun JsonElement.asObject(name: String): JsonObject = this as? JsonObject ?: error("$name is not an object")

private fun JsonObject.field(name: String): JsonElement = get(name) ?: error("No value for $name")

private fun JsonObject.obj(name: String): JsonObject = field(name).asObject(name)

private fun JsonObject.array(name: String): List<JsonObject> =
    (field(name) as? JsonArray ?: error("$name is not an array")).map { it.asObject(name) }

private fun JsonElement.text(): String = if (this is JsonPrimitive) content else toString()

private fun JsonObject.string(name: String): String = field(name).text()

/** The field as text, or [fallback] when it is missing. */
private fun JsonObject.optString(name: String, fallback: String = ""): String = get(name)?.text() ?: fallback

private fun JsonObject.isNull(name: String): Boolean = get(name).let { it == null || it is JsonNull }

private fun JsonElement.number(): Double? {
    if (this !is JsonPrimitive || this is JsonNull) return null
    return content.toDoubleOrNull()
}

private fun JsonObject.int(name: String): Int {
    val value = field(name)
    return (value as? JsonPrimitive)?.takeUnless { it is JsonNull }?.content?.toIntOrNull()
        ?: value.number()?.toInt()
        ?: error("$name is not a number")
}

private fun JsonObject.optLong(name: String, fallback: Long): Long {
    val value = get(name) ?: return fallback
    return (value as? JsonPrimitive)?.takeUnless { it is JsonNull }?.content?.toLongOrNull()
        ?: value.number()?.toLong()
        ?: fallback
}

/** A surah of a QuranEnc translation or tafseer, which has a note for every ayah. */
fun quranEncNotes(json: String, surah: Surah): Map<Int, StudyNote> {
    val notes = buildMap {
        for (row in parseObject(json).array("result")) {
            check(row.int("sura") == surah.number)
            val footnotes = if (row.isNull("footnotes")) "" else row.string("footnotes")
            put(row.int("aya"), StudyNote(row.string("translation"), footnotes))
        }
    }
    check(notes.keys == (1..surah.count).toSet())
    return notes
}

/** A surah of a Quran.com tafsir, fetched whole in one page. */
fun quranComTafsirNotes(json: String, surah: Surah): Map<Int, StudyNote> {
    val response = parseObject(json)
    check(response.obj("pagination").int("total_pages") == 1)
    return quranComNotes(response.array("tafsirs").map { row ->
        val key = checkNotNull(VerseKey.parse(row.string("verse_key")))
        check(key.surah == surah.number && key.ayah in 1..surah.count)
        key.ayah to row.string("text")
    })
}

/**
 * The record of an edition in QuranEnc's list of translations, with the version and last update it publishes.
 * An edition the list leaves out, such as an Arabic tafseer, records [version], the one the app credits.
 */
fun quranEncEditionRecord(json: String, key: String, provider: String, version: String, now: Long): EditionRecord {
    for (entry in parseObject(json).array("translations")) {
        if (entry.optString("key") == key) {
            val update = entry.optLong("last_update", 0L).takeIf { it > 0 }
            return EditionRecord(provider, entry.optString("version", version), update, now)
        }
    }
    return EditionRecord(provider, version, null, now)
}

/** A word of an ayah as Quran.com lays it out: its position, its page-font glyphs and its Uthmani spelling. */
data class QuranComWord(val position: Int, val glyphs: String, val spelling: String)

/** The words of [key] in Quran.com's verse response, without its pause and end marks. */
fun quranComVerseWords(json: String, key: VerseKey): List<QuranComWord> {
    val verse = parseObject(json).obj("verse")
    check(verse.string("verse_key") == key.toString())
    return verse.array("words").filter { it.string("char_type_name") == "word" }.map { word ->
        QuranComWord(word.int("position"), word.string("code_v2"), word.string("text_uthmani"))
    }
}

/** One explanation in a Quranpedia glossary: the book, the words it explains, and its meaning as published. */
data class GlossaryEntry(val book: String, val text: String, val meaning: String)

/** Every glossary entry Quranpedia lists for an ayah, book by book. */
fun quranpediaGlossary(json: String): List<GlossaryEntry> = parseArray(json).flatMap { element ->
    val book = element.asObject("book")
    val name = book.obj("book_info").string("name")
    book.array("words").map { definition -> GlossaryEntry(name, definition.string("text"), definition.optString("meaning")) }
}
