package io.github.mrafik92.quran

import java.io.File
import org.junit.Test

/**
 * Follows recorded recognizer output through the tracker the way [RecitationController] does, for the evaluation
 * in `scripts/recitation_eval`. Each input line is tab-separated and answered with one line:
 *
 * - `session`, then `expect <surah:ayah:position> <word>` for each expected word, start a recitation.
 * - `guide` answers with the index of the next word and the skeletons the recognizer should expect.
 * - `preview <words>` answers with the words a preview reveals.
 * - `piece <paused 0|1> <words>` answers with the decisions, as `recited|missed|wrong:<surah:ayah:position>`.
 *
 * Heard words are written as `text|confidence` and separated by spaces.
 */
internal class RecitationReplay(private val lexicon: Set<String>) {
    private var expected = mutableListOf<ExpectedWord>()
    private var tracker: RecitationTracker? = null
    private val revealed = mutableSetOf<WordRef>()
    private val previewed = mutableSetOf<WordRef>()

    private fun words(text: String) = text.split(' ').filter { it.isNotEmpty() }.map {
        HeardWord(it.substringBeforeLast('|'), it.substringAfterLast('|').toFloat())
    }

    private fun synced(): RecitationTracker {
        val current = tracker ?: RecitationTracker(expected, lexicon).also { tracker = it }
        val shown = revealed - previewed
        val next = expected.indexOfFirst { it.ref !in shown }
        current.moveTo(if (next < 0) expected.size else next)
        return current
    }

    fun answer(line: String): String {
        val parts = line.split('\t')
        return when (parts[0]) {
            "session" -> {
                expected = mutableListOf()
                tracker = null
                revealed.clear()
                previewed.clear()
                ""
            }
            "expect" -> {
                expected += ExpectedWord(WordRef.parse(parts[1])!!, parts[2])
                ""
            }
            "guide" -> synced().guide().let { "${it.next}\t${it.skeletons.joinToString(",")}" }
            "preview" -> {
                val reveal = synced().preview(words(parts.getOrElse(1) { "" }))
                previewed += reveal.filterNot { it in revealed }
                revealed += reveal
                reveal.joinToString(" ")
            }
            "piece" -> {
                val events = synced().hear(words(parts.getOrElse(2) { "" }), parts[1] == "1").map { event ->
                    if (event is RecitationEvent.Missed && event.word in previewed) RecitationEvent.Recited(event.word) else event
                }
                previewed -= events.map { it.word }.toSet()
                revealed += events.map { it.word }
                events.joinToString(" ") { event ->
                    when (event) {
                        is RecitationEvent.Recited -> "recited:${event.word}"
                        is RecitationEvent.Missed -> "missed:${event.word}"
                        is RecitationEvent.Wrong -> "wrong:${event.word}"
                    }
                }
            }
            else -> ""
        }
    }

    companion object {
        fun load() = RecitationReplay(
            recitationLexicon(
                File("src/main/assets/quran-uthmani.txt").readLines().filter { it.firstOrNull()?.isDigit() == true }.map(Verse::fromTanzilLine)
            )
        )

        /** Answers lines from standard input as they arrive, so the evaluation can guide its recognizer. */
        @JvmStatic
        fun main(arguments: Array<String>) {
            val replay = load()
            generateSequence(::readLine).forEach { println(replay.answer(it)) }
        }
    }
}

class RecitationReplayTest {
    /** Answers the file named by the `RECITATION_REPLAY` environment variable into a file beside it. */
    @Test
    fun replaysRecordedSessions() {
        val input = File(System.getenv("RECITATION_REPLAY") ?: return)
        val replay = RecitationReplay.load()
        File(input.path + ".out").writeText(input.readLines().joinToString("\n") { replay.answer(it) })
    }
}
