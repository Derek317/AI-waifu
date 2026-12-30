package dev.aichan.companion.chat

import android.content.Context

/** [name] is hers, such as "DeepSeek 娘"; [examples] are, by language, messages of the user, each with her reply. */
class Persona(val name: String, val block: String, val examples: Map<ReplyLanguage, List<Pair<String, String>>>) {
    /** Without 娘: one Chinese character would make the voice read a whole English sentence as Chinese. */
    val englishName get() = name.removeSuffix("娘").trim()
}

/**
 * Reads assets/personas/<id>.persona.md: a credit comment, the persona block, which begins "You are <name> 娘", and then
 * optionally "## Examples en", "## Examples zh-Hant" and "## Examples zh-Hans", each with one "User: ..." line and one
 * "Her: ..." line per exchange.
 * The name is not plain "<id>.md" because coding agents on Windows take a "claude.md" for their own instructions.
 */
object PersonaStore {
    fun load(context: Context, characterId: String): Persona =
        parse(context.assets.open("personas/$characterId.persona.md").bufferedReader().use { it.readText() })

    internal fun parse(file: String): Persona {
        val body = file.substringAfter("-->")
        val block = body.substringBefore("## Examples").trim()
        fun examples(tongue: String): List<Pair<String, String>> {
            val lines = body.substringAfter("## Examples $tongue", "").substringBefore("## Examples").lines().map(String::trim)
            fun said(by: String) = lines.filter { it.startsWith(by) }.map { it.removePrefix(by).trim() }
            return said("User:").zip(said("Her:"))
        }
        return Persona(
            block.removePrefix("You are ").substringBefore(','),
            block,
            mapOf(
                ReplyLanguage.ENGLISH to examples("en"),
                ReplyLanguage.TRADITIONAL_CHINESE to examples("zh-Hant"),
                ReplyLanguage.SIMPLIFIED_CHINESE to examples("zh-Hans"),
            ),
        )
    }
}
