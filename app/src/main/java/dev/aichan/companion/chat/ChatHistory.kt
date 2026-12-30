package dev.aichan.companion.chat

import dev.aichan.companion.core.chat.ChatMessage
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * One JSON file per character, and a text file with her memory note, in [folder]. [dispatcher] must run one task at a time, which keeps reads
 * and writes in order. The folder is left out of cloud backups by res/xml: a chat stays on the phone.
 */
class ChatHistory(
    private val folder: File,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(1),
) {
    // Not the caller's scope, so the last write survives the screen.
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)

    private fun file(characterId: String) = File(folder, "$characterId.json")

    /** Empty when there is none or it cannot be read. */
    suspend fun load(characterId: String): List<ChatMessage> = withContext(dispatcher) {
        try {
            Json.decodeFromString(file(characterId).readText())
        } catch (_: IOException) {
            emptyList()
        } catch (_: IllegalArgumentException) { // broken JSON
            emptyList()
        }
    }

    private fun noteFile(characterId: String) = File(folder, "$characterId.note.txt")

    suspend fun loadNote(characterId: String): String = withContext(dispatcher) {
        try {
            noteFile(characterId).readText()
        } catch (_: IOException) {
            ""
        }
    }

    /** An empty [note] is deleted. */
    fun saveNote(characterId: String, note: String) {
        scope.launch {
            try {
                if (note.isEmpty()) {
                    noteFile(characterId).delete()
                } else {
                    folder.mkdirs()
                    val fresh = File(folder, "$characterId.note.tmp")
                    fresh.writeText(note)
                    Files.move(fresh.toPath(), noteFile(characterId).toPath(), StandardCopyOption.REPLACE_EXISTING)
                }
            } catch (_: IOException) {
                // As with a message: a full disk must not end the conversation.
            }
        }
    }

    fun save(characterId: String, messages: List<ChatMessage>) {
        scope.launch {
            try {
                folder.mkdirs()
                val fresh = File(folder, "$characterId.tmp")
                fresh.writeText(Json.encodeToString(messages.takeLast(MAX)))
                Files.move(fresh.toPath(), file(characterId).toPath(), StandardCopyOption.REPLACE_EXISTING)
            } catch (_: IOException) {
                // A full disk must not end the conversation; the next message tries again.
            }
        }
    }

    companion object {
        const val MAX = 200
    }
}
