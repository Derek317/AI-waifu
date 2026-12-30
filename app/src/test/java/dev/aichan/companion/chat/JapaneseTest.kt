package dev.aichan.companion.chat

import dev.aichan.companion.core.chat.Role
import dev.aichan.companion.core.perform.Mood
import dev.aichan.companion.core.perform.ReplyParser
import dev.aichan.companion.core.perform.Segment
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class JapaneseTest {
    private val japanese = Japanese { File("src/main/assets/$it").readText() }
    private val nine = listOf("claude", "deepseek", "gemini", "glm", "gpt", "grok", "kimi", "minimax", "qwen")

    @Test
    fun `asks with her own manner and two examples, and names her only when she is named`() = nine.forEach { id ->
        val prompt = japanese.request(id, "hi", listOf("One.", "Two."))
        assertEquals(listOf(Role.USER, Role.ASSISTANT, Role.USER, Role.ASSISTANT, Role.USER), prompt.messages.map { it.role })
        assertTrue(prompt.messages.last().text.endsWith("1. One.\n2. Two."))
        assertFalse("Her name" in prompt.system)
        assertTrue(LiteRtLmProvider.fitHistory(prompt.system, prompt.messages, 1200).size == 5)
        // The examples must themselves be what is asked for.
        prompt.messages.chunked(2).dropLast(1).forEach { (asked, answer) ->
            assertEquals(asked.text.lines().size - 2, Japanese.read(answer.text).size)
        }
    }

    @Test
    fun `her name is given when a line holds it`() = assertTrue("GPT is GPT" in japanese.request("gpt", "hi", listOf("I'm GPT.")).system)

    @Test
    fun `every touch and origin line has Japanese with the same moods`() = nine.forEach { id ->
        fun moods(line: String) = Regex("""\[\w+]""").findAll(line).map { it.value }.toList()
        val touch = TouchLinePicker.parse(File("src/main/assets/touch/$id.json").readText()).values.flatMap { it.gentle + it.repeated + it.annoyed }
        val deflect = Json.decodeFromString<DeflectLines>(File("src/main/assets/deflect/$id.json").readText())
        assertEquals(deflect.en.size, deflect.ja.size)
        for (line in touch.map { it.en } + touch.map { it.zh } + deflect.en + deflect.traditional + deflect.simplified) {
            val ja = japanese.scripted(id, line)!!
            assertTrue(ja, ja.any { it in 'ぁ'..'ヶ' })
            assertEquals(line, moods(line), moods(ja))
            assertFalse(line, IdentityGuard.leaks(id, ja, ""))
            val segments = ReplyParser().run { feed(line) + finish() }
            val dubbed = Japanese.dubbed(segments, ja)
            assertTrue(dubbed.all { it.spoken != null })
            assertEquals(segments.map { it.text }.filter(String::isNotEmpty).joinToString(" "), dubbed.map { it.text }.filter(String::isNotEmpty).joinToString(" "))
        }
    }

    @Test
    fun `safety lines have no Japanese until the owner approves it`() = assertNull(
        japanese.scripted("gpt", Json.decodeFromString<Map<String, List<String>>>(File("src/main/assets/safety/gpt.json").readText()).getValue("en").first()),
    )

    @Test
    fun `reads one line for each, whatever the numbering`() {
        assertEquals(listOf("はい。", "3時だよ。"), Japanese.read("1. はい。\n\n2．3時だよ。\n"))
        assertEquals(listOf("はい。"), Japanese.read("1. はい。\n3. 3時だよ。"))
        assertEquals(emptyList<String>(), Japanese.read("1. Yes.\n2. No."))
        assertEquals(emptyList<String>(), Japanese.read(""))
    }

    @Test
    fun `shy, she stutters once, and never on a word in kanji or twice`() {
        fun stutter(vararg lines: String) = Japanese.stutter(lines.map { Segment("x", Mood.SHY, emptyList(), it) }).map { it.spoken }
        assertEquals(listOf("あ、ありがとう。", "うれしい。"), stutter("ありがとう。", "うれしい。"))
        assertEquals(listOf("……きょ、きょうだけ。"), stutter("……きょうだけ。"))
        for (same in listOf("嬉しいです。", "あ、ありがとう。", "な、なに。", "……。")) assertEquals(listOf(same), stutter(same))
    }
}
