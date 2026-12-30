package dev.aichan.companion.voice

import dev.aichan.companion.core.perform.Mood
import dev.aichan.companion.core.perform.Segment
import dev.aichan.companion.core.voice.Pcm
import dev.aichan.companion.core.voice.TtsEngine
import dev.aichan.companion.core.voice.VoiceSpec
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class SpeechQueueTest {
    private val log = mutableListOf<String>()

    private inner class FakeEngine(override val id: String, val make: suspend (String) -> Pcm = { sound }) : TtsEngine {
        override suspend fun isReady() = true
        override suspend fun synthesize(text: String, voice: VoiceSpec, mood: Mood): Pcm {
            log += "$id $text $mood"
            return make(text)
        }
    }

    private inner class FakeSink(val fails: Boolean = false) : AudioSink {
        override var onInterrupted: () -> Unit = {}
        var releases = 0
        var playing = false
        override suspend fun play(pcm: Pcm, onStart: () -> Unit) {
            if (fails) throw IOException("no output")
            playing = true
            try {
                onStart()
                delay(pcm.durationMs)
            } finally {
                playing = false
            }
        }
        override fun release() { releases++ }
    }

    private val listener = object : SpeechQueue.Listener {
        override fun onStart(segment: Segment, durationMs: Long, envelope: FloatArray, stepMs: Int) {
            log += "start ${segment.text} $durationMs ${envelope.size} $stepMs"
        }
        override fun onEnd(segment: Segment) { log += "end ${segment.text}" }
        override fun onIdle() { log += "idle" }
        override fun onError(message: String) { log += "error $message" }
    }

    private val sound = Pcm(FloatArray(1600) { 0.5f }, 16000) // 100 ms
    private fun say(text: String, mood: Mood? = Mood.HAPPY) = Segment(text, mood, emptyList())

    private fun TestScope.queue(vararg engines: TtsEngine, sink: AudioSink = FakeSink()) =
        SpeechQueue(backgroundScope, sink, listener) { engines.map { Speaker(it, VoiceSpec(it.id, "v", 1f)) } }

    @Test
    fun `speaks in order and prepares exactly one ahead`() = runTest {
        val sink = FakeSink()
        val queue = queue(FakeEngine("e"), sink = sink)
        listOf("a", "b", "c").forEach { queue.enqueue(say(it)) }
        runCurrent()
        assertEquals(listOf("e a HAPPY", "start a 100 5 20", "e b HAPPY"), log.sortedBy { it == "e b HAPPY" })
        advanceTimeBy(101)
        assertTrue("e c HAPPY" in log)
        advanceUntilIdleNow()
        assertEquals(
            listOf("start a 100 5 20", "end a", "start b 100 5 20", "end b", "start c 100 5 20", "end c", "idle"),
            log.filterNot { it.startsWith("e ") },
        )
        assertEquals(1, sink.releases)
    }

    // backgroundScope work is not run by advanceUntilIdle.
    private fun TestScope.advanceUntilIdleNow() {
        advanceTimeBy(10_000)
        runCurrent()
    }

    @Test
    fun `a segment without words only changes the face, in its turn`() = runTest {
        val queue = queue(FakeEngine("e"))
        listOf("a", "", "……").forEach { queue.enqueue(say(it, mood = null)) }
        advanceUntilIdleNow()
        assertEquals(
            listOf("e a DEFAULT", "start a 100 5 20", "end a", "start  0 0 20", "end ", "start …… 0 0 20", "end ……", "idle"),
            log,
        )
    }

    @Test
    fun `stop silences, clears the queue and lets nothing through afterwards`() = runTest {
        val sink = FakeSink()
        val queue = queue(FakeEngine("e"), sink = sink)
        listOf("a", "b", "c").forEach { queue.enqueue(say(it)) }
        advanceTimeBy(50)
        queue.stop()
        queue.stop()
        log.clear()
        runCurrent()
        assertEquals(false, sink.playing)
        advanceUntilIdleNow()
        assertEquals(emptyList<String>(), log)

        queue.enqueue(say("d"))
        advanceUntilIdleNow()
        assertEquals(listOf("e d HAPPY", "start d 100 5 20", "end d", "idle"), log)
    }

    @Test
    fun `stop does not wait for an engine that cannot be cancelled`() = runTest {
        val native = CompletableDeferred<Unit>()
        val queue = queue(FakeEngine("e") { if (it == "old") withContext(NonCancellable) { native.await() }; sound }, FakeEngine("system"))
        queue.enqueue(say("old"))
        runCurrent()
        queue.stop()
        queue.enqueue(say("new"))
        advanceUntilIdleNow()
        native.complete(Unit)
        advanceUntilIdleNow()
        assertEquals(listOf("e old HAPPY", "e new HAPPY", "start new 100 5 20", "end new", "idle"), log)
    }

    @Test
    fun `cancelling a slow engine is not a failure`() = runTest {
        val queue = queue(FakeEngine("e") { awaitCancellation() }, FakeEngine("system"))
        queue.enqueue(say("a"))
        runCurrent()
        queue.stop()
        advanceUntilIdleNow()
        assertEquals(listOf("e a HAPPY"), log)
    }

    @Test
    fun `a failing engine falls back once and says why`() = runTest {
        val queue = queue(FakeEngine("cloud") { throw IOException("no credit") }, FakeEngine("system"))
        queue.enqueue(say("a"))
        advanceUntilIdleNow()
        assertEquals(listOf("cloud a HAPPY", "error no credit", "system a HAPPY", "start a 100 5 20", "end a", "idle"), log)
    }

    @Test
    fun `with no voice at all the show goes on`() = runTest {
        val silent = FakeEngine("system") { Pcm(FloatArray(0), 16000) }
        val queue = queue(FakeEngine("cloud") { throw IOException("offline") }, silent)
        queue.enqueue(say("a"))
        queue.enqueue(say("b"))
        advanceUntilIdleNow()
        assertEquals(2, log.count { it == "error offline" })
        assertEquals(listOf("start a 0 0 20", "end a", "start b 0 0 20", "end b", "idle"), log.filter { it.startsWith("start") || it.startsWith("end") || it == "idle" })
    }

    @Test
    fun `a broken audio output still starts and ends each segment once`() = runTest {
        val queue = queue(FakeEngine("e"), sink = FakeSink(fails = true))
        queue.enqueue(say("a"))
        advanceUntilIdleNow()
        assertEquals(listOf("e a HAPPY", "error no output", "start a 0 0 20", "end a", "idle"), log)
    }

    @Test
    fun `another app taking the sound ends it with idle`() = runTest {
        val sink = FakeSink()
        val queue = queue(FakeEngine("e"), sink = sink)
        queue.enqueue(say("a"))
        advanceTimeBy(50)
        sink.onInterrupted()
        advanceUntilIdleNow()
        assertEquals(listOf("e a HAPPY", "start a 100 5 20", "idle"), log)
        assertEquals(false, sink.playing)
    }

    @Test
    fun `an interrupted queue prepares nothing more and says so once`() = runTest {
        val native = CompletableDeferred<Unit>()
        val queue = queue(FakeEngine("e") { withContext(NonCancellable) { native.await() }; sound }, FakeEngine("system"))
        listOf("a", "b").forEach { queue.enqueue(say(it)) }
        runCurrent()
        queue.interrupt()
        queue.interrupt()
        native.complete(Unit)
        advanceUntilIdleNow()
        assertEquals(listOf("e a HAPPY", "idle"), log)
    }
}
