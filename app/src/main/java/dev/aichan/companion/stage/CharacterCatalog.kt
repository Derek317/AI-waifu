package dev.aichan.companion.stage

import dev.aichan.companion.core.download.Downloader
import dev.aichan.companion.voice.safeEntryName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.util.Locale

/** [path] is the place in the repository, [to] the place in the character's folder. */
@Serializable
data class PackFile(val path: String, val to: String, val size: Long, val sha256: String)

@Serializable
data class PackSource(val repo: String, val commit: String, val files: List<PackFile>) {
    fun url(file: PackFile) = "$HOST/$repo/$commit/${file.path}"

    internal companion object {
        const val HOST = "https://raw.githubusercontent.com"
    }
}

@Serializable
data class CharacterEntry(
    val id: String,
    val bundled: Boolean,
    val accent: String,
    val i18n: Map<String, PackText>,
    val license: String,
    val licenseUrls: List<String>,
    val credits: String,
    val sources: List<PackSource>,
) {
    val sizeBytes: Long get() = sources.sumOf { source -> source.files.sumOf { it.size } }
    fun text(locale: Locale): PackText = CharacterPack(id, i18n = i18n).text(locale)
}

/** assets/catalog/character-packs.json, written by tools/make-character-catalog.mjs. */
object CharacterCatalog {
    private val json = Json { ignoreUnknownKeys = true }

    @Serializable
    private class Catalog(val characters: List<CharacterEntry>)

    fun parse(text: String): List<CharacterEntry> = json.decodeFromString<Catalog>(text).characters
}

/** Puts downloaded characters into [root], where [CharacterPacks] and the pet's PoseStore look for them. */
class PackInstaller(
    private val root: File,
    private val downloader: Downloader = Downloader(),
    private val url: (PackSource, PackFile) -> String = PackSource::url,
) {
    fun isInstalled(id: String) = File(folder(id), "pack.json").isFile

    fun folder(id: String): File {
        if (!CharacterPacks.ID.matches(id)) throw IOException("Unsafe character id: $id")
        return File(root, id)
    }

    // A dot is not allowed in an id, so neither folder can be taken for a character.
    private fun downloading(id: String) = File(root, "${folder(id).name}.downloading")

    /** Checks every file, and moves the folder into place only when all are there. After a failure, files already here are kept. */
    suspend fun install(entry: CharacterEntry, onProgress: (bytes: Long) -> Unit) = withContext(Dispatchers.IO) {
        val fresh = downloading(entry.id)
        // All paths are checked before anything is written.
        val files = entry.sources.flatMap { source -> source.files.map { Triple(source, it, target(fresh, it.to)) } }
        var done = 0L
        for ((source, file, target) in files) {
            downloader.download(url(source, file), target, file.sha256).collect { onProgress(done + it.bytes) }
            done += file.size
            onProgress(done)
        }
        val final = folder(entry.id)
        if (!isInstalled(entry.id)) final.deleteRecursively()
        if (!final.exists() && !fresh.renameTo(final)) throw IOException("The character could not be moved into place")
    }

    /** Also drops a partial download. */
    suspend fun delete(id: String) = withContext(Dispatchers.IO) {
        // Renamed first, so that a half-finished delete can never pass for an installed character.
        val old = File(root, "${folder(id).name}.deleting")
        old.deleteRecursively()
        if (folder(id).exists() && !folder(id).renameTo(old)) throw IOException("The character could not be deleted")
        old.deleteRecursively()
        downloading(id).deleteRecursively()
    }

    internal companion object {
        fun target(folder: File, to: String): File {
            if (safeEntryName(to).split('/').any { it.isBlank() || it == "." }) throw IOException("Unsafe path in catalogue: $to")
            return File(folder, to)
        }
    }
}
