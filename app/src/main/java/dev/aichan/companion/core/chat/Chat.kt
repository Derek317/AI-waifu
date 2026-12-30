package dev.aichan.companion.core.chat

import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable

enum class Role { USER, ASSISTANT }

/** [noted] once it has gone into her memory note, so that the model need not read it any more. */
@Serializable
data class ChatMessage(val role: Role, val text: String, val noted: Boolean = false)

sealed interface ChatEvent {
    data class Delta(val text: String) : ChatEvent
    data object Done : ChatEvent
    data class Error(val message: String) : ChatEvent
}

interface ChatProvider {
    val id: String

    /** True when what it is sent leaves the phone. */
    val cloud: Boolean get() = false
    fun stream(systemPrompt: String, history: List<ChatMessage>): Flow<ChatEvent>

    /** For a translation, which should be exact rather than lively. */
    fun translate(systemPrompt: String, history: List<ChatMessage>): Flow<ChatEvent> = stream(systemPrompt, history)

    /** Reads what the next message will follow, while nobody waits. Only a model on the phone gains from it. */
    suspend fun prepare(systemPrompt: String, history: List<ChatMessage>) {}
    suspend fun close() {}
}
