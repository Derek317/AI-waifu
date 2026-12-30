package dev.aichan.companion.core.download

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/** [totalBytes] is null when the server does not say. */
data class DownloadProgress(val bytes: Long, val totalBytes: Long?)

/**
 * Downloads one file and checks its SHA-256.
 *
 * The flow completes once [download]'s `dest` holds the verified file, and fails with an
 * IOException otherwise. Bytes go to `<dest>.part` first, so `dest` never holds an unchecked file,
 * and downloading again after a failure or cancellation resumes from there.
 * Put large files under `Context.noBackupFilesDir`, which Android leaves out of backups.
 */
class Downloader(private val client: OkHttpClient = OkHttpClient()) {

    fun download(url: String, dest: File, sha256: String): Flow<DownloadProgress> = flow {
        if (!active.add(dest.absolutePath)) throw IOException("${dest.name} is already downloading")
        try {
            fetch(url, dest, sha256)
        } finally {
            active.remove(dest.absolutePath)
        }
    }.flowOn(Dispatchers.IO).conflate()

    private suspend fun FlowCollector<DownloadProgress>.fetch(url: String, dest: File, sha256: String) {
        if (dest.exists() && hash(dest).equals(sha256, ignoreCase = true)) {
            emit(DownloadProgress(dest.length(), dest.length()))
            return
        }
        dest.absoluteFile.parentFile?.mkdirs()
        val part = File("${dest.path}.part")
        val have = part.length()
        val request = Request.Builder().url(url)
            .header("Accept-Encoding", "identity") // compressed bodies have no usable length or offsets
            .apply { if (have > 0) header("Range", "bytes=$have-") }
            .build()

        client.newCall(request).execute().use { response ->
            when {
                // Nothing left to send: the last run stopped between the final byte and the check.
                response.code == 416 && have > 0 -> Unit
                !response.isSuccessful -> throw IOException("HTTP ${response.code} for ${dest.name}")
                else -> save(response, part, have)
            }
        }

        if (!hash(part).equals(sha256, ignoreCase = true)) {
            part.delete()
            throw IOException("Checksum mismatch for ${dest.name}")
        }
        Files.move(part.toPath(), dest.toPath(), StandardCopyOption.REPLACE_EXISTING)
    }

    private suspend fun FlowCollector<DownloadProgress>.save(response: Response, part: File, have: Long) {
        // A server may ignore the range and send the whole file; then start over instead of appending.
        val resumed = response.code == 206 && response.header("Content-Range")?.startsWith("bytes $have-") == true
        if (response.code == 206 && !resumed) throw IOException("Unexpected range from server for ${part.name}")
        var bytes = if (resumed) have else 0L
        val total = response.body.contentLength().takeIf { it >= 0 }?.plus(bytes)
        response.body.byteStream().use { input ->
            FileOutputStream(part, resumed).use { output ->
                val buffer = ByteArray(BUFFER)
                emit(DownloadProgress(bytes, total))
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val read = input.read(buffer)
                    if (read < 0) break
                    output.write(buffer, 0, read)
                    bytes += read
                    emit(DownloadProgress(bytes, total))
                }
            }
        }
    }

    private suspend fun hash(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(BUFFER)
            while (true) {
                currentCoroutineContext().ensureActive()
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private companion object {
        const val BUFFER = 64 * 1024
        val active: MutableSet<String> = ConcurrentHashMap.newKeySet()
    }
}
