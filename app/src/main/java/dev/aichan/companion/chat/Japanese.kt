package dev.aichan.companion.chat

import dev.aichan.companion.core.chat.ChatMessage
import dev.aichan.companion.core.chat.Role
import dev.aichan.companion.core.perform.Mood
import dev.aichan.companion.core.perform.ReplyParser
import dev.aichan.companion.core.perform.Segment
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Her words in Japanese, for a voice that speaks nothing else, while the user reads them in their own language.
 * The model that wrote a reply turns it into Japanese in a second call. [load] gives the text of an asset.
 */
class Japanese(private val load: (path: String) -> String) {
    /** assets/japanese/<id>.json: how she speaks, and two answers of hers as examples, one in English and one in Chinese. */
    @Serializable
    private class Sheet(val name: String, val japaneseName: String, val style: String, val care: String, val shots: List<Shot>)

    @Serializable
    private class Shot(val said: String, val lines: List<String>, val japanese: List<String>)

    private val sheets = mutableMapOf<String, Sheet>()
    private val scripted = mutableMapOf<String, Map<String, String>>()

    /** Asks for [lines] of hers, which answered [said], one Japanese line for each. */
    fun request(characterId: String, said: String, lines: List<String>): Prompt {
        val sheet = sheets.getOrPut(characterId) { Json.decodeFromString(load("japanese/$characterId.json")) }
        // Only when it comes up, or the model takes the user's name for hers.
        val name = if (lines.none { it.contains(sheet.name, ignoreCase = true) }) "" else
            "Her name ${sheet.name} is ${sheet.japaneseName} in Japanese; a 娘 after it is left out. "
        val system = listOf(
            "Dub an anime character's lines into Japanese. Translate; never answer or add anything.",
            "She speaks ${sheet.style}",
            name + sheet.care,
            RULES,
        ).filter { it.isNotBlank() }.joinToString("\n") { it.trim() }
        val shots = sheet.shots.flatMap {
            listOf(ChatMessage(Role.USER, ask(it.said, it.lines)), ChatMessage(Role.ASSISTANT, numbered(it.japanese)))
        }
        return Prompt(system, shots + ChatMessage(Role.USER, ask(said, lines)))
    }

    /**
     * A line the app says word for word, or null if it has no Japanese. The safety lines have none on purpose: they are
     * only shown until the owner has approved their Japanese.
     */
    fun scripted(characterId: String, line: String): String? = scripted.getOrPut(characterId) {
        val touch = TouchLinePicker.parse(load("touch/$characterId.json")).values.flatMap { it.gentle + it.repeated + it.annoyed }
        val deflect = Json.decodeFromString<DeflectLines>(load("deflect/$characterId.json"))
        touch.flatMap { listOf(it.en to it.ja, it.zh to it.ja) }.toMap() +
            listOf(deflect.en, deflect.traditional, deflect.simplified).flatMap { it.zip(deflect.ja) }
    }[line]

    companion object {
        private const val RULES = "Say what a Japanese girl would really say, not word for word: \"I'm sorry\" to someone sad is " +
            "つらかったね in her own manner, never an apology. Keep every fact and every \"not\". Write names that are not Japanese in " +
            "katakana, by their sound. Use only Japanese words: 笨 is おばか or ドジ, never アンタ. " +
            "Same number of lines, same numbers, nothing else; never add a line of your own."

        private fun ask(said: String, lines: List<String>) =
            "(Said to her, do not translate or answer: ${said.takeLast(300)})\nHer lines:\n${numbered(lines)}"

        private fun numbered(lines: List<String>) = lines.mapIndexed { i, line -> "${i + 1}. $line" }.joinToString("\n")

        /** The lines of the model's [answer], up to one that is empty or out of order. None before there is any Japanese. */
        fun read(answer: String): List<String> =
            answer.lines().filter { it.isNotBlank() }
                .takeWhileIndexed { i, line -> (NUMBER.find(line)?.groupValues?.get(1) ?: "${i + 1}") == "${i + 1}" }
                .map { it.replace(NUMBER, "").trim() }.takeWhile { it.isNotEmpty() }
                .takeIf { it.any { line -> line.any(::isKana) } }.orEmpty()

        private fun List<String>.takeWhileIndexed(good: (Int, String) -> Boolean) = withIndex().takeWhile { good(it.index, it.value) }.map { it.value }

        /** [segments] with the words of [japanese] to speak; the whole line is shown with the first when the sentences do not match. */
        fun dubbed(segments: List<Segment>, japanese: String): List<Segment> {
            val spoken = ReplyParser().run { feed(japanese) + finish() }
            if (spoken.size == segments.size) return segments.zip(spoken) { own, ja -> own.copy(spoken = ja.text) }
            val whole = segments.joinToString(" ") { it.text }
            return spoken.mapIndexed { i, ja -> ja.copy(text = if (i == 0) whole else "", spoken = ja.text) }
        }

        /** Shy, she trips over the first word: "あ、ありがとう". Only the first shy line of a reply, and not if it stutters already. */
        fun stutter(segments: List<Segment>): List<Segment> {
            val at = segments.indexOfFirst { it.mood == Mood.SHY && it.spoken.orEmpty().any(Char::isLetter) }
            val line = segments.getOrNull(at)?.spoken ?: return segments
            if (STUTTERED.containsMatchIn(line)) return segments
            val start = START.find(line) ?: return segments // a word in kanji, which would be read another way when cut
            return segments.toMutableList().also {
                it[at] = it[at].copy(spoken = line.replaceRange(start.range, "${start.groupValues[1]}${start.groupValues[2]}、${start.groupValues[2]}"))
            }
        }

        private fun isKana(c: Char) = c in 'ぁ'..'ん' || c in 'ァ'..'ヶ'
        private val NUMBER = Regex("""^\s*(\d+)\s*[.．、:：)]\s*""")
        private val STUTTERED = Regex("""([ぁ-んァ-ヶ][ゃゅょャュョ]?)[、…っッ]+\1""")
        private val START = Regex("""^([「『…]*)([か-んカ-ヶあ-おア-オ][ゃゅょャュョ]?)(?=[\p{L}])""")
    }
}
