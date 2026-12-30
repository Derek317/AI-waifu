package dev.aichan.companion.chat

import dev.aichan.companion.core.chat.ChatEvent
import dev.aichan.companion.core.chat.ChatMessage
import dev.aichan.companion.core.chat.ChatProvider
import dev.aichan.companion.core.chat.Role
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Chat through DeepSeek's servers with the user's own key.
 *
 * Read on 29 December 2026: address and model names https://api-docs.deepseek.com/ ,
 * request and stream format https://api-docs.deepseek.com/api/create-chat-completion ,
 * errors https://api-docs.deepseek.com/quick_start/error_codes
 */
class DeepSeekProvider(
    private val baseUrl: String = DEFAULT_BASE_URL,
    private val model: String = DEFAULT_MODEL,
    private val apiKey: () -> String?,
) : ChatProvider {
    override val id = "deepseek"

    override val cloud = true

    override fun stream(systemPrompt: String, history: List<ChatMessage>): Flow<ChatEvent> =
        eventStream("DeepSeek", { request(systemPrompt, history) }, { explain(it.code) }, ::parseLine)

    private fun request(systemPrompt: String, history: List<ChatMessage>): Request {
        val key = apiKey()?.takeIf(String::isNotBlank) ?: throw Explained("Add your DeepSeek key on the Chat model screen first.")
        // Checked here because OkHttp's own message quotes the header.
        if (key.any { it.code !in 33..126 }) throw Explained("The DeepSeek key contains characters that cannot be sent. Enter it again.")
        val url = "${baseUrl.trimEnd('/')}/chat/completions".toHttpUrlOrNull() ?: throw Explained("The DeepSeek address is not valid.")
        val body = buildJsonObject {
            put("model", model)
            put("stream", true)
            put("max_tokens", MAX_REPLY_TOKENS)
            // On by default, which would add a long silence before every short spoken reply.
            putJsonObject("thinking") { put("type", "disabled") }
            putJsonArray("messages") {
                addJsonObject {
                    put("role", "system")
                    put("content", systemPrompt)
                }
                history.forEach {
                    addJsonObject {
                        put("role", if (it.role == Role.USER) "user" else "assistant")
                        put("content", it.text)
                    }
                }
            }
        }
        return Request.Builder().url(url)
            .header("Authorization", "Bearer $key")
            .header("Accept", "text/event-stream")
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://api.deepseek.com"
        const val DEFAULT_MODEL = "deepseek-flash"
        private const val MAX_REPLY_TOKENS = 1024

        /**
         * One line of the event stream; null when it holds nothing to say (blank lines, keep-alive
         * comments, reasoning, usage). Fails with a SerializationException on broken JSON.
         */
        internal fun parseLine(line: String): ChatEvent? {
            if (!line.startsWith("data:")) return null
            val data = line.removePrefix("data:").trim()
            if (data == "[DONE]") return ChatEvent.Done
            val chunk = Json.parseToJsonElement(data) as? JsonObject ?: return null
            if (chunk["error"] is JsonObject) return ChatEvent.Error("DeepSeek had a problem while replying. Try again.")
            val choice = (chunk["choices"] as? JsonArray)?.firstOrNull() as? JsonObject
            val content = ((choice?.get("delta") as? JsonObject)?.get("content") as? JsonPrimitive)?.contentOrNull
            if (!content.isNullOrEmpty()) return ChatEvent.Delta(content)
            return when ((choice?.get("finish_reason") as? JsonPrimitive)?.contentOrNull) {
                null, "stop", "length" -> null // [DONE] follows; the length is our own limit
                "content_filter" -> ChatEvent.Error("DeepSeek's content filter stopped the reply.")
                else -> cutOff("DeepSeek") // the servers ran out of room, or gave up
            }
        }

        internal fun explain(code: Int) = when (code) {
            400, 404, 422 -> "DeepSeek did not accept the request (error $code). Check the address and model name."
            401 -> "DeepSeek did not accept the key. Check it on the Chat model screen."
            402 -> "The DeepSeek account has no balance left. Top it up on DeepSeek's website."
            429 -> "Too many messages to DeepSeek at once. Wait a moment and try again."
            in 500..599 -> "DeepSeek's servers are busy or down (error $code). Try again in a moment."
            else -> "DeepSeek returned error $code."
        }
    }
}
