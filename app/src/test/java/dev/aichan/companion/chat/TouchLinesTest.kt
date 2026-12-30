package dev.aichan.companion.chat

import dev.aichan.companion.core.chat.ChatMessage
import dev.aichan.companion.core.chat.Role
import dev.aichan.companion.core.perform.Mood
import dev.aichan.companion.stage.CharacterCatalog
import dev.aichan.companion.stage.StageEvent
import dev.aichan.companion.stage.StageRegion
import dev.aichan.companion.stage.StageTouch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Locale
import kotlin.random.Random

class TouchLinesTest {
    private var now = 0L
    private val picker = TouchLinePicker(Random(1), { now }) { File("src/main/assets/touch/$it.json").readText() }

    private fun pick(
        region: StageRegion = StageRegion.HEAD,
        touch: StageTouch = StageTouch.TAP,
        intensity: Float = 0.3f,
        id: String = "deepseek",
        said: String? = null,
        locale: Locale = Locale.US,
        language: ReplyLanguage = ReplyLanguage.AUTO,
    ) = picker.pick(id, StageEvent(region, touch, "any", intensity), listOfNotNull(said?.let { ChatMessage(Role.USER, it) }), language, locale)

    /** After the cooldown. */
    private fun rested(pick: () -> String?): String? {
        now += TouchLinePicker.COOLDOWN_MS
        return pick()
    }

    private fun pools(id: String = "deepseek") = TouchLinePicker.parse(File("src/main/assets/touch/$id.json").readText())

    @Test
    fun `she answers about a third of gentle taps`() {
        val answers = List(3000) { rested { pick() } }.count { it != null }
        assertTrue("$answers of 3000", answers in 900..1100)
    }

    @Test
    fun `she always answers double taps, long presses and insistence`() {
        repeat(100) {
            assertNotNull(rested { pick(touch = StageTouch.DOUBLE) })
            assertNotNull(rested { pick(touch = StageTouch.LONG) })
            assertNotNull(rested { pick(intensity = 0.6f) })
            assertNotNull(rested { pick(intensity = 1f) })
        }
    }

    @Test
    fun `she never says the same line twice in a row`() {
        val said = List(200) { rested { pick(intensity = 1f) } }
        said.zipWithNext().forEach { (a, b) -> assertNotEquals(a, b) }
        assertEquals(pools().getValue(StageRegion.HEAD).annoyed.map { it.en }.toSet(), said.toSet())
    }

    @Test
    fun `she stays quiet for a while after a line`() {
        assertNotNull(pick(touch = StageTouch.LONG))
        now += TouchLinePicker.COOLDOWN_MS - 1
        assertNull(pick(touch = StageTouch.LONG))
        now += 1
        assertNotNull(pick(touch = StageTouch.LONG))
    }

    @Test
    fun `the pool follows the intensity the stage sends for each region`() {
        fun tier(region: StageRegion, intensity: Float): String {
            val line = rested { pick(region, StageTouch.LONG, intensity) }
            val pools = pools().getValue(region)
            return listOf("gentle" to pools.gentle, "repeated" to pools.repeated, "annoyed" to pools.annoyed)
                .single { (_, pool) -> pool.any { it.en == line } }.first
        }
        // The first, second and fourth tap of web/src/tuning.js: every reaction's intensity + 0.1 per step, at most 1.
        val sent = mapOf(
            StageRegion.HEAD to listOf(listOf(0.3f), listOf(0.6f), listOf(0.8f, 0.9f)),
            StageRegion.HAIR to listOf(listOf(0.2f), listOf(0.5f), listOf(0.8f)),
            StageRegion.FACE to listOf(listOf(0.4f, 0.5f), listOf(0.6f, 0.7f), listOf(1f)),
            StageRegion.EYES to listOf(listOf(0.3f, 0.4f), listOf(0.7f), listOf(1f)),
            StageRegion.EARS to listOf(listOf(0.4f, 0.6f), listOf(0.8f), listOf(1f)),
            StageRegion.TAIL to listOf(listOf(0.4f, 0.7f), listOf(0.9f), listOf(1f)),
            StageRegion.CHEST to listOf(listOf(0.7f), listOf(), listOf(1f)), // the second tap already sends 1
            StageRegion.SKIRT to listOf(listOf(0.6f, 0.7f), listOf(0.9f), listOf(1f)),
            StageRegion.ARMS to listOf(listOf(0.2f, 0.3f), listOf(0.6f), listOf(0.8f)),
            StageRegion.ACCESSORY to listOf(listOf(0.2f), listOf(0.5f), listOf(0.8f)),
        )
        assertEquals(pools().keys, sent.keys)
        for ((region, taps) in sent) {
            taps.zip(listOf("gentle", "repeated", "annoyed")).forEach { (intensities, expected) ->
                intensities.forEach { assertEquals("$region $it", expected, tier(region, it)) }
            }
        }
    }

    @Test
    fun `she speaks the language of the user's last message, or else of the phone`() {
        val chinese = Regex("[\u4E00-\u9FFF]")
        fun isChinese(said: String?, locale: Locale) =
            chinese.containsMatchIn(rested { pick(touch = StageTouch.LONG, said = said, locale = locale) }!!)
        assertTrue(isChinese("你好嗎", Locale.US))
        assertTrue(!isChinese("How are you?", Locale.TAIWAN))
        assertTrue(isChinese(null, Locale.TAIWAN))
        assertTrue(!isChinese(null, Locale.US))
        assertTrue(!isChinese(null, Locale.FRANCE))
    }

    @Test
    fun `a language fixed in Settings wins over the message and the phone`() {
        val chinese = Regex("[\u4E00-\u9FFF]")
        fun isChinese(language: ReplyLanguage, said: String, locale: Locale) =
            chinese.containsMatchIn(rested { pick(touch = StageTouch.LONG, said = said, locale = locale, language = language) }!!)
        assertTrue(!isChinese(ReplyLanguage.ENGLISH, "你好嗎", Locale.TAIWAN))
        assertTrue(isChinese(ReplyLanguage.TRADITIONAL_CHINESE, "How are you?", Locale.US))
        assertTrue(isChinese(ReplyLanguage.SIMPLIFIED_CHINESE, "How are you?", Locale.US))
    }

    @Test
    fun `a region without lines is silent`() {
        assertNull(pick(StageRegion.MISS, StageTouch.LONG, 1f))
        assertNull("no tail", pick(StageRegion.TAIL, StageTouch.LONG, 1f, id = "claude"))
        assertNotNull("silence starts no cooldown", pick(touch = StageTouch.LONG))
    }

    @Test
    fun `every character has lines she can perform`() {
        val ids = CharacterCatalog.parse(File("src/main/assets/catalog/character-packs.json").readText()).map { it.id }
        assertEquals(9, ids.size)
        assertEquals(ids.toSet(), File("src/main/assets/touch").list()!!.map { it.removeSuffix(".json") }.toSet())
        val tag = Regex("\\[(.*?)]")
        val moods = Mood.entries.map { it.name.lowercase() }
        for (id in ids) {
            val pools = pools(id)
            assertEquals(id, StageRegion.entries.toSet() - StageRegion.MISS - StageRegion.TAIL, pools.keys - StageRegion.TAIL)
            for (pool in pools.values.flatMap { listOf(it.gentle, it.repeated, it.annoyed) }) {
                assertTrue("$id needs two lines to choose from", pool.distinct().size >= 2)
                for (text in pool.flatMap { listOf(it.en, it.zh) }) {
                    // Exactly one mood, first. No gesture: it would move the head against the reaction.
                    assertTrue("$id: $text", tag.findAll(text).map { it.groupValues[1] }.toList().let { it.size == 1 && it[0] in moods })
                    assertTrue("$id: $text", text.startsWith("[") && Conversation.withoutTags(text).any(Char::isLetter))
                }
                for (line in pool) {
                    assertTrue("$id: ${line.en}", line.en.all { it.code < 128 })
                    assertTrue("$id: ${line.zh}", line.zh.any { it in '\u4E00'..'\u9FFF' })
                }
            }
        }
    }
}
