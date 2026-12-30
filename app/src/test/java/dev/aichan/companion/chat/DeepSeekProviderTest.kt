package dev.aichan.companion.chat

import dev.aichan.companion.core.chat.ChatEvent
import dev.aichan.companion.core.chat.ChatMessage
import dev.aichan.companion.core.chat.Role
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.ServerSocket
import java.net.SocketException
import java.net.SocketTimeoutException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

class DeepSeekProviderTest {
    private val server = MockWebServer()
    private val history = listOf(
        ChatMessage(Role.USER, "hi"),
        ChatMessage(Role.ASSISTANT, "[happy]Hello!"),
        ChatMessage(Role.USER, "你好"),
    )

    @Before
    fun start() = server.start()

    @After
    fun stop() = server.close()

    private fun provider(key: String? = "test-key") = DeepSeekProvider(server.url("/").toString()) { key }

    private fun reply(key: String? = "test-key") = runBlocking { provider(key).stream("Be kind.", history).toList() }

    private fun content(text: String) = """data: {"choices":[{"delta":{"content":"$text"}}]}""" + "\n\n"

    @Test
    fun `streams the words and nothing else, however the bytes are split`() {
        val body = ": keep-alive\n\n" +
            """data: {"choices":[{"delta":{"role":"assistant","content":null,"reasoning_content":"secret"}}]}""" + "\n\n" +
            content("[happy]你好") + content("") + content("呀！") +
            """data: {"choices":[],"usage":{"total_tokens":9}}""" + "\n\ndata: [DONE]\n\n"
        for (size in listOf(1, 2, 7, 10_000)) { // 1 and 2 also cut through the Chinese characters
            server.enqueue(MockResponse.Builder().chunkedBody(body, size).build())
            assertEquals(listOf(ChatEvent.Delta("[happy]你好"), ChatEvent.Delta("呀！"), ChatEvent.Done), reply())
        }
    }

    @Test
    fun `sends the key, the prompt and the history`() {
        server.enqueue(MockResponse.Builder().body("data: [DONE]\n\n").build())
        reply()
        val request = server.takeRequest()
        assertEquals("/chat/completions", request.url.encodedPath)
        assertEquals("Bearer test-key", request.headers["Authorization"])
        val body = Json.parseToJsonElement(request.body!!.utf8()).jsonObject
        assertEquals("deepseek-flash", body["model"]!!.jsonPrimitive.content)
        assertEquals("disabled", body["thinking"]!!.jsonObject["type"]!!.jsonPrimitive.content)
        assertEquals(
            listOf("system" to "Be kind.", "user" to "hi", "assistant" to "[happy]Hello!", "user" to "你好"),
            body["messages"]!!.jsonArray.map {
                it.jsonObject["role"]!!.jsonPrimitive.content to it.jsonObject["content"]!!.jsonPrimitive.content
            },
        )
    }

    @Test
    fun `turns error responses into messages without quoting the server`() {
        val expected = mapOf(401 to "key", 402 to "balance", 429 to "Too many", 500 to "busy", 503 to "busy", 418 to "418")
        for ((code, word) in expected) {
            server.enqueue(MockResponse.Builder().code(code).body("""{"error":{"message":"bad test-key"}}""").build())
            val error = reply().single() as ChatEvent.Error
            assertTrue(error.message, word in error.message)
            assertFalse("test-key" in error.message)
        }
    }

    @Test
    fun `an error or a cut inside the stream ends with an error`() {
        val endings = listOf("""data: {"error":{"message":"overloaded"}}""" + "\n\n", "", """data: {"choices":[{"del""")
        for (ending in endings) {
            server.enqueue(MockResponse.Builder().chunkedBody(content("Hi") + ending, 5).build())
            val events = reply()
            assertEquals(ChatEvent.Delta("Hi"), events.first())
            assertTrue(events.last() is ChatEvent.Error)
            assertEquals(2, events.size)
        }
    }

    @Test
    fun `a reply that DeepSeek stopped early is not taken for a whole one`() {
        for ((reason, word) in mapOf("aborted" to "cut off", "content_filter" to "filter", "insufficient_system_resource" to "cut off")) {
            val end = """data: {"choices":[{"delta":{"content":""},"finish_reason":"$reason"}]}""" + "\n\ndata: [DONE]\n\n"
            server.enqueue(MockResponse.Builder().body(content("Hi") + end).build())
            val events = reply()
            assertEquals(ChatEvent.Delta("Hi"), events.first())
            assertTrue(word in (events.last() as ChatEvent.Error).message)
        }
        for (reason in listOf("stop", "length")) {
            val end = """data: {"choices":[{"delta":{"content":""},"finish_reason":"$reason"}]}""" + "\n\ndata: [DONE]\n\n"
            server.enqueue(MockResponse.Builder().body(content("Hi") + end).build())
            assertEquals(listOf(ChatEvent.Delta("Hi"), ChatEvent.Done), reply())
        }
    }

    @Test
    fun `a missing or unusable key is reported before anything is sent`() {
        for (key in listOf(null, " ", "钥匙", "a\nb")) assertTrue(reply(key).single() is ChatEvent.Error)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `words arrive while the reply is still open, and stopping hangs up`() {
        ServerSocket(0).use { quiet -> // with a throttled MockWebServer the first bytes did not arrive within 10 s
            val hungUp = CompletableFuture.supplyAsync {
                quiet.accept().use { socket ->
                    socket.soTimeout = 10_000
                    socket.getOutputStream().run {
                        write("HTTP/1.1 200 OK\r\nContent-Type: text/event-stream\r\n\r\n${content("Hi")}".toByteArray())
                        flush()
                    }
                    try {
                        while (socket.getInputStream().read() >= 0) { /* the request */ }
                        true
                    } catch (e: SocketException) { // reset by the client
                        true
                    } catch (e: SocketTimeoutException) {
                        false
                    }
                }
            }
            val provider = DeepSeekProvider("http://127.0.0.1:${quiet.localPort}") { "test-key" }
            val first = runBlocking { withTimeout(5_000) { provider.stream("", history).first() } }
            assertEquals(ChatEvent.Delta("Hi"), first)
            assertTrue(hungUp.get(5, TimeUnit.SECONDS))
        }
    }
    @Test
    fun `ignores lines that are not data`() {
        for (line in listOf("", ":", "event: ping", "data: []", "data: {}")) assertNull(DeepSeekProvider.parseLine(line))
    }
}
