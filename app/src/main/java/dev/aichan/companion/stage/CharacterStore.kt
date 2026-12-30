package dev.aichan.companion.stage

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import dev.aichan.companion.core.state.CompanionBus
import dev.aichan.companion.core.state.CompanionState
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

/** [error] is null while it is running. */
data class PackDownload(val bytes: Long, val error: String? = null)

/** The nine characters and which of them are on this phone. Call from the main thread. */
class CharacterStore private constructor(private val context: Context) {
    val catalog = CharacterCatalog.parse(
        context.assets.open("catalog/character-packs.json").bufferedReader().use { it.readText() },
    )

    private val installer = PackInstaller(CharacterPacks.downloadDir(context))

    // Outlives the screen, like the downloads of the chat models.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val jobs = mutableMapOf<String, Job>()

    private val installedState = MutableStateFlow(installedIds())
    val installed: StateFlow<Set<String>> = installedState.asStateFlow()

    private val downloadState = MutableStateFlow(emptyMap<String, PackDownload>())
    val downloads: StateFlow<Map<String, PackDownload>> = downloadState.asStateFlow()

    private fun installedIds() = catalog.filter { it.bundled || installer.isInstalled(it.id) }.map { it.id }.toSet()

    /** Persona, stage, voice, poses and history all follow the bus. */
    fun select(id: String) {
        if (id in installed.value) CompanionBus.update(characterId = id, state = CompanionState.IDLE, lastLine = "")
    }

    fun download(entry: CharacterEntry) {
        if (jobs[entry.id]?.isActive == true) return
        downloadState.update { it + (entry.id to PackDownload(0)) }
        jobs[entry.id] = scope.launch {
            try {
                installer.install(entry) { bytes -> downloadState.update { it + (entry.id to PackDownload(bytes)) } }
                installedState.value = installedIds()
                downloadState.update { it - entry.id }
            } catch (e: IOException) {
                downloadState.update { it + (entry.id to PackDownload(0, e.message ?: e.toString())) }
            }
        }
    }

    /** Files that are complete are kept for the next try. */
    fun cancel(id: String) {
        scope.launch {
            jobs[id]?.cancelAndJoin()
            downloadState.update { it - id }
        }
    }

    fun delete(id: String) {
        if (CompanionBus.snapshot.value.characterId == id) select(DEFAULT)
        scope.launch {
            jobs[id]?.cancelAndJoin()
            try {
                installer.delete(id)
                downloadState.update { it - id }
            } catch (e: IOException) {
                downloadState.update { it + (id to PackDownload(0, e.message ?: e.toString())) }
            }
            installedState.value = installedIds()
        }
    }

    /** Null for a character that is not on this phone. */
    suspend fun avatar(id: String): Bitmap? = withContext(Dispatchers.IO) {
        runCatching {
            val local = File(installer.folder(id), "avatar.png")
            val source = if (local.isFile) {
                ImageDecoder.createSource(local)
            } else {
                ImageDecoder.createSource(context.assets, "characters/$id/live2d/avatar.png")
            }
            ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.setTargetSampleSize(maxOf(1, info.size.width / AVATAR_PIXELS))
            }
        }.getOrNull()
    }

    /** The licence files that came with a character, by name. */
    suspend fun licences(id: String): Map<String, String> = withContext(Dispatchers.IO) {
        listOf("LICENSE.md", "LICENSE-REPOSITORY.md", "chibi/LICENSE.md").mapNotNull { name ->
            runCatching { name to File(installer.folder(id), name).readText() }.getOrNull()
        }.toMap()
    }

    companion object {
        const val DEFAULT = "deepseek"
        private const val AVATAR_PIXELS = 256

        @Volatile private var instance: CharacterStore? = null

        fun get(context: Context): CharacterStore = instance ?: synchronized(this) {
            instance ?: CharacterStore(context.applicationContext).also { instance = it }
        }
    }
}
