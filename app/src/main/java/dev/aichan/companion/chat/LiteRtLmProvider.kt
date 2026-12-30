package dev.aichan.companion.chat

import android.os.SystemClock
import android.util.Log
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.ExperimentalApi
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.MessageCallback
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.SpeculativeDecodingConfig
import com.google.ai.edge.litertlm.SpeculativeDecodingMode
import dev.aichan.companion.BuildConfig
import dev.aichan.companion.core.chat.ChatEvent
import dev.aichan.companion.core.chat.ChatMessage
import dev.aichan.companion.core.chat.ChatProvider
import dev.aichan.companion.core.chat.Role
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import kotlin.random.Random

/**
 * Chat on the phone itself. The engine is loaded on the first message and kept until [close].
 *
 * API: https://github.com/google-ai-edge/LiteRT-LM/tree/v0.21.0/kotlin/java/com/google/ai/edge/litertlm
 * (the guide on the main branch describes newer classes than the 0.21.0 library has).
 */
class LiteRtLmProvider(private val model: File, private val cacheDir: File) : ChatProvider {
    override val id = "litertlm"

    private val lock = Mutex() // one reply at a time, and never close the engine under a reply
    private var engine: Engine? = null

    /** A conversation in which her sheet and the talk so far are already read. */
    private class Ahead(val system: String, val before: List<ChatMessage>, val conversation: Conversation)

    private var ahead: Ahead? = null

    // Without a seed of its own every reply to the same words is the same. At temperature 1 she slips out of
    // character more often than at 0.6.
    override fun stream(systemPrompt: String, history: List<ChatMessage>) =
        generate(systemPrompt, history, ::lively)

    private fun lively() = SamplerConfig(topK = 64, topP = 0.95, temperature = 0.6, seed = Random.nextInt(Int.MAX_VALUE))

    override fun translate(systemPrompt: String, history: List<ChatMessage>) =
        generate(systemPrompt, history) { SamplerConfig(topK = 1, topP = 1.0, temperature = 0.1, seed = 1) }

    @OptIn(ExperimentalApi::class) // only to log the prompt in debug builds
    private fun generate(systemPrompt: String, history: List<ChatMessage>, sampler: () -> SamplerConfig): Flow<ChatEvent> = flow {
        val turns = fitHistory(systemPrompt, history, MAX_TOKENS - MAX_REPLY_TOKENS)
        when {
            !model.exists() -> emit(ChatEvent.Error("The chat model is not downloaded yet. Get it on the Chat model screen."))
            history.lastOrNull()?.role != Role.USER -> emit(ChatEvent.Error("There is no message to answer."))
            turns.isEmpty() -> emit(ChatEvent.Error("That message is too long for the on-device model. Please shorten it."))
            else -> lock.withLock {
                val started = SystemClock.elapsedRealtime()
                val used = loadedEngine()
                val loaded = SystemClock.elapsedRealtime()
                val read = ahead.also { ahead = null }
                val fits = read != null && read.system == systemPrompt && follows(systemPrompt, read.before, turns)
                if (!fits) read?.conversation?.close()
                val conversation = if (fits) read.conversation else used.createConversation(config(systemPrompt, turns.dropLast(1), sampler()))
                val raw = StringBuilder()
                try {
                    debug {
                        runCatching {
                            conversation.renderPrefaceIntoString() + conversation.renderMessageIntoString(Message.user(turns.last().text))
                        }.getOrElse { "The prompt cannot be shown: $it" }
                    }
                    reply(conversation, turns.last().text) { text ->
                        if (raw.isEmpty()) debug { "Engine ${loaded - started} ms, read ahead $fits, first text ${SystemClock.elapsedRealtime() - started} ms" }
                        raw.append(text)
                        emit(ChatEvent.Delta(text))
                    }
                } finally {
                    debug { "Raw reply (${SystemClock.elapsedRealtime() - started} ms): $raw" }
                    if (engine === used) conversation.close() // else it was given up on
                }
                emit(ChatEvent.Done)
            }
        }
    }.catch { e ->
        // LiteRT-LM reports a stopped generation as a CancellationException of its own.
        currentCoroutineContext().ensureActive()
        Log.w(TAG, "Reply failed", e)
        emit(ChatEvent.Error(explain(e)))
    }.flowOn(Dispatchers.IO)

    private fun config(system: String, before: List<ChatMessage>, sampler: SamplerConfig, now: Boolean = false) = ConversationConfig(
        systemInstruction = Contents.of(system),
        initialMessages = before.map { if (it.role == Role.USER) Message.user(it.text) else Message.model(it.text) },
        maxOutputToken = MAX_REPLY_TOKENS,
        samplerConfig = sampler,
        prefillPrefaceOnInit = now,
    )

    override suspend fun prepare(systemPrompt: String, history: List<ChatMessage>) = withContext(Dispatchers.IO) {
        if (!model.exists() || history.lastOrNull()?.role == Role.USER) return@withContext
        val before = fitHistory(systemPrompt, history, MAX_TOKENS - MAX_REPLY_TOKENS - NEXT_TOKENS)
        lock.withLock {
            if (ahead?.let { it.system == systemPrompt && it.before == before } == true) return@withLock
            ahead?.conversation?.close()
            ahead = null
            val started = SystemClock.elapsedRealtime()
            ahead = Ahead(systemPrompt, before, loadedEngine().createConversation(config(systemPrompt, before, lively(), now = true)))
            debug { "Read ahead in ${SystemClock.elapsedRealtime() - started} ms" }
        }
    }

    // The library's Flow version neither stops generating when it is cancelled nor waits for a slow
    // collector (it drops text), so this uses the callback version.
    private suspend fun reply(conversation: Conversation, text: String, onText: suspend (String) -> Unit) {
        val messages = Channel<Message>(Channel.UNLIMITED)
        val ended = CompletableDeferred<Unit>()
        conversation.sendMessageStream(
            text,
            object : MessageCallback {
                override fun onMessage(message: Message) {
                    messages.trySend(message)
                }

                override fun onDone() {
                    messages.close()
                    ended.complete(Unit)
                }

                override fun onError(throwable: Throwable) {
                    messages.close(throwable)
                    ended.complete(Unit)
                }
            },
        )
        try {
            for (message in messages) {
                val delta = message.contents.contents.filterIsInstance<Content.Text>().joinToString("") { it.text }
                if (delta.isNotEmpty()) onText(delta)
            }
        } finally {
            if (!ended.isCompleted) {
                conversation.cancelProcess()
                // It must be idle before it is closed.
                // shortcut: an engine that never stops is abandoned with its memory, so that the next message can
                // load a fresh one; restart the process instead if this is ever seen in practice.
                // shortcut: that can leave a second model in memory; measure it on a real phone before changing the timeout.
                if (withContext(NonCancellable) { withTimeoutOrNull(CANCEL_TIMEOUT_MS) { ended.await() } } == null) {
                    Log.w(TAG, "The reply did not stop; abandoning the engine")
                    engine = null
                }
            }
        }
    }

    /** The whole prompt and reply, in debug builds only. A log line holds about 4000 bytes. */
    private inline fun debug(text: () -> String) {
        if (BuildConfig.DEBUG) text().chunked(1000).forEach { Log.d(TAG, it) }
    }

    private fun loadedEngine(): Engine = engine ?: run {
        cacheDir.mkdirs()
        try {
            // Both models hold a small helper that guesses ahead. It does not change the quality. On the CPU it can be slower.
            load(Backend.GPU(), SpeculativeDecodingConfig(SpeculativeDecodingMode.ADAPTIVE))
        } catch (e: Exception) {
            Log.w(TAG, "Loading without guessing ahead", e)
            try {
                load(Backend.GPU())
            } catch (e: Exception) {
                Log.w(TAG, "No GPU, using the CPU", e)
                load(Backend.CPU())
            }
        }.also { engine = it }
    }

    private fun load(backend: Backend, guessing: SpeculativeDecodingConfig? = null) = Engine(
        EngineConfig(
            modelPath = model.path,
            backend = backend,
            maxNumTokens = MAX_TOKENS,
            cacheDir = cacheDir.path,
            speculativeDecodingConfig = guessing,
        ),
    ).apply { initialize() }

    override suspend fun close() = withContext(NonCancellable + Dispatchers.IO) {
        lock.withLock {
            ahead?.conversation?.close()
            ahead = null
            engine?.close()
            engine = null
        }
    }

    private fun explain(e: Throwable) = when (e) {
        is OutOfMemoryError -> "This phone ran out of memory for the chat model. Close other apps or choose a smaller model."
        is LinkageError -> "This phone cannot run the on-device chat model. Choose another option on the Chat model screen."
        is CancellationException -> "The reply was stopped."
        else -> "The on-device chat model failed. The phone may be short of memory, or may not support this model."
    }

    internal companion object {
        private const val TAG = "LiteRtLmProvider"
        private const val CANCEL_TIMEOUT_MS = 5_000L

        /** Prompt, history and reply together. The models allow 32k, but memory use grows with this. */
        const val MAX_TOKENS = 3200
        const val MAX_REPLY_TOKENS = 256
        private const val NEXT_TOKENS = 250 // the next message with the reminder under it; a longer one can cost what was read ahead

        /** The newest messages that fit, starting with the user's. Empty when even the last one does not fit. */
        fun fitHistory(systemPrompt: String, history: List<ChatMessage>, maxTokens: Int): List<ChatMessage> {
            var left = maxTokens - estimateTokens(systemPrompt)
            return history.takeLastWhile {
                left -= estimateTokens(it.text)
                left >= 0
            }.dropWhile { it.role != Role.USER }
        }

        /** Whether the last of [turns] can be answered after [read], which may hold a few old messages more or less than would be sent now. */
        fun follows(systemPrompt: String, read: List<ChatMessage>, turns: List<ChatMessage>): Boolean {
            val before = turns.dropLast(1)
            if (read == before) return true
            val shared = minOf(read.size, before.size)
            return shared > 0 && read.takeLast(shared) == before.takeLast(shared) &&
                fitHistory(systemPrompt, read + turns.last(), MAX_TOKENS - MAX_REPLY_TOKENS).size == read.size + 1
        }

        /**
         * At least 7% too high for prompts and chats in both languages, compared with the engine's own count, as going over
         * the limit fails the reply. A digit or a rare sign is a token of its own. The 8 covers the turn markers.
         * shortcut: long random letters, as in a key, hold more than this says; count with the engine once it offers that.
         */
        fun estimateTokens(text: String): Int {
            val wide = text.count { it.code >= 128 }
            val odd = text.count { it.code < 128 && !it.isLetter() && it !in COMMON }
            return 8 + (wide * 4 + 4) / 5 + odd + (text.length - wide - odd) * 2 / 7
        }

        private const val COMMON = " .,!?'\"[]:-\n#"
    }
}
