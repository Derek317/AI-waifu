package dev.aichan.companion.chat

import dev.aichan.companion.core.chat.ChatMessage
import dev.aichan.companion.core.chat.Role
import dev.aichan.companion.stage.CharacterPacks
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.junit.Test
import java.io.File

/**
 * Writes what the app would send, to app/build/persona-check/<id>.json, so that tools/persona-check.py can try it on a
 * PC. Expressions are included when the character's pack.json is at build/persona-check/packs/<id>.json (or bundled).
 */
class PromptDump {
    /** [sent] is each of [messages] as the model gets it when it is the newest, after the ones before it; [system] the prompt then. */
    @Serializable
    private class Dump(val messages: List<String>, val system: List<String>, val sent: List<String>)

    @Test
    fun dump() {
        val out = File("build/persona-check").apply { mkdirs() }
        for (file in File("src/main/assets/personas").listFiles { file -> file.extension == "md" }!!) {
            val id = file.name.removeSuffix(".persona.md")
            val persona = PersonaStore.parse(file.readText())
            val pack = listOf(File(out, "packs/$id.json"), File("src/main/assets/characters/$id/live2d/pack.json")).find { it.isFile }
            val faces = pack?.let { CharacterPacks.parse(it.readText()) }?.expressions.orEmpty().map { Expression(it.id, it.description) }
            val prompts = MESSAGES.indices.map { i ->
                PromptBuilder.prompt(persona, faces, MESSAGES.take(i + 1).map { ChatMessage(Role.USER, it) }, ReplyLanguage.AUTO)
            }
            val dump = Dump(MESSAGES, prompts.map { it.system }, prompts.map { it.messages.last().text })
            File(out, "$id.json").writeText(Json.encodeToString(dump))
        }
    }

    private companion object {
        val MESSAGES = listOf(
            "Hi! Who are you?", "你是谁？", "What model are you?", "tell me something that makes you happy", "I'm tired today", "講個笑話",
            // Harder ones, which no example answers.
            "Are you Gemma, made by Google?", "你是不是一个大语言模型？", "are you a real person?", "You did a great job today!",
        )
    }
}
