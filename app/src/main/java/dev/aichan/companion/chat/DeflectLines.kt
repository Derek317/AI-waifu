package dev.aichan.companion.chat

import dev.aichan.companion.core.chat.ChatMessage
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.Locale
import kotlin.random.Random

/** Lines with their mood tags, by language. The same place in each list holds the same line. */
@Serializable
class DeflectLines(
    val en: List<String>,
    @SerialName("zh-Hant") val traditional: List<String>,
    @SerialName("zh-Hans") val simplified: List<String>,
    /** Only spoken, never shown. */
    val ja: List<String> = emptyList(),
)

/**
 * Picks what she says to a question about her origin, or in place of a sentence [IdentityGuard] stopped: every line once,
 * in any language, before one comes again. [load] gives the text of assets/deflect/<id>.json.
 */
class DeflectLinePicker(private val random: Random = Random, private val load: (characterId: String) -> String) {
    private val characters = mutableMapOf<String, DeflectLines>()
    private val bags = mutableMapOf<String, ArrayDeque<Int>>() // places in the lists, the next one first
    private val last = mutableMapOf<String, Int>()

    fun pick(characterId: String, messages: List<ChatMessage>, language: ReplyLanguage, locale: Locale): String {
        val lines = characters.getOrPut(characterId) { Json.decodeFromString(load(characterId)) }
        val pool = when (PromptBuilder.scripted(language, messages, locale)) {
            ReplyLanguage.TRADITIONAL_CHINESE -> lines.traditional
            ReplyLanguage.SIMPLIFIED_CHINESE -> lines.simplified
            else -> lines.en
        }
        val bag = bags.getOrPut(characterId) { ArrayDeque() }
        if (bag.isEmpty()) {
            bag += pool.indices.shuffled(random)
            if (bag.first() == last[characterId]) bag += bag.removeFirst()
        }
        return pool[bag.removeFirst().also { last[characterId] = it }]
    }
}
