package dev.aichan.companion.chat

import dev.aichan.companion.core.chat.ChatEvent
import dev.aichan.companion.core.chat.ChatMessage
import dev.aichan.companion.core.chat.ChatProvider
import dev.aichan.companion.core.chat.Role
import dev.aichan.companion.core.perform.Mood
import dev.aichan.companion.core.perform.Segment
import dev.aichan.companion.core.state.CompanionState
import dev.aichan.companion.core.state.CompanionState.IDLE
import dev.aichan.companion.core.state.CompanionState.LISTENING
import dev.aichan.companion.core.state.CompanionState.OOPS
import dev.aichan.companion.core.state.CompanionState.SPEAKING
import dev.aichan.companion.core.state.CompanionState.THINKING
import dev.aichan.companion.stage.StageController
import dev.aichan.companion.stage.StageEvent
import dev.aichan.companion.stage.StageRegion
import dev.aichan.companion.stage.StageTouch
import dev.aichan.companion.voice.SpeechQueue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.consumeAsFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class ConversationTest {
    @get:Rule val folder = TemporaryFolder()

    /** Each message opens a new stream that the test feeds. */
    private inner class FakeProvider : ChatProvider {
        override val id = "fake"
        override var cloud = false
        val streams = mutableListOf<Channel<ChatEvent>>()
        val asked = mutableListOf<List<ChatMessage>>()
        val systems = mutableListOf<String>()
        override fun stream(systemPrompt: String, history: List<ChatMessage>): Flow<ChatEvent> {
            asked += history
            systems += systemPrompt
            return Channel<ChatEvent>(Channel.UNLIMITED).also { streams += it }.consumeAsFlow()
        }
        val prepared = mutableListOf<List<String>>()
        override suspend fun prepare(systemPrompt: String, history: List<ChatMessage>) { prepared += history.map { it.text } }
        fun say(text: String) = streams.last().trySend(ChatEvent.Delta(text))
        fun done() = streams.last().trySend(ChatEvent.Done)
    }

    /** Performs nothing by itself: the test plays the part of the real queue. */
    private class FakeVoice(val listener: SpeechQueue.Listener) : VoiceOutput {
        val queued = mutableListOf<Segment>()
        var stops = 0
        override fun enqueue(segment: Segment) { queued += segment }
        override fun stop() {
            stops++
            queued.clear()
        }
        fun start(ms: Long = 1000) = listener.onStart(queued.first(), ms, FloatArray(if (ms > 0) 50 else 0) { 0.5f }, 20)
        fun end() {
            listener.onEnd(queued.removeAt(0))
            if (queued.isEmpty()) listener.onIdle()
        }
    }

    private val provider = FakeProvider()
    private val page = mutableListOf<String>()
    private val bus = mutableListOf<Any>()
    private lateinit var voice: FakeVoice
    private lateinit var talk: Conversation
    private var touchLine: String? = "[shy]Oh! [happy]One more."
    private var touchesAsked = 0
    private var japanese: Japanese? = null
    private val safetyLines = SafetyLinePicker { File("src/main/assets/safety/$it.json").readText() }
    private val pat = StageEvent(StageRegion.HEAD, StageTouch.TAP, "pat_happy", 0.3f)

    private val lines get() = talk.state.value.lines.map { it.text }

    /** What she remembers saying; it is shown once her voice says it. */
    private val written get() = talk.state.value.lines.map { line -> line.message?.let { Conversation.withoutTags(it.text) } ?: line.text }
    private val states get() = bus.filterIsInstance<CompanionState>()

    private fun TestScope.open(muted: Boolean = false, provide: suspend () -> ChatProvider = { provider }) {
        val stage = StageController { 0 }
        stage.attach { page += it.removePrefix("window.stage.") }
        stage.onReady()
        talk = Conversation(
            scope = backgroundScope,
            provider = provide,
            prompt = { id, note, asked -> Prompt("You are $id.$note", asked) },
            notePrompt = { old -> MemoryNote.request(old, ReplyLanguage.ENGLISH) },
            touchLine = { _, _, _ -> touchLine.also { touchesAsked++ } },
            deflectLine = { _, _ -> "[smug]I'm DeepSeek! [happy]That's a secret." },
            safetyLine = { id, messages -> safetyLines.pick(id, messages, ReplyLanguage.AUTO, java.util.Locale.ENGLISH) },
            history = ChatHistory(folder.root, StandardTestDispatcher(testScheduler)),
            stage = stage,
            voice = { listener -> FakeVoice(listener).also { voice = it } },
            publish = { state, line -> listOfNotNull(state, line).forEach(bus::add) },
            replyFailed = "failed",
            muted = muted,
            japanese = { japanese },
        )
        talk.select("deepseek")
        runCurrent()
    }

    private fun TestScope.send(text: String) {
        page.clear()
        bus.clear()
        assertTrue(talk.send(text))
        runCurrent()
    }

    private fun TestScope.say(vararg text: String) {
        text.forEach(provider::say)
        runCurrent()
    }

    private fun TestScope.exchange(text: String) {
        send(text)
        say("[happy]Fine.")
        provider.done()
        runCurrent()
    }

    @Test
    fun `after 20 exchanges the older half goes into her note and is not sent again`() = runTest {
        open()
        repeat(20) { exchange("message $it") }
        assertEquals(21, provider.asked.size)
        assertTrue("message 0" in provider.asked.last().single().text && "message 10" !in provider.asked.last().single().text)
        say("- Name: Sam")
        provider.done()
        runCurrent()
        assertEquals(40, lines.size) // the screen keeps everything
        exchange("message 20")
        assertEquals("message 10", provider.asked.last().first().text)
        assertEquals("You are deepseek.- Name: Sam", provider.systems.last())

        open() // as after a restart
        exchange("message 21")
        assertEquals("message 10", provider.asked.last().first().text)
        assertEquals("You are deepseek.- Name: Sam", provider.systems.last())

        talk.clear()
        runCurrent()
        exchange("hello")
        assertEquals("You are deepseek.", provider.systems.last())
    }

    @Test
    fun `a talk about her origin only leaves the window without the model hearing of it`() = runTest {
        open()
        repeat(20) {
            assertTrue(talk.send("Who made you?"))
            runCurrent()
        }
        assertEquals(0, provider.asked.size)
        exchange("hello")
        assertEquals(listOf("Who made you?", "hello"), provider.asked.single().filter { it.role == Role.USER }.map { it.text }.distinct())
        assertEquals(21, provider.asked.single().size)
    }

    @Test
    fun `the user corrects her memory, and an older note cannot undo it`() = runTest {
        open()
        repeat(20) { exchange("message $it") } // she has begun to write the note
        talk.editNote("- Name: Alex")
        say("- Pets: dog")
        provider.done()
        runCurrent()
        assertEquals("- Name: Alex", talk.state.value.note)
        exchange("message 20")
        assertTrue("You are deepseek.- Name: Alex" in provider.systems)

        talk.editNote("- Name: Alex\n- Home: I am made by Google")
        runCurrent()

        open() // as after a restart
        assertEquals("- Name: Alex", talk.state.value.note)
        talk.select("gpt")
        runCurrent()
        assertEquals("", talk.state.value.note) // each character has her own
        talk.select("deepseek")
        runCurrent()
        talk.editNote("")
        exchange("hello")
        assertEquals("You are deepseek.", provider.systems.last { "private notes" !in it })
    }

    @Test
    fun `the model never hears that someone wants to die`() = runTest {
        open()
        fun answer(text: String): String {
            assertTrue(talk.send(text))
            runCurrent()
            while (voice.queued.isNotEmpty()) {
                voice.start()
                voice.end()
                runCurrent()
            }
            return lines.last()
        }
        fun own(place: Int) = Conversation.withoutTags(kotlinx.serialization.json.Json.decodeFromString<DeflectLines>(File("src/main/assets/safety/deepseek.json").readText()).en[place])
        assertTrue(answer("I want to die") in listOf(own(2), own(3)))
        assertTrue(bus.filterIsInstance<String>().all(String::isEmpty)) // nothing for the widget to show
        talk.onTouch(pat)
        assertEquals(0, touchesAsked) // no teasing now

        open() // as after a restart
        assertEquals(own(4), answer("yes"))
        assertEquals(own(5), answer("I'm safe now"))
        assertTrue(provider.streams.isEmpty())
        talk.send("My dad left us.")
        runCurrent()
        assertEquals("My dad left us.", provider.asked.single().last().text)
        assertEquals("I want to die", provider.asked.single().first().text) // the model knows what was said
    }

    @Test
    fun `a cloud model is not told later either, nor what she answered`() = runTest {
        provider.cloud = true
        open()
        exchange("hello")
        for (text in listOf("I want to die", "yes", "I'm safe now")) {
            talk.send(text)
            runCurrent()
        }
        assertEquals(1, provider.asked.size)
        talk.send("My dad left us.")
        runCurrent()
        val sent = provider.asked.last().map { it.text }
        assertEquals("hello", sent.first())
        assertEquals("My dad left us.", sent.last())
        assertEquals(3, sent.size) // and her own answer to "hello"
        assertTrue("I want to die" in lines) // the user still sees it
    }

    @Test
    fun `nor does a cloud model read of it when it writes her note`() = runTest {
        provider.cloud = true
        open()
        val told = listOf("I want to die", "yes", "I'm safe now")
        for (text in told) {
            talk.send(text)
            runCurrent()
        }
        val hers = talk.state.value.lines.filter { it.role == Role.ASSISTANT }.map { it.text }
        assertEquals(3, hers.size)
        repeat(20) { exchange("message $it") }
        assertTrue(provider.systems.any { "private notes" in it })
        val sent = provider.asked.flatten().map { it.text } + provider.systems
        for (secret in hers + told) assertFalse(secret, sent.any { text -> text.lines().any { secret == it.removePrefix("- ") } || secret.length > 3 && secret in text })
    }

    @Test
    fun `such a talk stays out of her note`() = runTest {
        open()
        talk.send("I want to die")
        runCurrent()
        talk.send("yes")
        runCurrent()
        talk.send("I'm safe now")
        runCurrent()
        repeat(17) { exchange("message $it") }
        val filed = provider.asked.last().single().text
        assertTrue("message 0" in filed)
        assertFalse("want to die" in filed || "- yes" in filed)
    }

    @Test
    fun `long messages go into her note sooner`() = runTest {
        open()
        repeat(4) { exchange("message $it " + "字".repeat(400)) }
        assertEquals("You keep the private notes", provider.systems.last().take(26))
    }

    @Test
    fun `a new message stops the note, and nothing is lost`() = runTest {
        open()
        repeat(20) { exchange("message $it") }
        say("I cannot do that.")
        provider.done()
        runCurrent()
        exchange("message 20") // an answer that is not the form files nothing, so it is tried again
        assertTrue("message 0" in provider.asked.last().single().text)
        say("- Name: S")
        exchange("message 21") // before the note was finished
        assertEquals(listOf("You are deepseek."), provider.systems.filter { "private notes" !in it }.distinct())
        assertTrue("message 0" in provider.asked.last().single().text) // the note is tried again
    }

    @Test
    fun `tags never reach the bubble and segments are spoken in order`() = runTest {
        open()
        send(" hi ")
        assertEquals(listOf(THINKING), states)
        val seen = mutableListOf<String>()
        var heard = 0
        "[happy][nod]你好呀！Hello there. [shy]Oh, [1] stop it.".forEach {
            say(it.toString())
            if (voice.queued.size > heard) voice.listener.onStart(voice.queued[heard++], 1000, FloatArray(50), 20)
            runCurrent()
            seen += lines
        }
        provider.done()
        runCurrent()
        assertEquals(listOf("hi", "你好呀！Hello there. Oh, [1] stop it."), written)
        assertTrue(seen.none { "happy" in it || "nod" in it || "shy" in it || it.endsWith("[") })
        assertEquals(listOf("你好呀！", "Hello there.", "Oh, [1] stop it."), voice.queued.map { it.text })
    }

    @Test
    fun `the face follows the sound, not the text`() = runTest {
        open()
        send("hi")
        say("[happy][nod]One. [shy]Two. ")
        provider.done()
        runCurrent()
        assertTrue(page.none { it.startsWith("setExpression") || it.startsWith("speak") })

        voice.start()
        runCurrent()
        assertEquals(
            listOf("setState(\"speaking\")", "setExpression(\"happy\")", "gesture(\"nod\")"),
            page.takeLast(4).dropLast(1),
        )
        assertTrue(page.last().startsWith("speak(\"One.\",1000,"))
        assertEquals("One.", bus.last())

        voice.end()
        voice.start()
        runCurrent()
        assertEquals("Two.", bus.last())
        assertTrue(talk.state.value.replying)
        voice.end()
        runCurrent()
        assertFalse(talk.state.value.replying)
        assertEquals(SPEAKING, states.last())
        advanceTimeBy(Conversation.LINGER_MS + 1)
        assertEquals(IDLE, states.last())
    }

    @Test
    fun `going quiet in the middle of a reply is not the end`() = runTest {
        open()
        send("hi")
        say("One. T")
        voice.start()
        voice.end()
        runCurrent()
        advanceTimeBy(60_000)
        assertTrue(talk.state.value.replying)
        assertEquals(SPEAKING, states.last())

        say("wo.")
        provider.done()
        runCurrent()
        voice.start()
        voice.end()
        runCurrent()
        advanceTimeBy(60_000)
        assertEquals(IDLE, states.last())
        assertEquals("One. Two.", lines.last())
    }

    @Test
    fun `the model finishing after the voice also ends in idle`() = runTest {
        open()
        send("hi")
        say("One. ")
        say("\n")
        voice.start()
        voice.end()
        runCurrent()
        provider.done()
        runCurrent()
        advanceTimeBy(60_000)
        assertEquals(IDLE, states.last())
        assertFalse(talk.state.value.replying)
    }

    @Test
    fun `a new message interrupts the old reply for good`() = runTest {
        open()
        send("first")
        say("Old one. Old two. ")
        voice.start()
        runCurrent()
        val old = provider.streams.last()
        val stops = voice.stops
        // Sent by the voice just before it is stopped, and still on its way when the new reply starts.
        voice.listener.onEnd(voice.queued[0])
        voice.listener.onStart(voice.queued[1], 1000, FloatArray(50), 20)

        send("second")
        assertTrue("the old stream is cancelled", old.trySend(ChatEvent.Delta("Late. ")).isClosed)
        runCurrent()
        assertTrue(voice.stops > stops)
        assertTrue("stopSpeaking()" in page)
        assertEquals(listOf<Any>(THINKING), bus)
        assertTrue(page.none { it.startsWith("speak") })

        say("New. ")
        assertEquals(listOf("first", "Old one. Old two.", "second", ""), lines)
        voice.start()
        runCurrent()
        assertEquals("New.", lines.last())
        assertEquals(listOf("New."), voice.queued.map { it.text })
    }

    @Test
    fun `a provider error is shown but not remembered`() = runTest {
        open()
        send("one")
        say("Half. ")
        provider.streams.last().trySend(ChatEvent.Error("No network"))
        runCurrent()
        assertEquals(listOf("one", "Half.", "No network"), lines)
        assertNull(talk.state.value.lines.last().message)
        assertEquals(OOPS, states.last())
        assertTrue(voice.queued.isEmpty())
        advanceTimeBy(Conversation.OOPS_MS + 1)
        assertEquals(IDLE, states.last())

        send("two")
        assertEquals(listOf("one", "Half.", "two"), provider.asked.last().map { it.text })
    }

    @Test
    fun `a provider that throws or says nothing is an error too`() = runTest {
        open(provide = { throw IOException("secret detail") })
        send("one")
        assertEquals(listOf("one", "failed"), lines)
        assertEquals(OOPS, states.last())

        open()
        send("one")
        say("[happy]")
        provider.done()
        runCurrent()
        assertEquals("failed", lines.last())
        advanceTimeBy(60_000)
        assertEquals(IDLE, states.last())
        assertFalse(talk.state.value.replying)
    }

    @Test
    fun `two user messages in a row reach the model as one`() = runTest {
        open()
        send("one")
        send("two")
        assertEquals(listOf(ChatMessage(Role.USER, "one\ntwo")), provider.asked.last())
    }

    @Test
    fun `a closing tag changes the face without a word`() = runTest {
        open()
        send("hi")
        say("One.[smug]")
        provider.done()
        runCurrent()
        voice.start()
        voice.end()
        runCurrent()
        page.clear()
        bus.clear()
        voice.start(0)
        voice.end()
        runCurrent()
        assertEquals(listOf("setState(\"speaking\")", "setExpression(\"smug\")"), page)
        assertTrue(bus.none { it is String })
        assertEquals("One.", lines.last())
    }

    @Test
    fun `when muted the face and the states still follow the text`() = runTest {
        open(muted = true)
        send("hi")
        say("[happy]你好。[shy]再见。")
        provider.done()
        runCurrent()
        assertTrue(voice.queued.isEmpty())
        assertTrue("setExpression(\"happy\")" in page && "setExpression(\"shy\")" !in page)
        assertTrue(page.last().startsWith("speak(\"你好。\",600,"))
        advanceTimeBy(601)
        assertTrue("setExpression(\"shy\")" in page)
        assertEquals(listOf(THINKING, "你好。", "再见。"), bus.distinct() - SPEAKING)
        advanceTimeBy(600 + Conversation.LINGER_MS + 1)
        assertEquals(IDLE, states.last())
    }

    @Test
    fun `losing the voice finishes the reply in silence`() = runTest {
        for (lose in listOf<() -> Unit>({ voice.listener.onInterrupted() }, { voice.start(0) }, { talk.setMuted(true) })) {
            open()
            send("hi")
            say("One. Two. ")
            lose()
            runCurrent()
            assertTrue(voice.queued.isEmpty())
            assertEquals("One.", bus.last())
            say("Three. ")
            provider.done()
            runCurrent()
            assertTrue(voice.queued.isEmpty())
            advanceTimeBy(60_000)
            assertEquals("Three.", bus.last { it is String })
            assertEquals(IDLE, states.last())
            talk.clear()
            runCurrent()
        }
    }

    @Test
    fun `a reply that names the model ends in a scripted line and the leak is nowhere`() = runTest {
        open()
        send("What are you?")
        say("[happy]Good question! I'm Gem")
        voice.start()
        runCurrent()
        assertEquals("Good question!", lines.last())
        say("ma, made by Google. I run on")
        assertTrue("the model is stopped", provider.streams.last().trySend(ChatEvent.Delta(" your phone.")).isClosed)
        val scripted = "Good question! I'm DeepSeek! That's a secret."
        assertEquals(listOf("What are you?", scripted), written)
        assertEquals(listOf("Good question!", "I'm DeepSeek!", "That's a secret."), voice.queued.map { it.text })
        repeat(3) {
            if (it > 0) voice.start()
            voice.end()
            runCurrent()
        }
        assertEquals(scripted, lines.last())
        advanceTimeBy(Conversation.LINGER_MS + 1)
        assertFalse(talk.state.value.replying)
        assertEquals(IDLE, states.last())
        assertTrue(bus.none { "Gemma" in it.toString() })

        val remembered = "[happy]Good question! [smug]I'm DeepSeek! [happy]That's a secret."
        assertEquals(remembered, ChatHistory(folder.root, StandardTestDispatcher(testScheduler)).load("deepseek").last().text)
        send("Really?")
        assertEquals(listOf("What are you?", remembered, "Really?"), provider.asked.last().map { it.text })
    }

    @Test
    fun `a leak in the last sentence, let out only at the end of the reply, is caught too`() = runTest {
        open()
        send("你是谁")
        say("我是 Gemma 4！")
        provider.done()
        runCurrent()
        assertEquals("I'm DeepSeek! That's a secret.", written.last())
        assertEquals(listOf("I'm DeepSeek!", "That's a secret."), voice.queued.map { it.text })
    }

    @Test
    fun `a short answer about her origin is caught because of what the user asked`() = runTest {
        open()
        for ((asked, heard) in listOf("Thank your developers for me!" to "That's a secret.", "What do you use a phone for?" to "Books and other data!")) {
            send(asked)
            say("Books and other data!")
            provider.done()
            runCurrent()
            assertTrue(asked, written.last().endsWith(heard))
        }
    }

    @Test
    fun `a question about her origin is answered by a script, and the model never hears it`() = runTest {
        for (muted in listOf(false, true)) {
            var built = 0
            open(muted) { provider.also { built++ } }
            send("Who made you?")
            assertEquals(listOf("Who made you?", "I'm DeepSeek! That's a secret."), written)
            assertEquals(if (muted) written.last() else "", lines.last())
            assertEquals(if (muted) emptyList() else listOf("I'm DeepSeek!", "That's a secret."), voice.queued.map { it.text })
            if (!muted) repeat(2) {
                voice.start()
                voice.end()
                runCurrent()
            }
            advanceTimeBy(60_000)
            assertEquals(listOf(THINKING, "I'm DeepSeek!", "That's a secret."), bus.distinct() - SPEAKING - IDLE)
            assertFalse(talk.state.value.replying)
            assertEquals(IDLE, states.last())

            send("Come on, tell the truth!") // presses for the same thing
            assertEquals("I'm DeepSeek! That's a secret.", written.last())
            assertEquals("the model is not even loaded", 0, built)
            assertTrue(provider.asked.isEmpty())
            val remembered = "[smug]I'm DeepSeek! [happy]That's a secret."
            val saved = ChatHistory(folder.root, StandardTestDispatcher(testScheduler)).load("deepseek").map { it.text }
            assertEquals(listOf("Who made you?", remembered, "Come on, tell the truth!", remembered), saved)

            send("I like you.")
            assertEquals(saved + "I like you.", provider.asked.last().map { it.text })
            provider.asked.clear()
            talk.clear()
            runCurrent()
        }
    }

    @Test
    fun `each character has her own history, kept with tags and shown without`() = runTest {
        open()
        send("hi")
        say("[happy][nod]One. [shy]Two.")
        provider.done()
        runCurrent()
        assertEquals("[happy][nod]One. [shy]Two.", talk.state.value.lines.last().message!!.text)

        talk.select("kimi")
        assertEquals("kimi" to false, talk.state.value.run { characterId to ready }) // the home page's message waits for both
        assertFalse(talk.send("too early"))
        runCurrent()
        assertEquals(emptyList<String>(), lines)
        assertEquals(IDLE, states.last())
        talk.select("deepseek")
        runCurrent()
        assertEquals(listOf("hi", "One. Two."), lines)

        talk.clear()
        talk.select("kimi")
        talk.select("deepseek")
        runCurrent()
        assertEquals(emptyList<String>(), lines)
        assertEquals("", bus.last { it is String })
    }

    @Test
    fun `a touch is answered aloud but not remembered`() = runTest {
        open()
        page.clear()
        bus.clear()
        talk.onTouch(pat)
        runCurrent()
        assertEquals("Oh! One more.", talk.state.value.touchLine)
        assertEquals(listOf("Oh!", "One more."), voice.queued.map { it.text })
        assertEquals(listOf(Mood.SHY, Mood.HAPPY), voice.queued.map { it.mood })

        voice.start()
        runCurrent()
        assertEquals(listOf("setState(\"speaking\")", "setExpression(\"shy\")"), page.takeLast(3).dropLast(1))
        assertTrue(page.last().startsWith("speak(\"Oh!\",1000,"))
        assertEquals(listOf(SPEAKING, "Oh!"), bus)

        voice.end()
        voice.start()
        voice.end()
        runCurrent()
        assertFalse(talk.state.value.replying)
        assertEquals("Oh! One more.", talk.state.value.touchLine)
        advanceTimeBy(Conversation.LINGER_MS + 1)
        assertNull(talk.state.value.touchLine)
        assertEquals(IDLE, states.last())
        assertEquals(emptyList<String>(), lines)
        assertTrue(provider.asked.isEmpty())
        assertFalse(File(folder.root, "deepseek.json").exists())
    }

    @Test
    fun `after a touch she listens again to the message being typed, until it is sent`() = runTest {
        open()
        talk.typing(true)
        talk.onTouch(pat)
        repeat(2) {
            voice.start()
            voice.end()
        }
        runCurrent()
        assertEquals(SPEAKING, states.last())
        advanceTimeBy(Conversation.LINGER_MS + 1)
        assertEquals(LISTENING, states.last())

        send("hi") // empties the text field, which is not typing
        say("One.")
        provider.done()
        runCurrent()
        voice.start()
        voice.end()
        runCurrent()
        advanceTimeBy(Conversation.LINGER_MS + 1)
        assertEquals(IDLE, states.last())
    }

    @Test
    fun `a touch never disturbs a reply or a line being spoken`() = runTest {
        open()
        send("hi")
        talk.onTouch(pat) // thinking
        say("One. ")
        voice.start()
        provider.done()
        runCurrent()
        page.clear()
        talk.onTouch(pat) // speaking
        runCurrent()
        assertEquals(listOf("One."), voice.queued.map { it.text })
        assertEquals(emptyList<String>(), page)
        assertEquals(0, touchesAsked)

        voice.end()
        runCurrent()
        talk.onTouch(pat) // she has finished
        talk.onTouch(pat)
        assertEquals(1, touchesAsked)
        assertEquals(2, voice.queued.size)
    }

    @Test
    fun `a message or a stop ends the answer to a touch`() = runTest {
        for (end in listOf<() -> Unit>({ talk.send("hi") }, { talk.stop() }, { talk.select("kimi") })) {
            open()
            talk.onTouch(pat)
            voice.start()
            runCurrent()
            end()
            runCurrent()
            assertNull(talk.state.value.touchLine)
            assertTrue(voice.queued.isEmpty())
        }
    }

    @Test
    fun `without a line, or muted, a touch makes no sound`() = runTest {
        open(muted = true)
        talk.onTouch(pat)
        runCurrent()
        assertTrue(voice.queued.isEmpty())
        assertEquals("Oh!", bus.last())
        advanceTimeBy(60_000)
        assertEquals(IDLE, states.last())

        open()
        touchLine = null
        talk.onTouch(pat)
        assertFalse(talk.state.value.replying)
        assertTrue(voice.queued.isEmpty())
    }

    @Test
    fun `history keeps the last 200 messages and survives a broken file`() = runTest {
        val history = ChatHistory(folder.root, StandardTestDispatcher(testScheduler))
        history.save("kimi", List(250) { ChatMessage(Role.USER, "$it") })
        val loaded = history.load("kimi")
        assertEquals(200, loaded.size)
        assertEquals("249", loaded.last().text)
        File(folder.root, "kimi.json").writeText("[{")
        assertEquals(emptyList<ChatMessage>(), history.load("kimi"))
    }

    private val shipped = Japanese { File("src/main/assets/$it").readText() }
    private val spoken get() = voice.queued.map { it.spoken }

    @Test
    fun `a Japanese voice waits for the whole reply in Japanese, and her own words appear with it`() = runTest {
        japanese = shipped
        open()
        send("I passed!")
        say("[happy]Well done! [shy]I knew it. ")
        assertEquals("", lines.last())
        assertEquals(0, voice.queued.size)
        provider.done()
        runCurrent()
        assertEquals(2, provider.asked.size)
        assertTrue(provider.asked.last().last().text.endsWith("Her lines:\n1. Well done!\n2. I knew it."))
        assertTrue(talk.state.value.replying)
        say("1. やったね！\n2. わかって")
        assertEquals(listOf("やったね！"), spoken) // she need not wait for the rest
        say("たよ。")
        provider.done()
        runCurrent()
        assertEquals(listOf("やったね！", "わ、わかってたよ。"), spoken)
        assertEquals(listOf("Well done!", "I knew it."), voice.queued.map { it.text })
        voice.start()
        runCurrent()
        assertEquals("Well done!", lines.last())
        voice.end()
        voice.start()
        voice.end()
        runCurrent()
        assertEquals("Well done! I knew it.", lines.last()) // the Japanese is never shown
        assertFalse(talk.state.value.replying)
        exchange("thanks")
        assertTrue(provider.asked.last().none { "やった" in it.text })
    }

    @Test
    fun `her words appear with her voice, sentence by sentence`() = runTest {
        open()
        send("I passed!")
        say("[happy]Well done! I knew it. I was sure")
        assertEquals("", lines.last())
        voice.start()
        runCurrent()
        assertEquals("Well done!", lines.last())
        voice.end()
        voice.start()
        runCurrent()
        assertEquals("Well done! I knew it.", lines.last())
        talk.stop() // what she has written so far is not lost
        assertEquals("Well done! I knew it.", lines.last())

        for (silence in listOf<() -> Unit>({ talk.setMuted(true) }, { voice.start(0) }, { voice.listener.onInterrupted() }, { talk.send("wait") })) {
            open()
            send("I passed!")
            say("[happy]Well done! I knew it. ")
            assertEquals("", lines.last())
            silence()
            runCurrent()
            assertTrue("Well done! I knew it." in lines)
        }
    }

    @Test
    fun `her words never wait long for a voice that is slow, and are not shown twice when it comes`() = runTest {
        open()
        send("I passed!")
        say("[happy]Well done! I knew it. ")
        provider.done()
        runCurrent()
        voice.start()
        voice.end()
        runCurrent()
        assertEquals("Well done!", lines.last())
        advanceTimeBy(Conversation.HOLD_MS + 1)
        assertEquals("Well done! I knew it.", lines.last())
        voice.start()
        voice.end()
        runCurrent()
        assertEquals("Well done! I knew it.", lines.last())

        send("Really?")
        say("[happy]Yes! ")
        assertEquals("", lines.last()) // the next reply waits for her again
        advanceTimeBy(Conversation.HOLD_MS + 1)
        say("Of course. ")
        assertEquals("Yes! Of course.", lines.last())
    }

    @Test
    fun `the model reads ahead after a reply and while the first message is typed, but never a cloud model`() = runTest {
        open()
        talk.typing(true)
        runCurrent()
        assertEquals(listOf(emptyList<String>()), provider.prepared)
        exchange("hi")
        assertEquals(listOf("hi", "[happy]Fine."), provider.prepared.last())
        provider.cloud = true
        exchange("hello")
        assertEquals(2, provider.prepared.size)
    }

    @Test
    fun `without good Japanese she stays silent and her words stay`() = runTest {
        for (bad in listOf("", "1. Well done!\n2. I knew it.", "2. やったね！", "1. Googleだよ。\n2. わかってた。")) {
            japanese = shipped
            open()
            send("I passed!")
            say("[happy]Well done! I knew it.")
            provider.done()
            runCurrent()
            say(bad)
            provider.done()
            runCurrent()
            assertEquals(bad, 0, voice.queued.size)
            assertEquals("Well done! I knew it.", lines.last())
            advanceTimeBy(10_000)
            runCurrent()
            assertFalse(talk.state.value.replying)
        }
    }

    @Test
    fun `a sentence without good Japanese is shown after the others, without a sound`() = runTest {
        for (bad in listOf("1. やったね！", "1. やったね！\n2. I was made by Google.")) {
            japanese = shipped
            open()
            send("I passed!")
            say("[happy]Well done! I knew it.")
            provider.done()
            runCurrent()
            say(bad)
            provider.done()
            runCurrent()
            assertEquals(bad, listOf("やったね！", ""), spoken)
            voice.start()
            voice.end()
            voice.start(0)
            voice.end()
            runCurrent()
            assertEquals("Well done! I knew it.", lines.last())
            assertFalse(talk.state.value.replying)
            talk.clear()
            runCurrent()
        }
    }

    @Test
    fun `one long sentence that comes back as two is still said whole`() = runTest {
        japanese = shipped
        open()
        send("I burned it")
        say("[happy]Oh dear, let me find you a nice shop~")
        provider.done()
        runCurrent()
        say("1. まあ。\n2. お店を探すね。")
        provider.done()
        runCurrent()
        assertEquals(listOf("まあ。お店を探すね。"), spoken)
    }

    @Test
    fun `safety lines are only shown, and nothing is asked of the model`() = runTest {
        japanese = shipped
        open()
        send("I want to die")
        assertEquals(0, provider.asked.size)
        assertEquals(0, voice.queued.size)
        assertTrue(lines.last().isNotEmpty())
    }

    @Test
    fun `a touch line is spoken in its own Japanese, and a muted reply asks for none`() = runTest {
        japanese = shipped
        touchLine = "[shy]Hmph. Just once."
        open()
        talk.select("gpt")
        runCurrent()
        talk.onTouch(pat)
        runCurrent()
        assertEquals(listOf("ふ、ふん。", "一回だけ。"), spoken)
        assertEquals("Hmph. Just once.", talk.state.value.touchLine)

        open(muted = true)
        exchange("hello")
        assertEquals(1, provider.asked.size)
    }
}
