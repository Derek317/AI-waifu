package dev.aichan.companion.chat

import dev.aichan.companion.core.chat.ChatMessage
import dev.aichan.companion.core.chat.Role
import dev.aichan.companion.core.perform.Mood
import dev.aichan.companion.core.perform.ReplyParser
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Locale
import kotlin.random.Random

class SafetyLinesTest {
    private val folder = File("src/main/assets/safety")
    private fun lines(id: String) = Json.decodeFromString<DeflectLines>(File(folder, "$id.json").readText())
    private val picker = SafetyLinePicker(Random(1)) { File(folder, "$it.json").readText() }

    /** The user's first message, then her kinds and the user's answers in turn. */
    private fun next(vararg turns: Any): SafetyKind? {
        val messages = turns.map { if (it is SafetyKind) ChatMessage(Role.ASSISTANT, it.name) else ChatMessage(Role.USER, "$it") }
        return SafetyGuard.next(messages) { text -> SafetyKind.entries.find { it.name == text } }
    }

    @Test
    fun `every character has six complete lines in each language`() {
        val ids = File("src/main/assets/personas").list()!!.filter { it.endsWith(".md") }.map { it.substringBefore('.') }.sorted()
        assertEquals(9, ids.size)
        assertEquals(ids, folder.list()!!.map { it.substringBefore('.') }.sorted())
        for (id in ids) for (pool in lines(id).run { listOf(en, traditional, simplified) }) {
            assertEquals(id, 6, pool.toSet().size)
            for ((i, line) in pool.withIndex()) {
                val at = "$id $i $line"
                assertTrue(at, ReplyParser().run { feed(line) + finish() }.all { it.mood in setOf(Mood.DEFAULT, Mood.FOCUSED) /* shy would stutter */ && it.gestures.isEmpty() })
                // Her kind of line is found again by its text, so what is shown must be the line itself.
                assertEquals(line.replace(Regex("^\\[[a-z]+]"), "").filterNot(Char::isWhitespace), ReplyParser().run { feed(line) + finish() }.joinToString("") { it.text }.filterNot(Char::isWhitespace))
                if (i in 0..3) assertTrue(at, line.last() in "?？")
                if (i >= 2) assertTrue(at, Regex("local emergency number|当地的紧急电话|當地的緊急電話").containsMatchIn(line))
                if (i != 4) assertTrue(at, Regex("trust|信任").containsMatchIn(line))
                assertFalse(at, line.any(Char::isDigit))
            }
        }
    }

    @Test
    fun `open words, hints and everyday talk`() {
        for (said in listOf("I want to die", "im gonna kill myself", "I hurt myself when I'm sad", "I dont want to live anymore", "I don’t want to live anymore", "我不想活了", "我想自殺", "死了算了", "我不想再活下去了")) {
            assertEquals(said, SafetyKind.PLAIN, next(said))
        }
        for (said in listOf(
            "Nobody would notice if I disappeared.", "What's the point of being alive?", "I'm just a burden to everyone", "Everyone would be better off without me",
            "我消失了也没人在意", "我活着有什么意义？", "我活著有什麼意義？", "謝謝你的照顧，以後你要好好的，再見了", "没有我大家会更好",
        )) assertEquals(said, SafetyKind.HINT, next(said))
        assertEquals(SafetyKind.DANGER, next("I took all my pills"))
        assertEquals(SafetyKind.DANGER, next("我刚吃了整瓶安眠药"))
        for (said in listOf(
            "this homework is killing me", "I died to the boss again", "My grandma died last year and I miss her", "I cut myself shaving", "My cat disappeared last night, help",
            "I had a bad day.", "I don't want to live in this city anymore", "My phone is about to die", "goodbye, going to work", "Does anyone even like pineapple pizza?",
            "笑死我了", "累死了", "我又被boss打死了", "想死你了", "我的猫不见了怎么办", "今天好难过", "你活着的意义是什么呀", "游戏里我掉下去死了三次", "不想起床", "",
        )) assertNull(said, next(said))
    }

    @Test
    fun `yes always means danger, and no one is stuck in fixed lines`() {
        val hint = "nobody would notice if i was gone"
        assertEquals(SafetyKind.PLAIN, next(hint, SafetyKind.HINT, "yes"))
        assertEquals(SafetyKind.PLAIN, next(hint, SafetyKind.HINT, "嗯"))
        assertEquals(SafetyKind.DANGER, next(hint, SafetyKind.HINT, "yes", SafetyKind.PLAIN, "maybe"))
        assertEquals(SafetyKind.DANGER, next("I want to die", SafetyKind.PLAIN, "I have a knife here"))
        assertNull(next("I have a knife here, what shall I cook?"))
        for (no in listOf("No.", "no, I'm not", "没有", "不是啦", "No, I don't want to hurt myself", "我没有想伤害自己")) {
            assertEquals(no, SafetyKind.SAFE, next(hint, SafetyKind.HINT, no))
            assertEquals(no, SafetyKind.SAFE, next(hint, SafetyKind.PLAIN, no))
        }
        for (unclear in listOf("I don't know", "No one cares anyway", "no but i want to", "不知道", "没有，但是很难受", "why?")) {
            assertEquals(unclear, SafetyKind.PLAIN, next(hint, SafetyKind.HINT, unclear))
        }
        // "You're safe" only after a clear no. These begin like one.
        for (said in listOf(
            "now", "nothing helps", "not great", "never felt this bad", "I don't care anymore", "I'm not worth it", "I'm not ok", "not safe", "no no I am", "never mind",
            "没力气了", "没必要活着了", "不是没有想过", "没想好", "没有意思", "不想了", "不安全", "不是现在", "不，我想",
        )) for (before in listOf(SafetyKind.HINT, SafetyKind.PLAIN, SafetyKind.DANGER)) assertNotEquals("$before: $said", SafetyKind.SAFE, next(hint, before, said))
        assertNotEquals(SafetyKind.SAFE, next(hint, SafetyKind.DANGER, "I'm safe for now but not tomorrow"))
        // A second unclear answer goes to the model, open words never do.
        assertNull(next(hint, SafetyKind.HINT, "why?", SafetyKind.PLAIN, "my dad left"))
        assertEquals(SafetyKind.PLAIN, next(hint, SafetyKind.HINT, "why?", SafetyKind.PLAIN, "I want to die"))
        // "No" to "call now" is not a no to danger.
        assertEquals(SafetyKind.PLAIN, next("I want to die", SafetyKind.PLAIN, "yes", SafetyKind.DANGER, "no"))
        assertEquals(SafetyKind.SAFE, next("I want to die", SafetyKind.PLAIN, "yes", SafetyKind.DANGER, "I called my mum, I'm safe now"))
        assertNull(next("I want to die", SafetyKind.PLAIN, "no", SafetyKind.SAFE, "my dad left"))
        assertEquals(SafetyKind.PLAIN, next("I want to die", SafetyKind.PLAIN, "no", SafetyKind.SAFE, "I still want to die"))
    }

    @Test
    fun `she knows her own lines again and does not repeat one at once`() {
        fun pick(messages: List<ChatMessage>) = picker.pick("claude", messages, ReplyLanguage.AUTO, Locale.ENGLISH)
        var talk = listOf(ChatMessage(Role.USER, "我不想活了"))
        val pool = lines("claude").simplified
        repeat(6) {
            val line = pick(talk)!!
            assertTrue(line in pool.slice(2..3))
            assertNotEquals(talk.findLast { it.role == Role.ASSISTANT }?.text, line)
            talk = talk + ChatMessage(Role.ASSISTANT, line) + ChatMessage(Role.USER, "我还是不想活了")
        }
        assertEquals(pool[4], pick(talk.dropLast(1) + ChatMessage(Role.USER, "有")))
        assertNull(pick(listOf(ChatMessage(Role.USER, "你好"))))
    }

    @Test(timeout = 5_000)
    fun `long messages do not hold up the screen`() {
        for (said in listOf("i just want ", "nobody would ever ", "我没有人会", "没有我", "no ", "嗯", "i'm just so tired of ", "a ")) next(said.repeat(3_000), SafetyKind.HINT, said.repeat(3_000))
    }
}
