package dev.aichan.companion.core

import dev.aichan.companion.chat.FakeChatProvider
import dev.aichan.companion.core.perform.Gesture
import dev.aichan.companion.core.perform.Gesture.NOD
import dev.aichan.companion.core.perform.Mood
import dev.aichan.companion.core.perform.Mood.HAPPY
import dev.aichan.companion.core.perform.Mood.SHY
import dev.aichan.companion.core.perform.ReplyParser
import dev.aichan.companion.core.perform.Segment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReplyParserTest {
    private fun parse(vararg deltas: String) = ReplyParser().run { deltas.flatMap(::feed) + finish() }

    private fun say(text: String, mood: Mood? = null, vararg gestures: Gesture) = Segment(text, mood, gestures.toList())

    @Test
    fun `mood applies from its tag until the next mood tag`() = assertEquals(
        listOf(say("Hi."), say("One.", HAPPY), say("Two.", HAPPY), say("Three.", SHY)),
        parse("Hi. [happy]One. Two. [SHY]Three."),
    )

    @Test
    fun `mood tag inside a sentence cuts it`() = assertEquals(
        listOf(say("Well", HAPPY), say("maybe.", SHY)),
        parse("[happy]Well [shy]maybe."),
    )

    @Test
    fun `gesture goes with its own sentence only`() = assertEquals(
        listOf(say("Yes!", HAPPY, NOD), say("Bye.", HAPPY), say("Really.", HAPPY, NOD)),
        parse("[happy][nod]Yes! Bye. Really[nod]."),
    )

    @Test
    fun `unknown tags are dropped and keep the mood`() = assertEquals(
        listOf(say("好的。", HAPPY), say("Go on.", HAPPY)),
        parse("[happy]好的。[眨眼] Go [wink]on."),
    )

    @Test
    fun `brackets that are not tags stay in the text`() =
        assertEquals(listOf(say("See [1] and a[0, 1] now.")), parse("See [1] and a[0, 1] now."))

    @Test
    fun `cuts Chinese and English sentences with their closing quotes`() = assertEquals(
        listOf(say("“你好！”"), say("真的吗？！"), say("嗯……"), say("OK."), say("好"), say("He said \"no.\""), say("Fine")),
        parse("“你好！”真的吗？！嗯……OK.好\nHe said \"no.\" Fine"),
    )

    @Test
    fun `dots in numbers, addresses and list marks do not end a sentence`() = assertEquals(
        listOf(say("1. Pi is 3.14 on example.com."), say("2. Next.")),
        parse("1. Pi is 3.14 on example.com.\n2. Next."),
    )

    @Test
    fun `a trailing tag still reaches the stage`() {
        assertEquals(listOf(say("Bye.", HAPPY), say("", HAPPY, NOD)), parse("[happy]Bye.[nod]"))
        assertEquals(listOf(say("", SHY)), parse("[shy]"))
    }

    @Test
    fun `an unfinished tag is not spoken and an empty reply is nothing`() {
        assertEquals(listOf(say("Hi")), parse("Hi [hap"))
        assertEquals(emptyList<Segment>(), parse("", " \n"))
    }

    @Test
    fun `a sentence is released as soon as the next one starts`() {
        val parser = ReplyParser()
        assertEquals(emptyList<Segment>(), parser.feed("[happy]你好！"))
        assertEquals(listOf(say("你好！", HAPPY)), parser.feed("我"))
    }

    @Test
    fun `the way a reply is split into deltas changes nothing`() {
        val replies = listOf(
            FakeChatProvider.REPLY,
            "A [1] b 3.14? \"Yes.\" [nope][nod] c……[happy]！[shy]d [unfinished",
        )
        replies.forEach { reply ->
            val whole = parse(reply)
            for (size in 1..reply.length) assertEquals(whole, parse(*reply.chunked(size).toTypedArray()))
            for (at in reply.indices) assertEquals(whole, parse(reply.take(at), reply.drop(at)))
        }
    }

    @Test
    fun `canned reply has no tag left in its speech`() {
        val segments = parse(FakeChatProvider.REPLY)
        assertTrue(segments.none { '[' in it.text })
        assertEquals(setOf(Gesture.NOD, Gesture.TILT, Gesture.SHAKE), segments.flatMap { it.gestures }.toSet())
        assertEquals(Mood.SIGNATURE, segments.last().mood)
    }
}
