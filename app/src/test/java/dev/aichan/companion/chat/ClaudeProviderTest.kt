package dev.aichan.companion.chat

import dev.aichan.companion.core.chat.ChatEvent
import dev.aichan.companion.core.chat.ChatMessage
import dev.aichan.companion.core.chat.Role
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

class ClaudeProviderTest {
    private val server = MockWebServer()
    private val history = listOf(ChatMessage(Role.ASSISTANT, "cut from an older talk"), ChatMessage(Role.USER, "hi"), ChatMessage(Role.ASSISTANT, "[happy]Hello!"), ChatMessage(Role.USER, "你好"))

    @Before
    fun start() = server.start()

    @After
    fun stop() = server.close()

    private fun event(type: String, rest: String = "") = "event: $type\ndata: {\"type\":\"$type\"$rest}\n\n"
    private fun words(text: String) = event("content_block_delta", ",\"index\":1,\"delta\":{\"type\":\"text_delta\",\"text\":\"$text\"}")
    private fun stop(reason: String) = event("message_delta", ",\"delta\":{\"stop_reason\":\"$reason\"}") + event("message_stop")

    private fun reply(body: String, code: Int = 200, model: String = ClaudeProvider.DEFAULT_MODEL, key: String? = "test-key"): List<ChatEvent> {
        server.enqueue(MockResponse.Builder().code(code).chunkedBody(body, 3).build())
        return runBlocking { ClaudeProvider(model, server.url("/").toString().trimEnd('/')) { key }.stream("Be kind.", history).toList() }
    }

    @Test
    fun `streams the words and nothing else`() {
        val body = event("message_start", ",\"message\":{\"id\":\"m\"}") + event("ping") +
            event("content_block_delta", ",\"index\":0,\"delta\":{\"type\":\"thinking_delta\",\"thinking\":\"secret\"}") +
            words("[happy]你好") + words("呀！") + stop("end_turn")
        assertEquals(listOf(ChatEvent.Delta("[happy]你好"), ChatEvent.Delta("呀！"), ChatEvent.Done), reply(body))
        assertEquals(ChatEvent.Done, reply(words("Hi") + stop("max_tokens")).last())
    }

    @Test
    fun `sends the prompt, the history and the key, and lets only Haiku skip thinking`() {
        reply(stop("end_turn"))
        val request = server.takeRequest()
        assertEquals("/v1/messages", request.url.encodedPath)
        assertEquals("test-key", request.headers["x-api-key"])
        assertEquals("2026-10-21", request.headers["anthropic-version"])
        val body = Json.parseToJsonElement(request.body!!.utf8()).jsonObject
        assertEquals("claude-haiku-5-5", body["model"]!!.jsonPrimitive.content)
        assertEquals("Be kind.", body["system"]!!.jsonPrimitive.content)
        assertEquals("disabled", body["thinking"]!!.jsonObject["type"]!!.jsonPrimitive.content)
        assertEquals(listOf("user", "assistant", "user"), body["messages"]!!.jsonArray.map { it.jsonObject["role"]!!.jsonPrimitive.content })

        reply(stop("end_turn"), model = "claude-sonnet-5-6")
        val other = Json.parseToJsonElement(server.takeRequest().body!!.utf8()).jsonObject
        assertFalse("thinking" in other) // refused by the others
        assertEquals("low", other["output_config"]!!.jsonObject["effort"]!!.jsonPrimitive.content)
    }

    /** Claude refuses a talk that begins or ends with her, or an empty message. */
    @Test
    fun `what the app really sends begins and ends with the user`() {
        val talk = List(61) { i ->
            val role = if (i % 2 == 0) Role.USER else Role.ASSISTANT
            ChatLine(role, "line $i", ChatMessage(role, "[happy]line $i"))
        }
        val persona = PersonaStore.parse(File("src/main/assets/personas/gpt.persona.md").readText())
        val chat = Conversation.forModel(talk)
        assertEquals(Role.ASSISTANT, chat.first().role) // else this test shows nothing
        val note = MemoryNote.request(talk.map { it.message!! }.take(20), ReplyLanguage.ENGLISH)
        for (asked in listOf(PromptBuilder.prompt(persona, emptyList(), chat, ReplyLanguage.AUTO, "- Name: Alex"), note)) {
            server.enqueue(MockResponse.Builder().body(stop("end_turn")).build())
            runBlocking { ClaudeProvider(baseUrl = server.url("/").toString().trimEnd('/')) { "k" }.stream(asked.system, asked.messages).toList() }
            val sent = Json.parseToJsonElement(server.takeRequest().body!!.utf8()).jsonObject["messages"]!!.jsonArray.map { it.jsonObject }
            assertEquals("user", sent.first()["role"]!!.jsonPrimitive.content)
            assertEquals("user", sent.last()["role"]!!.jsonPrimitive.content)
            assertTrue(sent.none { it["content"]!!.jsonPrimitive.content.isBlank() })
        }
    }

    @Test
    fun `endings that are no endings, and refusals, are errors in plain words`() {
        val secret = ",\"error\":{\"type\":\"overloaded_error\",\"message\":\"secret\"}"
        val expected = listOf(
            (words("Hi") to 200) to "cut off",
            (words("Hi") + stop("refusal") to 200) to "declined",
            (words("Hi") + event("error", secret) to 200) to "problem",
            ("{\"type\":\"error\"$secret}" to 529) to "busy",
            ("{\"type\":\"error\"$secret}" to 401) to "key",
            ("{\"type\":\"error\"$secret}" to 400) to "credit",
            ("{\"type\":\"error\"$secret}" to 403) to "region",
        )
        for ((reply, word) in expected) {
            val error = reply(reply.first, reply.second).last() as ChatEvent.Error
            assertTrue(error.message, word in error.message)
            assertFalse("secret" in error.message)
        }
    }

    @Test
    fun `a missing or unusable key is said without a request, and never repeated`() {
        for (key in listOf(null, "", "sécret")) {
            val error = reply("", key = key).single() as ChatEvent.Error
            assertTrue("key" in error.message)
            assertFalse("sécret" in error.message)
        }
        assertEquals(0, server.requestCount)
        assertTrue(ClaudeProvider { null }.cloud) // so self-harm messages are kept from it
    }
}
