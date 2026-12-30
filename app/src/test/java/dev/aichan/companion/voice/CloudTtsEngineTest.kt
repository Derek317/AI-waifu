package dev.aichan.companion.voice

import dev.aichan.companion.core.perform.Mood
import dev.aichan.companion.core.voice.VoiceSpec
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class CloudTtsEngineTest {
    @get:Rule val temp = TemporaryFolder()

    private val profile = VoiceCatalog.parse(File("src/main/assets/catalog/voices.json").readText())
        .profile("claude", EngineId.CLOUD)

    private fun engine(url: String, key: String? = "test-key") =
        CloudTtsEngine({ CloudAccount(url, VoiceSettings.DEFAULT_MODEL, key) }, profile, { null })

    private fun speak(engine: CloudTtsEngine) = runBlocking { engine.synthesize("你好", VoiceSpec("cloud", "v:anna", 1f), Mood.HAPPY) }

    private fun request(model: String, reference: Reference? = null) = Json.parseToJsonElement(
        CloudTtsEngine.speechRequest(model, "Hi", VoiceSpec("cloud", "v:anna", 1f), 1.08f, "Gladly.", reference),
    ).jsonObject

    @Test
    fun `the instruction goes only to a model that understands it`() {
        assertEquals("Gladly.<|endofprompt|>Hi", request("FunAudioLLM/CosyVoice2-0.5B").getValue("input").jsonPrimitive.content)
        assertEquals("Hi", request("fishaudio/fish-speech-1.5").getValue("input").jsonPrimitive.content)
    }

    @Test
    fun `a clip replaces the preset voice`() {
        val clip = temp.newFile("claude.mpeg").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val body = request("FunAudioLLM/CosyVoice2-0.5B", Reference(clip, "words"))
        assertEquals("", body.getValue("voice").jsonPrimitive.content)
        val reference = body.getValue("references").jsonArray.single().jsonObject
        assertEquals("data:audio/mpeg;base64,AQID", reference.getValue("audio").jsonPrimitive.content)
        assertEquals("words", reference.getValue("text").jsonPrimitive.content)
    }

    @Test
    fun `sends the key and reports refusals in plain words`() {
        MockWebServer().use { server ->
            server.start()
            val url = server.url("/v1").newBuilder().host("localhost").build().toString()
            listOf(401 to "refused", 402 to "credit", 429 to "Too many").forEach { (code, words) ->
                server.enqueue(MockResponse.Builder().code(code).build())
                val error = assertThrows(IOException::class.java) { speak(engine(url)) }
                assertTrue(error.message!!, words in error.message!!)
                val sent = server.takeRequest()
                assertEquals("/v1/audio/speech", sent.url.encodedPath)
                assertEquals("Bearer test-key", sent.headers["Authorization"])
            }
        }
    }

    @Test
    fun `no key, or an address that would leak it, never reaches the network`() {
        listOf(
            engine("https://example.test/v1", key = null) to "Add your key for the cloud voice first",
            engine("http://example.test/v1") to "The cloud voice address must start with https://",
            engine("nonsense") to "The cloud voice address is not valid",
        ).forEach { (engine, message) ->
            assertEquals(message, assertThrows(IOException::class.java) { speak(engine) }.message)
        }
        val error = assertThrows(IOException::class.java) { speak(engine("https://example.test/v1", key = "secré\nt")) }
        assertEquals("The key for the cloud voice has characters that cannot be sent", error.message)
    }
}
