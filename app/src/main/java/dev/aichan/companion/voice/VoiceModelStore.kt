package dev.aichan.companion.voice

import dev.aichan.companion.core.download.Downloader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import kotlin.coroutines.cancellation.CancellationException

/** One archive in assets/catalog/voice-models.json. [files] are the only entries kept; the engine needs them all. */
@Serializable
data class VoiceModel(
    val id: String,
    val url: String,
    val sizeBytes: Long,
    val sha256: String,
    val folder: String,
    val files: List<String>,
)

@Serializable
class VoiceModelCatalog(val models: List<VoiceModel>) {
    companion object {
        fun parse(json: String): VoiceModelCatalog = catalogJson.decodeFromString(json)
    }
}

sealed interface ModelState {
    data object Missing : ModelState
    data class Downloading(val bytes: Long, val totalBytes: Long) : ModelState
    data object Unpacking : ModelState
    data object Ready : ModelState
    /** [resumable] when part of the file is here, so trying again does not start from zero. */
    data class Failed(val message: String, val resumable: Boolean) : ModelState
}

/** Downloads, unpacks and deletes one voice model below [root]. */
class VoiceModelStore(private val root: File, val model: VoiceModel, private val downloader: Downloader = Downloader()) {
    private val installed = File(root, model.id)
    private val archive = File(root, "${model.id}.tar.bz2")
    private val mutable = MutableStateFlow(if (installed.isDirectory) ModelState.Ready else ModelState.Missing)
    val state: StateFlow<ModelState> = mutable.asStateFlow()

    /** Null until a download has been unpacked in full. */
    val folder: File? get() = File(installed, model.folder).takeIf { installed.isDirectory }

    /** Ends in [state], also when it fails. If cancelled, the next call resumes the download. */
    suspend fun install() = withContext(Dispatchers.IO) {
        try {
            if (folder == null) {
                mutable.value = ModelState.Downloading(0, model.sizeBytes)
                downloader.download(model.url, archive, model.sha256).collect {
                    mutable.value = ModelState.Downloading(it.bytes, it.totalBytes ?: model.sizeBytes)
                }
                mutable.value = ModelState.Unpacking
                val unpacking = File(root, "${model.id}.unpacking")
                unpacking.deleteRecursively()
                val wanted = model.files.map { "${model.folder}/$it" }.toSet()
                archive.inputStream().buffered().use { unpackTarBz2(it, unpacking, wanted) }
                // The final folder only ever appears complete, so its presence means "installed".
                if (!unpacking.renameTo(installed)) throw IOException("The voice model could not be moved into place")
                archive.delete()
            }
            mutable.value = ModelState.Ready
        } catch (e: CancellationException) {
            mutable.value = ModelState.Missing
            throw e
        } catch (e: IOException) {
            mutable.value = ModelState.Failed(
                e.message ?: "The voice model could not be downloaded",
                resumable = File("${archive.path}.part").length() > 0,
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
        File(root, "${model.id}.unpacking").deleteRecursively()
        archive.delete()
        File("${archive.path}.part").delete()
        mutable.value = ModelState.Missing
    }
}

/** Writes the [wanted] files below [target]. Refuses the whole archive if any entry is a link or points outside it. */
internal suspend fun unpackTarBz2(input: InputStream, target: File, wanted: Set<String>) {
    val missing = wanted.toMutableSet()
    val tar = TarArchiveInputStream(BZip2CompressorInputStream(input))
    while (true) {
        currentCoroutineContext().ensureActive()
        val entry = tar.nextEntry ?: break
        val name = safeEntryName(entry.name)
        if (entry.isDirectory) continue
        if (!entry.isFile || entry.isLink || entry.isSymbolicLink) throw IOException("Unsafe entry in archive: ${entry.name}")
        if (name !in missing) continue
        val file = File(target, name)
        file.parentFile?.mkdirs()
        file.outputStream().use { output ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                currentCoroutineContext().ensureActive()
                val read = tar.read(buffer)
                if (read < 0) break
                output.write(buffer, 0, read)
            }
        }
        missing -= name
    }
    if (missing.isNotEmpty()) throw IOException("The archive has no ${missing.joinToString()}")
}

/** A relative path inside the archive, or an IOException. Works on the text, so it is the same on every system. */
internal fun safeEntryName(name: String): String {
    val parts = name.removePrefix("./").trimEnd('/').split('/')
    if (name.startsWith('/') || '\\' in name || ':' in name || '\u0000' in name || ".." in parts) {
        throw IOException("Unsafe path in archive: $name")
    }
    return parts.joinToString("/")
}
