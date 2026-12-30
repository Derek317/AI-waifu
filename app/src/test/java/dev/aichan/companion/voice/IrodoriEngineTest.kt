package dev.aichan.companion.voice

import dev.aichan.companion.core.perform.Mood
import dev.aichan.companion.core.voice.Pcm
import dev.aichan.companion.core.voice.VoiceSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.security.MessageDigest
import java.util.Base64
import kotlin.concurrent.thread

class IrodoriEngineTest {
    @get:Rule val temp = TemporaryFolder()

    private fun catalog(name: String) = File("src/main/assets/catalog/$name.json").readText()
    private val voices = IrodoriVoices.parse(catalog("voices"))

    /** Answers requests as the program does. [answer] writes lines for each one. */
    private class FakeProgram(answer: (JsonObject, (String) -> Unit) -> Unit) : Process() {
        val asked = mutableListOf<JsonObject>()
        var destroyed = false
        private val requests = PipedInputStream(1 shl 16)
        private val input = PipedOutputStream(requests)
        private val answers = PipedInputStream(1 shl 20)
        private val output = PipedOutputStream(answers)

        init {
            thread(isDaemon = true) {
                val tell = { line: String -> output.write((line + "\n").encodeToByteArray()); output.flush() }
                runCatching {
                    tell("""{"type":"ready","protocol":4}""")
                    requests.bufferedReader().forEachLine { line -> Json.parseToJsonElement(line).jsonObject.let { asked += it; answer(it, tell) } }
                }
                output.close()
            }
        }

        override fun getOutputStream() = input
        override fun getInputStream() = answers
        override fun getErrorStream() = PipedInputStream()
        override fun waitFor() = 0
        override fun exitValue() = 0
        override fun destroy() { destroyed = true; input.close() }
    }

    private val JsonObject.id get() = getValue("id").jsonPrimitive.content
    private fun chunk(id: String, vararg samples: Int) = samples.flatMap { listOf(it.toByte(), (it shr 8).toByte()) }.toByteArray()
        .let { """{"type":"chunk","id":"$id","seq":0,"pcm":"${Base64.getEncoder().encodeToString(it)}"}""" }
    private fun end(id: String) = """{"type":"end","id":"$id","stop":"complete"}"""
    private val anna = VoiceSpec("irodori", "gpt", 1f)

    @Test
    fun `asks in her own voice and mood, and joins the pieces`() = runBlocking {
        val program = FakeProgram { it, tell -> tell(chunk(it.id, 16384, -32768)); tell(chunk(it.id, 0, -1)); tell(end(it.id)) }
        val pcm = IrodoriEngine(IrodoriModel({ true }) { program }, voices).synthesize("ありがとう🎉", anna, Mood.HAPPY)
        assertEquals(listOf(0.5f, -1f, 0f, -1 / 32768f), pcm.samples.toList())
        assertEquals(48_000, pcm.sampleRate)
        val asked = program.asked.single()
        assertEquals("[delighted, laughing]ありがとう", asked.getValue("text").jsonPrimitive.content)
        assertEquals("gpt", asked.getValue("voice").jsonPrimitive.content)
        assertTrue(asked.getValue("instructions").jsonPrimitive.content.startsWith("落ち着いて"))
    }

    @Test
    fun `the sound of a stopped sentence never reaches the next one`() = runBlocking {
        val program = FakeProgram { it, tell ->
            if (it.id == "1") Thread.sleep(300)
            tell(chunk(it.id, it.id.toInt())); tell(end(it.id))
        }
        val model = IrodoriModel({ true }) { program }
        val stopped = launch(Dispatchers.Default) { model.synthesize(voices.request("gpt", Mood.DEFAULT, "一")) }
        delay(100)
        stopped.cancelAndJoin()
        assertEquals(listOf(2 / 32768f), model.synthesize(voices.request("gpt", Mood.DEFAULT, "二")).samples.toList())
    }

    @Test
    fun `a program that died is started again for the next sentence`() = runBlocking {
        val programs = ArrayDeque(listOf(FakeProgram { _, _ -> throw IOException() }, FakeProgram { it, tell -> tell(chunk(it.id, 1)); tell(end(it.id)) }))
        val dead = programs.first()
        val model = IrodoriModel({ true }) { programs.removeFirst() }
        assertThrows(IOException::class.java) { runBlocking { model.synthesize(voices.request("gpt", Mood.DEFAULT, "一")) } }
        assertTrue(dead.destroyed)
        assertEquals(1, model.synthesize(voices.request("gpt", Mood.DEFAULT, "二")).samples.size)
    }

    @Test
    fun `a request the program cannot read is an error, not an endless wait`() {
        val model = IrodoriModel({ true }) { FakeProgram { _, tell -> tell("""{"type":"error","error":{"code":"x"}}""") } }
        assertThrows(IOException::class.java) { runBlocking { model.synthesize(voices.request("gpt", Mood.DEFAULT, "一")) } }
    }

    @Test
    fun `a mood is prepared once, and again after the program was let go`() = runBlocking {
        val programs = mutableListOf<FakeProgram>()
        val model = IrodoriModel({ true }) { FakeProgram { it, tell -> tell(chunk(it.id, 1)); tell(end(it.id)) }.also { programs += it } }
        val engine = IrodoriEngine(model, voices)
        repeat(2) { engine.prepare(anna, Mood.HAPPY) }
        engine.prepare(anna, Mood.SHY)
        assertEquals(2, programs.single().asked.size)
        model.release()
        engine.prepare(anna, Mood.HAPPY)
        assertEquals(1, programs.last().asked.size)
        assertEquals(2, programs.size)
    }

    @Test
    fun `a program that hangs is ended, as her words wait for it`() {
        val program = FakeProgram { _, _ -> }
        val model = IrodoriModel({ true }, limitMs = 100) { program }
        assertThrows(IOException::class.java) { runBlocking { model.synthesize(voices.request("gpt", Mood.DEFAULT, "一")) } }
        assertTrue(program.destroyed)
    }

    @Test
    fun `a line that ends mid-sound is made again a little longer`() = runBlocking {
        val loud = IntArray(4800) { if (it % 2 == 0) 9000 else -9000 }
        val program = FakeProgram { it, tell ->
            tell(chunk(it.id, *(if ("duration_scale" in it) loud + IntArray(2400) else loud))); tell(end(it.id))
        }
        val pcm = IrodoriEngine(IrodoriModel({ true }) { program }, voices).synthesize("うん。", anna, Mood.DEFAULT)
        assertEquals(7200, pcm.samples.size)
        assertEquals(listOf(null, "1.1"), program.asked.map { it["duration_scale"]?.jsonPrimitive?.content })
        assertFalse(endsCut(Pcm(FloatArray(0), 48_000)))
    }

    @Test
    fun `every character has a voice, every mood a tag, and the voice files are there`() {
        assertEquals(VoiceCatalog.parse(catalog("voices")).characters.keys, voices.characters)
        voices.characters.forEach { who ->
            assertEquals("GGUF", File("src/main/assets/irodori/$who.voice.gguf").readBytes().take(4).toByteArray().decodeToString())
            Mood.entries.forEach { assertTrue(voices.request(who, it, "あ").getValue("text").jsonPrimitive.content.matches(Regex("""\[.+]あ"""))) }
        }
    }

    @Test
    fun `the shipped download is one checked file from one pinned commit`() {
        val file = IrodoriFiles.parse(catalog("voice-models")).files.single()
        assertTrue(file.sha256.matches(Regex("[0-9a-f]{64}")) && file.sizeBytes > 0)
        assertTrue(file.url.matches(Regex("https://huggingface.co/sakasegawa/[^/]+/resolve/[0-9a-f]{40}/[^/]+\\.gguf")))
    }

    @Test
    fun `emoji and private characters are not spoken, everything else is`() {
        assertEquals("好耶！", "好耶！🎉😅👍🏽👩‍💻❤️🇭🇰1️⃣".replace(NOT_SPOKEN, "").removeSuffix("1"))
        assertEquals("ab", "a\uE004b".replace(NOT_SPOKEN, ""))
        "25°C ≤ 30℃, 50% → 2 × 3 = 6… “嗯”～".let { assertEquals(it, it.replace(NOT_SPOKEN, "")) }
    }

    private fun store(server: MockWebServer, vararg bodies: Pair<String, String>) = IrodoriStore(
        File(temp.root, "models"),
        IrodoriFiles("z", bodies.map { (name, body) ->
            val hash = MessageDigest.getInstance("SHA-256").digest(body.toByteArray()).joinToString("") { "%02x".format(it) }
            ModelFile(name, server.url("/$name").toString(), body.length.toLong(), hash)
        }),
    )

    @Test
    fun `install every file, then delete`() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            listOf("one", "two").forEach { server.enqueue(MockResponse.Builder().body(it).build()) }
            val store = store(server, "a" to "one", "b" to "two")
            assertEquals(6L, store.sizeBytes)
            store.install()
            assertEquals(ModelState.Ready, store.state.value)
            assertEquals("two", File(store.folder!!, "b").readText())
            store.delete()
            assertNull(store.folder)
            assertEquals(ModelState.Missing, store.state.value)
        }
    }

    @Test
    fun `a failure halfway is not an installed model, and the next try fetches only what is missing`() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse.Builder().body("one").build())
            server.enqueue(MockResponse.Builder().code(503).build())
            server.enqueue(MockResponse.Builder().body("two").build())
            val store = store(server, "a" to "one", "b" to "two")
            store.install()
            assertTrue((store.state.value as ModelState.Failed).resumable)
            assertNull(store.folder)
            store.install()
            assertEquals(ModelState.Ready, store.state.value)
            assertEquals(3, server.requestCount)
        }
    }
}
