package dev.aichan.companion.chat

import dev.aichan.companion.core.chat.ChatEvent
import dev.aichan.companion.core.chat.ChatMessage
import dev.aichan.companion.core.chat.ChatProvider
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/** Streams a canned reply so everything can be checked without a model. Offer it only when BuildConfig.DEBUG. */
class FakeChatProvider : ChatProvider {
    override val id = "fake"

    override fun stream(systemPrompt: String, history: List<ChatMessage>): Flow<ChatEvent> = flow {
        REPLY.chunked(4).forEach { // cuts through tags and sentences, as a real model does
            delay(40)
            emit(ChatEvent.Delta(it))
        }
        emit(ChatEvent.Done)
    }

    companion object {
        const val REPLY = "[happy][nod]你好呀！我是测试用的回复。Hello, this is a canned reply. " +
            "[focused]Let me think about version 2.5 for a moment. [surprised][tilt]咦，原来是这样！" +
            "[shy][shake]不是啦，我才没有紧张…… [signature]That is all, see you soon!"
    }
}
