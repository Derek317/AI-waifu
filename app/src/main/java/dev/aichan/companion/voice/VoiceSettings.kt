package dev.aichan.companion.voice

import android.content.Context
import android.net.Uri
import androidx.core.content.edit
import dev.aichan.companion.core.secret.KeyStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

class VoiceSettings(private val context: Context) {
    private val prefs = context.getSharedPreferences("voice", Context.MODE_PRIVATE)
    private val secrets = KeyStore(context)

    // Clips stay out of backups, like the voice model.
    private val clips = File(context.noBackupFilesDir, "voice-clips")

    var engine: EngineId
        get() = EngineId.entries.find { it.name == prefs.getString("engine", null) } ?: EngineId.SYSTEM
        set(value) = prefs.edit { putString("engine", value.name) }

    var cloudBaseUrl: String
        get() = prefs.getString("cloudBaseUrl", null) ?: DEFAULT_BASE_URL
        set(value) = prefs.edit { putString("cloudBaseUrl", value.trim().ifEmpty { null }) }

    var cloudModel: String
        get() = prefs.getString("cloudModel", null) ?: DEFAULT_MODEL
        set(value) = prefs.edit { putString("cloudModel", value.trim().ifEmpty { null }) }

    /** Null when none is stored. */
    var cloudKey: String?
        get() = secrets.get(KEY)
        set(value) = if (value.isNullOrBlank()) secrets.remove(KEY) else secrets.put(KEY, value.trim())

    /** The user's own base speed for one character on one engine, or null for the catalogue's. */
    fun speed(characterId: String, engine: EngineId): Float? =
        prefs.getFloat("speed.$engine.$characterId", 0f).takeIf { it > 0f }

    fun setSpeed(characterId: String, engine: EngineId, speed: Float?) =
        prefs.edit { if (speed == null) remove("speed.$engine.$characterId") else putFloat("speed.$engine.$characterId", speed) }

    /** A voice name for services whose voices are not called what the catalogue calls them; empty for the catalogue's. */
    fun cloudVoice(characterId: String) = prefs.getString("cloudVoice.$characterId", null).orEmpty()

    fun setCloudVoice(characterId: String, voice: String) =
        prefs.edit { putString("cloudVoice.$characterId", voice.trim()) }

    /** The words spoken in the reference clip. The service asks for them with the clip. */
    fun clipText(characterId: String) = prefs.getString("clipText.$characterId", null).orEmpty()

    fun setClipText(characterId: String, text: String) = prefs.edit { putString("clipText.$characterId", text.trim()) }

    /** The imported clip; its extension is the audio subtype the cloud service is told. */
    fun clip(characterId: String): File? =
        clips.listFiles()?.find { it.nameWithoutExtension == characterId && it.extension in CLIP_TYPES }

    suspend fun importClip(characterId: String, source: Uri) = withContext(Dispatchers.IO) {
        val input = context.contentResolver.openInputStream(source) ?: throw IOException("The file could not be opened")
        val bytes = input.use {
            val buffer = java.io.ByteArrayOutputStream()
            val chunk = ByteArray(64 * 1024)
            while (true) {
                val read = it.read(chunk)
                if (read < 0) break
                buffer.write(chunk, 0, read)
                if (buffer.size() > MAX_CLIP_BYTES) throw IOException("The clip is larger than 10 MB; use 8 to 10 seconds of speech")
            }
            buffer.toByteArray()
        }
        val type = clipType(bytes) ?: throw IOException("The clip must be a WAV, MP3 or Opus file")
        clips.mkdirs()
        val fresh = File(clips, "import.tmp").apply { writeBytes(bytes) }
        deleteClip(characterId)
        if (!fresh.renameTo(File(clips, "$characterId.$type"))) throw IOException("The clip could not be saved")
    }

    fun deleteClip(characterId: String) {
        clip(characterId)?.delete()
        setClipText(characterId, "")
    }

    companion object {
        // https://docs.siliconflow.com/en/api-reference/audio/create-speech
        const val DEFAULT_BASE_URL = "https://api.siliconflow.com/v1"
        const val DEFAULT_MODEL = "FunAudioLLM/CosyVoice2-0.5B"
        private const val KEY = "cloud_voice_key"
        private const val MAX_CLIP_BYTES = 10 * 1024 * 1024
        private val CLIP_TYPES = listOf("wav", "mpeg", "opus")

        /** Reads the content, since file managers often report a wrong type. */
        internal fun clipType(bytes: ByteArray): String? {
            fun startsWith(mark: String) =
                bytes.size > mark.length && String(bytes, 0, mark.length, Charsets.ISO_8859_1) == mark
            return when {
                startsWith("RIFF") -> "wav"
                startsWith("ID3") -> "mpeg"
                bytes.size > 1 && bytes[0] == 0xff.toByte() && (bytes[1].toInt() and 0xe6) == 0xe2 -> "mpeg"
                startsWith("OggS") -> "opus"
                else -> null
            }
        }
    }
}
