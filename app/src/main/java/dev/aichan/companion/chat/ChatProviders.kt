package dev.aichan.companion.chat

import android.content.Context
import dev.aichan.companion.BuildConfig
import dev.aichan.companion.core.chat.ChatProvider
import dev.aichan.companion.core.secret.KeyStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException

/** The one provider in use, so that never more than one model is in memory. */
object ChatProviders {
    const val DEEPSEEK_KEY = "deepseek_api_key"
    const val CLAUDE_KEY = "claude_api_key"
    private const val CHATGPT_LOGIN = "chatgpt_login"

    @Volatile private var account: ChatGptAccount? = null

    /** One for the process: a sign-in must survive the screen, and its tokens must not be renewed twice. */
    fun chatGpt(context: Context): ChatGptAccount = account ?: synchronized(this) {
        account ?: KeyStore(context.applicationContext).let { keys ->
            ChatGptAccount(
                scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
                read = { keys.get(CHATGPT_LOGIN) },
                write = {
                    try {
                        keys.put(CHATGPT_LOGIN, it)
                    } catch (_: IOException) {
                        throw Explained("The phone's secure storage failed, so the ChatGPT sign-in was not saved. Try again.")
                    }
                },
            )
        }.also { account = it }
    }

    private val lock = Mutex()
    private var current: Pair<ChatChoice, ChatProvider>? = null

    /** The provider the user chose. Ask again for every message; the previous one is closed when the choice changed. */
    suspend fun selected(context: Context): ChatProvider = lock.withLock {
        val store = ModelStore.get(context)
        val choice = store.choice.value
        current?.takeIf { it.first == choice }?.second ?: run {
            closeCurrent()
            val keys = KeyStore(context.applicationContext)
            store.provider(choice, chatGpt(context), keys::get).also { current = choice to it }
        }
    }

    /** Whether [choice] can answer: its model is downloaded or its key is stored. Reads the key store, so not on the main thread. */
    suspend fun isUsable(context: Context, choice: ChatChoice): Boolean = when (choice.provider) {
        ProviderKind.ON_DEVICE -> choice.modelId in ModelStore.get(context).complete.value
        ProviderKind.DEEPSEEK -> KeyStore(context.applicationContext).get(DEEPSEEK_KEY) != null
        ProviderKind.CHATGPT -> chatGpt(context).load().let { it.signedIn && it.planAllowed }
        ProviderKind.CLAUDE -> KeyStore(context.applicationContext).get(CLAUDE_KEY) != null
        ProviderKind.FAKE -> BuildConfig.DEBUG
    }

    /** Frees the model's memory. A reply in progress finishes first; the next message loads the model again. */
    // It stays [current]: a message that already asked for it may load it again, and then it must be closed again.
    suspend fun release() = lock.withLock { current?.second?.close() ?: Unit }

    private suspend fun closeCurrent() {
        current?.second?.close()
        current = null
    }
}
