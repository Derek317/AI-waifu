package dev.aichan.companion.chat

import dev.aichan.companion.chat.ChatGptAccount.Companion.text
import dev.aichan.companion.core.chat.ChatEvent
import dev.aichan.companion.core.chat.ChatMessage
import dev.aichan.companion.core.chat.ChatProvider
import dev.aichan.companion.core.chat.Role
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Chat with the user's own Anthropic API key, through the Messages API. A Claude subscription cannot be used in other apps:
 * https://code.claude.com/docs/en/legal-and-compliance
 *
 * Read on 30 December 2026: https://platform.claude.com/docs/en/build-with-claude/streaming ,
 * https://platform.claude.com/docs/en/api/errors and https://platform.claude.com/docs/en/models/haiku-5-5/migration-guide
 */
class ClaudeProvider(
    private val model: String = DEFAULT_MODEL,
    private val baseUrl: String = "https://api.anthropic.com",
    private val apiKey: () -> String?,
) : ChatProvider {
    override val id = "claude"
    override val cloud = true

    override fun stream(systemPrompt: String, history: List<ChatMessage>): Flow<ChatEvent> =
        eventStream("Claude", { request(systemPrompt, history) }, { explain(it.code) }, ::parseLine)

    private fun request(systemPrompt: String, history: List<ChatMessage>): Request {
        val key = apiKey()?.takeIf(String::isNotBlank) ?: throw Explained("Add your Claude API key on the Chat model screen first.")
        // Checked here because OkHttp's own message quotes the header.
        if (key.any { it.code !in 33..126 }) throw Explained("The Claude API key contains characters that cannot be sent. Enter it again.")
        val body = buildJsonObject {
            put("model", model)
            put("stream", true)
            put("max_tokens", MAX_REPLY_TOKENS)
            put("system", systemPrompt)
            // Thinking adds a silence before every short spoken reply. Of these models only Haiku can do without.
            if (model == DEFAULT_MODEL) putJsonObject("thinking") { put("type", "disabled") }
            putJsonObject("output_config") { put("effort", "low") }
            putJsonArray("messages") {
                // The window of 40 messages can begin with hers, but a talk must begin with the user.
                history.dropWhile { it.role == Role.ASSISTANT }.forEach {
                    addJsonObject {
                        put("role", if (it.role == Role.USER) "user" else "assistant")
                        put("content", it.text)
                    }
                }
            }
        }
        return Request.Builder().url("$baseUrl/v1/messages")
            .header("x-api-key", key)
            .header("anthropic-version", "2026-10-21")
            .header("Accept", "text/event-stream")
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
    }

    companion object {
        const val DEFAULT_MODEL = "claude-haiku-5-5"

        /** shortcut: a fixed list, since one key sees many old models; add new models by hand. */
        val MODELS = listOf(DEFAULT_MODEL to "Haiku 5.5", "claude-sonnet-5-6" to "Sonnet 5.6", "claude-opus-5-6" to "Opus 5.6")
        private const val MAX_REPLY_TOKENS = 2048 // thinking counts too

        /** One line of the event stream; null when it holds nothing to say. Fails with a SerializationException on broken JSON. */
        internal fun parseLine(line: String): ChatEvent? {
            if (!line.startsWith("data:")) return null
            val event = Json.parseToJsonElement(line.removePrefix("data:").trim()) as? JsonObject ?: return null
            val delta = event["delta"] as? JsonObject
            return when (event.text("type")) {
                "content_block_delta" -> delta?.takeIf { it.text("type") == "text_delta" }?.text("text")?.takeIf(String::isNotEmpty)?.let { ChatEvent.Delta(it) }
                "message_delta" -> when (delta?.text("stop_reason")) {
                    null, "end_turn", "stop_sequence", "max_tokens" -> null // message_stop follows; max_tokens is our own limit
                    "refusal" -> ChatEvent.Error("Claude declined to answer that.")
                    else -> cutOff("Claude")
                }
                "message_stop" -> ChatEvent.Done
                "error" -> ChatEvent.Error("Claude had a problem while replying. Try again.")
                else -> null
            }
        }

        internal fun explain(code: Int) = when (code) {
            400, 404 -> "Claude did not accept the request (error $code). Check that your Anthropic account has credit, or try another model."
            401 -> "Claude did not accept the key. Check it on the Chat model screen."
            402 -> "The Anthropic account has a billing problem or no credit left. Check it in the Claude Console."
            403 -> "Claude refused this key or this country or region (error 403)."
            429 -> "Too many messages to Claude, or your account's spending limit is reached. Wait a moment and try again."
            in 500..599 -> "Claude's servers are busy or down (error $code). Try again in a moment."
            else -> "Claude returned error $code."
        }
    }
}
