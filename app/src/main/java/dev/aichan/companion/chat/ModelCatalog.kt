package dev.aichan.companion.chat

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class ChatModel(
    val id: String,
    val name: String,
    val url: String,
    val sizeBytes: Long,
    val sha256: String,
    val license: String,
    val minRamGb: Int,
)

/** The on-device models in assets/catalog/chat-models.json. [ModelStore.defaultModel] picks the one to start with. */
object ModelCatalog {
    private val json = Json { ignoreUnknownKeys = true } // the file also records where each value was read

    fun load(context: Context): List<ChatModel> =
        parse(context.assets.open("catalog/chat-models.json").bufferedReader().use { it.readText() })

    internal fun parse(text: String): List<ChatModel> = json.decodeFromString<Catalog>(text).models

    @Serializable
    private class Catalog(val models: List<ChatModel>)
}
