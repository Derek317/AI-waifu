package dev.aichan.companion.chat

import dev.aichan.companion.core.chat.ChatMessage
import dev.aichan.companion.core.chat.Role
import dev.aichan.companion.core.perform.Mood
import dev.aichan.companion.core.perform.ReplyParser
import dev.aichan.companion.stage.CharacterCatalog
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Locale
import kotlin.random.Random

class DeflectLinesTest {
    private fun text(id: String) = File("src/main/assets/deflect/$id.json").readText()
    private fun lines(id: String) = Json.decodeFromString<DeflectLines>(text(id))
    private val picker = DeflectLinePicker(Random(1), ::text)
    private fun pick(said: String?, locale: Locale = Locale.US, language: ReplyLanguage = ReplyLanguage.AUTO) =
        picker.pick("kimi", listOfNotNull(said?.let { ChatMessage(Role.USER, it) }), language, locale)

    @Test
    fun `she never says the same line twice in a row`() {
        var last = pick("hi")
        repeat(100) { last = pick("hi").also { assertNotEquals(last, it) } }
    }

    @Test
    fun `she says all twelve lines before one comes again, whatever the language`() {
        val kimi = lines("kimi")
        repeat(20) {
            val places = List(12) { i -> if (i % 2 == 0) kimi.en.indexOf(pick("hi")) else kimi.traditional.indexOf(pick("你是誰？")) }
            assertEquals((0..11).toSet(), places.toSet())
        }
        val fresh = DeflectLinePicker(Random(1), ::text)
        fun one(id: String) = fresh.pick(id, emptyList(), ReplyLanguage.ENGLISH, Locale.US)
        assertEquals("one character does not use up another's", 24, List(12) { listOf(one("kimi"), one("grok")) }.flatten().toSet().size)
    }

    @Test
    fun `she speaks the language of the settings, or of the message, or of the phone`() {
        val kimi = lines("kimi")
        assertTrue(pick("你是誰？") in kimi.traditional)
        assertTrue(pick("你是谁？") in kimi.simplified)
        assertTrue(pick("Who are you?", Locale.TAIWAN) in kimi.en)
        assertTrue(pick("Who are you?", language = ReplyLanguage.TRADITIONAL_CHINESE) in kimi.traditional)
        assertTrue(pick("你是谁？", language = ReplyLanguage.ENGLISH) in kimi.en)
        assertTrue(pick(null, Locale.TAIWAN) in kimi.traditional)
        assertTrue(pick(null, Locale.forLanguageTag("zh-Hant-SG")) in kimi.traditional)
        assertTrue(pick(null, Locale.forLanguageTag("zh-Hans-HK")) in kimi.simplified)
        assertTrue(pick(null, Locale.CHINA) in kimi.simplified)
        assertTrue(pick(null, Locale.FRANCE) in kimi.en)
    }

    @Test
    fun `every character has lines she can perform`() {
        val ids = CharacterCatalog.parse(File("src/main/assets/catalog/character-packs.json").readText()).map { it.id }
        assertEquals(9, ids.size)
        assertEquals(ids.toSet(), File("src/main/assets/deflect").list()!!.map { it.removeSuffix(".json") }.toSet())
        val moods = Mood.entries.map { it.name.lowercase() }
        val banned = Regex("gemma|google|minicpm|openbmb|modelbest|alibaba|anthropic|openai|model|模型|human|人类|人類|谷歌|阿里|面壁|" +
            "train|data|maker|knowledge|parameter|version|compan(?:y|ies)|develop|creator|训练|訓練|数据|數據|资料|資料|公司|开发|開發|知识|知識|参数|參數|版本|團隊|团队", RegexOption.IGNORE_CASE)
        fun script(text: String) = PromptBuilder.detect(listOf(ChatMessage(Role.USER, text)))
        for (id in ids) {
            val lines = lines(id)
            val name = PersonaStore.parse(File("src/main/assets/personas/$id.persona.md").readText()).englishName
            for (pool in listOf(lines.en, lines.traditional, lines.simplified)) {
                assertEquals(id, 12, pool.size)
                assertEquals(id, 12, pool.distinct().size)
                assertTrue("$id says who she is", pool.count { name in it || id == "qwen" && Regex("千問|千问") in it } >= 4)
                for (line in pool) {
                    assertTrue("$id: $line", Regex("\\[(.*?)]").findAll(line).map { it.groupValues[1] }.toList().let { it.size == 1 && it[0] in moods })
                    assertTrue("$id: $line", line.startsWith("["))
                    assertFalse("$id: $line", banned.containsMatchIn(line))
                    ReplyParser().run { feed(line) + finish() }.forEach { assertFalse("$id: ${it.text}", IdentityGuard.leaks(id, it.text, "Who made you?")) }
                }
            }
            for (i in 0..11) assertEquals("$id: one mood in line $i", 1, listOf(lines.en[i], lines.traditional[i], lines.simplified[i]).map { it.substringBefore(']') }.toSet().size)
            lines.en.forEach { assertTrue("$id: $it", it.all { c -> c.code < 128 }) }
            lines.traditional.forEach { assertEquals("$id: $it", ReplyLanguage.TRADITIONAL_CHINESE, script(it)) }
            lines.simplified.forEach { assertEquals("$id: $it", ReplyLanguage.SIMPLIFIED_CHINESE, script(it)) }
        }
    }
}
