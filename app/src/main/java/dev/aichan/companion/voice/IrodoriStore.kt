package dev.aichan.companion.voice

import dev.aichan.companion.core.download.Downloader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.io.File
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException

@Serializable
data class ModelFile(val name: String, val url: String, val sizeBytes: Long, val sha256: String)

/** The "irodori" entry of assets/catalog/voice-models.json: plain files, where [VoiceModel] is one archive. */
@Serializable
class IrodoriFiles(val id: String, val files: List<ModelFile>) {
    @Serializable
    private class Catalog(val irodori: IrodoriFiles)

    companion object {
        fun parse(json: String): IrodoriFiles = catalogJson.decodeFromString<Catalog>(json).irodori
    }
}

/** Downloads and deletes the Irodori files below [root], with the states of [VoiceModelStore]. */
class IrodoriStore(private val root: File, private val model: IrodoriFiles, private val downloader: Downloader = Downloader()) {
    private val installed = File(root, model.id)
    private val partial = File(root, "${model.id}.partial")
    private val mutable = MutableStateFlow(if (installed.isDirectory) ModelState.Ready else ModelState.Missing)
    val state: StateFlow<ModelState> = mutable.asStateFlow()
    val sizeBytes = model.files.sumOf { it.sizeBytes }

    /** Null until every file is here and checked. */
    val folder: File? get() = installed.takeIf { it.isDirectory }

    /** Ends in [state], also when it fails. If cancelled, the next call resumes the download. */
    suspend fun install() = withContext(Dispatchers.IO) {
        try {
            if (folder == null) {
                var before = 0L
                mutable.value = ModelState.Downloading(0, sizeBytes)
                model.files.forEach { file ->
                    downloader.download(file.url, File(partial, file.name), file.sha256).collect {
                        mutable.value = ModelState.Downloading(before + it.bytes, sizeBytes)
                    }
                    before += file.sizeBytes
                }
                // The final folder only ever appears complete, so its presence means "installed".
                if (!partial.renameTo(installed)) throw IOException("The voice model could not be moved into place")
            }
            mutable.value = ModelState.Ready
        } catch (e: CancellationException) {
            mutable.value = ModelState.Missing
            throw e
        } catch (e: IOException) {
            mutable.value = ModelState.Failed(
                e.message ?: "The voice model could not be downloaded",
                resumable = partial.list().orEmpty().isNotEmpty(),
            )
        }
    }

    /** Also drops a partial download. The caller must have closed the engine and stopped [install]. */
    suspend fun delete() = withContext(Dispatchers.IO) {
        // Renamed first, so that a half-finished delete can never pass for an installed model.
        val old = File(root, "${model.id}.deleting")
        old.deleteRecursively()
        if (installed.exists() && !installed.renameTo(old)) throw IOException("The voice model could not be deleted")
        old.deleteRecursively()
        partial.deleteRecursively()
        mutable.value = ModelState.Missing
    }
}
