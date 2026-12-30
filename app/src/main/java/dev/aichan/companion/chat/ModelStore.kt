package dev.aichan.companion.chat

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import androidx.core.content.edit
import dev.aichan.companion.core.download.Downloader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import kotlin.math.ceil

enum class ProviderKind { ON_DEVICE, DEEPSEEK, CHATGPT, CLAUDE, FAKE }

/** What the user chose on the Chat model screen. */
data class ChatChoice(
    val provider: ProviderKind,
    val modelId: String,
    val deepSeekUrl: String,
    val deepSeekModel: String,
    val chatGptModel: String,
    val claudeModel: String,
)

/** [running] is false once it is paused or has failed; [error] then says why it failed. */
data class ModelDownload(val bytes: Long, val running: Boolean, val error: String? = null)

/** The chat models on this phone and the user's choice between them. */
class ModelStore private constructor(private val context: Context) {
    val catalog = ModelCatalog.load(context)

    private val prefs = context.getSharedPreferences("chat", Context.MODE_PRIVATE)
    private val folder = File(context.noBackupFilesDir, "models")
    private val engineCache = File(context.cacheDir, "litertlm")

    private val ramGb: Int = run { // before readChoice, which needs it
        val info = ActivityManager.MemoryInfo()
        context.getSystemService(ActivityManager::class.java).getMemoryInfo(info)
        ramGb(if (Build.VERSION.SDK_INT >= 34) info.advertisedMem else info.totalMem)
    }

    private val choiceState = MutableStateFlow(readChoice())
    val choice: StateFlow<ChatChoice> = choiceState.asStateFlow()

    // Outlives the screen, so leaving it does not stop a download of several gigabytes.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val jobs = mutableMapOf<String, Job>()
    private val downloadState = MutableStateFlow(
        catalog.filter { part(it).exists() }.associate {
            val interrupted = it.id in prefs.getStringSet(UNFINISHED, null).orEmpty()
            it.id to ModelDownload(part(it).length(), running = false, "The download was interrupted.".takeIf { interrupted })
        },
    )

    /** Unfinished downloads by model id. */
    val downloads: StateFlow<Map<String, ModelDownload>> = downloadState.asStateFlow()

    private val completeState = MutableStateFlow(completeIds())
    val complete: StateFlow<Set<String>> = completeState.asStateFlow()

    private val deletingState = MutableStateFlow(emptySet<String>())

    /** Models being deleted, which waits for a reply in progress. They cannot be downloaded meanwhile. */
    val deleting: StateFlow<Set<String>> = deletingState.asStateFlow()

    fun file(model: ChatModel) = File(folder, "${model.id}.litertlm")

    private fun part(model: ChatModel) = File("${file(model).path}.part")

    // The Downloader only puts a file at this path after its checksum passed.
    private fun completeIds() = catalog.filter { file(it).length() == it.sizeBytes }.map { it.id }.toSet()

    private fun readChoice() = ChatChoice(
        provider = ProviderKind.entries.find { it.name == prefs.getString("provider", null) } ?: ProviderKind.ON_DEVICE,
        modelId = prefs.getString("model", null)?.takeIf { id -> catalog.any { it.id == id } }
            ?: defaultModel(catalog, catalog.filter { file(it).exists() }, catalog.filter { part(it).exists() }, ramGb).id,
        deepSeekUrl = prefs.getString("deepseek_url", null) ?: DeepSeekProvider.DEFAULT_BASE_URL,
        deepSeekModel = prefs.getString("deepseek_model", null) ?: DeepSeekProvider.DEFAULT_MODEL,
        chatGptModel = prefs.getString("chatgpt_model", null) ?: ChatGptProvider.DEFAULT_MODEL,
        claudeModel = prefs.getString("claude_model", null) ?: ClaudeProvider.DEFAULT_MODEL,
    )

    fun choose(choice: ChatChoice) {
        prefs.edit {
            putString("provider", choice.provider.name)
            putString("model", choice.modelId)
            putString("deepseek_url", choice.deepSeekUrl)
            putString("deepseek_model", choice.deepSeekModel)
            putString("chatgpt_model", choice.chatGptModel)
            putString("claude_model", choice.claudeModel)
        }
        val previous = choiceState.value
        choiceState.value = choice
        // The old model's memory is given back now, not at the next message.
        if (choice != previous) scope.launch { ChatProviders.release() }
    }

    /** Starts or resumes. Call from the main thread, like [pause] and [delete]. */
    fun download(model: ChatModel) {
        if (model.id in deletingState.value) return
        val previous = jobs[model.id]
        if (previous?.isActive == true) return
        unfinished(model, true)
        downloadState.update { it + (model.id to ModelDownload(part(model).length(), running = true)) }
        jobs[model.id] = scope.launch {
            previous?.join() // a paused download may still be letting go of the file
            try {
                folder.mkdirs()
                val missing = missingSpace(model.sizeBytes, part(model).length(), folder.usableSpace)
                if (missing > 0) throw IOException("Not enough free storage. Free up ${gigabytes(missing)} more and try again.")
                Downloader().download(model.url, file(model), model.sha256).collect { progress ->
                    downloadState.update { it + (model.id to ModelDownload(progress.bytes, running = true)) }
                }
                completeState.value = completeIds()
                downloadState.update { it - model.id }
                unfinished(model, false)
            } catch (e: IOException) {
                val error = e.message ?: "The download failed. Check the connection and try again."
                downloadState.update { it + (model.id to ModelDownload(part(model).length(), running = false, error)) }
            }
        }
    }

    /** Continues what failed or was cut off, but not what the user paused, nor from zero after a broken file. */
    fun resumeFailed() = catalog.forEach { model ->
        val download = downloadState.value[model.id] ?: return@forEach
        if (download.error != null && download.bytes > 0) download(model)
    }

    /** Remembers across process death which downloads the user has not paused. */
    private fun unfinished(model: ChatModel, yes: Boolean) = prefs.edit {
        val ids = prefs.getStringSet(UNFINISHED, null).orEmpty()
        putStringSet(UNFINISHED, if (yes) ids + model.id else ids - model.id)
    }

    fun pause(model: ChatModel) {
        unfinished(model, false)
        jobs[model.id]?.cancel()
        downloadState.update { all -> all[model.id]?.let { all + (model.id to it.copy(running = false)) } ?: all }
    }

    /** Also drops a half-finished download. */
    fun delete(model: ChatModel) {
        if (model.id in deletingState.value) return
        deletingState.update { it + model.id }
        scope.launch {
            try {
                deleteFiles(model)
            } finally {
                deletingState.update { it - model.id }
            }
        }
    }

    private suspend fun deleteFiles(model: ChatModel) {
        unfinished(model, false)
        jobs.remove(model.id)?.cancelAndJoin()
        ChatProviders.release() // the engine cache below is shared by all models
        withContext(Dispatchers.IO) {
            file(model).delete()
            part(model).delete()
            engineCache.deleteRecursively()
        }
        completeState.value = completeIds()
        downloadState.update { it - model.id }
    }

    /** True when this phone has less memory than the model needs. */
    fun isTooBig(model: ChatModel): Boolean = ramGb < model.minRamGb

    internal fun provider(choice: ChatChoice, chatGpt: ChatGptAccount, key: (String) -> String?) = when (choice.provider) {
        ProviderKind.ON_DEVICE -> LiteRtLmProvider(file(catalog.first { it.id == choice.modelId }), engineCache)
        ProviderKind.DEEPSEEK -> DeepSeekProvider(choice.deepSeekUrl, choice.deepSeekModel) { key(ChatProviders.DEEPSEEK_KEY) }
        ProviderKind.CHATGPT -> ChatGptProvider(chatGpt, choice.chatGptModel)
        ProviderKind.CLAUDE -> ClaudeProvider(choice.claudeModel) { key(ChatProviders.CLAUDE_KEY) }
        ProviderKind.FAKE -> FakeChatProvider()
    }

    companion object {
        private const val UNFINISHED = "unfinished_downloads"
        private const val SPARE_BYTES = 500_000_000L // the engine's cache, and room for the phone to keep working

        @Volatile private var instance: ModelStore? = null

        fun get(context: Context): ModelStore = instance ?: synchronized(this) {
            instance ?: ModelStore(context.applicationContext).also { instance = it }
        }

        /** What to use until the user chooses: a [complete] model, or else a [partial] one, or else the biggest that suits this phone. */
        internal fun defaultModel(catalog: List<ChatModel>, complete: List<ChatModel>, partial: List<ChatModel>, ramGb: Int): ChatModel {
            val models = complete.ifEmpty { partial }.ifEmpty { catalog }
            return models.filter { it.minRamGb <= ramGb }.maxByOrNull { it.minRamGb } ?: models.minBy { it.minRamGb }
        }

        internal fun missingSpace(size: Long, have: Long, free: Long) = (size - have + SPARE_BYTES - free).coerceAtLeast(0)

        /** An "8 GB" phone reports a little less than 8 GiB, because the system keeps some. */
        internal fun ramGb(bytes: Long) = ceil(bytes / (1024.0 * 1024 * 1024)).toInt()

        fun gigabytes(bytes: Long) = "%.1f GB".format(bytes / 1e9)
    }
}
