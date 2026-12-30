package dev.aichan.companion.chat

import dev.aichan.companion.chat.ChatGptAccount.Companion.errorCode
import dev.aichan.companion.chat.ChatGptAccount.Companion.parse
import dev.aichan.companion.chat.ChatGptAccount.Companion.text
import dev.aichan.companion.core.chat.ChatEvent
import dev.aichan.companion.core.chat.ChatMessage
import dev.aichan.companion.core.chat.ChatProvider
import dev.aichan.companion.core.chat.Role
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.onEach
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
 * Chat on the user's own ChatGPT plan, through OpenAI's Responses API.
 *
 * Read on 29 December 2026: https://developers.openai.com/siwc/token-sharing-open-source/models-and-inference ,
 * .../preview-limitations (which fields are refused) and .../errors-and-recovery
 */
class ChatGptProvider(
    private val account: ChatGptAccount,
    private val model: String = DEFAULT_MODEL,
    private val apiUrl: String = ChatGptAccount.API_URL,
) : ChatProvider {
    override val id = "chatgpt"
    override val cloud = true

    override fun stream(systemPrompt: String, history: List<ChatMessage>): Flow<ChatEvent> {
        var length = 0
        var refused = false
        return eventStream(
            service = "ChatGPT",
            request = { request(account.token(), systemPrompt, history) },
            explain = {
                refused = it.code == 401
                explain(it.code, errorCode(parse(it.peekBody(10_000).string())))
            },
            parse = { line ->
                parseLine(line)?.let { event ->
                    if (event is ChatEvent.Delta) length += event.text.length
                    // This service takes no limit, so a reply without end is stopped here.
                    if (length > MAX_REPLY_CHARS) ChatEvent.Done else event
                }
            },
        ).onEach { if (refused) account.expire() }
    }

    private fun request(token: String, systemPrompt: String, history: List<ChatMessage>): Request {
        val body = buildJsonObject {
            put("model", model)
            put("stream", true)
            put("store", false)
            put("instructions", systemPrompt)
            // Thinking adds a silence before every short spoken reply. Of these models only Luna can do without.
            putJsonObject("reasoning") { put("effort", if (model == DEFAULT_MODEL) "none" else "low") }
            putJsonArray("input") {
                history.forEach {
                    addJsonObject {
                        put("role", if (it.role == Role.USER) "user" else "assistant")
                        put("content", it.text)
                    }
                }
            }
        }
        return Request.Builder().url("$apiUrl/responses")
            .header("Authorization", "Bearer $token")
            .header("Accept", "text/event-stream")
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
    }

    companion object {
        const val DEFAULT_MODEL = "gpt-6-luna"
        private const val MAX_REPLY_CHARS = 4000

        /** One line of the event stream; null when it holds nothing to say. Fails with a SerializationException on broken JSON. */
        internal fun parseLine(line: String): ChatEvent? {
            if (!line.startsWith("data:")) return null
            val data = line.removePrefix("data:").trim()
            if (data == "[DONE]") return null
            val event = Json.parseToJsonElement(data) as? JsonObject ?: return null
            return when (event.text("type")) {
                "response.output_text.delta" -> event.text("delta")?.takeIf(String::isNotEmpty)?.let { ChatEvent.Delta(it) }
                "response.completed" -> ChatEvent.Done
                "response.incomplete" -> cutOff("ChatGPT")
                "response.refusal.delta", "response.refusal.done" -> ChatEvent.Error("ChatGPT declined to answer that.")
                "response.failed" -> ChatEvent.Error(explain(200, errorCode(event["response"] as? JsonObject)))
                "error" -> ChatEvent.Error(explain(200, event.text("code") ?: errorCode(event)))
                else -> null
            }
        }

        /** [error] is the service's own short code; only a harmless-looking one is ever shown. */
        internal fun explain(status: Int, error: String?): String {
            val shown = error?.takeIf { it.matches(Regex("[a-z0-9_]{1,60}")) } ?: "error $status"
            return when {
                error == "subscription_sharing_usage_limit_exceeded" || status == 429 ->
                    "Your ChatGPT plan, or this app's share of it, is used up for now. Tap Manage usage to see it."
                error == "subscription_sharing_user_not_eligible" -> "This ChatGPT account cannot use its plan in other apps."
                error == "subscription_sharing_unsupported_capability" || status == 400 || status == 404 ->
                    "ChatGPT did not accept the request ($shown). Try another model on the Chat model screen."
                status == 401 -> "ChatGPT did not accept the sign-in. Try once more; if that fails, sign in again on the Chat model screen."
                status == 403 -> "ChatGPT refused this app or this region ($shown)."
                error == "subscription_sharing_usage_unavailable" || error == "subscription_sharing_user_unavailable" || status >= 500 ->
                    "ChatGPT is busy or down ($shown). Try again in a moment."
                else -> "ChatGPT had a problem while replying ($shown). Try again."
            }
        }
    }
}
