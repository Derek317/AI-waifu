package dev.aichan.companion.voice

import dev.aichan.companion.core.perform.Mood
import dev.aichan.companion.core.voice.Pcm
import dev.aichan.companion.core.voice.TtsEngine
import dev.aichan.companion.core.voice.VoiceSpec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.BufferedReader
import java.io.IOException
import java.util.Base64
import kotlin.math.sqrt

/** The "irodori" of assets/catalog/voices.json: how each character speaks, and what a mood adds. */
@Serializable
class IrodoriVoices(private val voices: Map<String, String>, private val moods: Map<String, IrodoriMood>) {
    @Serializable
    class IrodoriMood(val tag: String, val feeling: String)

    @Serializable
    private class Catalog(val irodori: IrodoriVoices)

    val characters get() = voices.keys

    /** What the worker is asked for [text] in this voice and mood. */
    fun request(character: String, mood: Mood, text: String): JsonObject {
        val how = moods.getValue(mood.name.lowercase())
        return buildJsonObject {
            put("type", "synthesize")
            put("voice", character)
            put("seed", 1) // the one the owner's chosen clips were made with
            put("codec_decoder", "w768-48k")
            put("instructions", voices.getValue(character) + how.feeling)
            put("text", how.tag + text)
        }
    }

    companion object {
        fun parse(json: String): IrodoriVoices = catalogJson.decodeFromString<Catalog>(json).irodori
    }
}

/**
 * The Irodori program (native/irodori) with its model, shared by every character. It starts with the first sentence and
 * then waits for more: it reads the model from storage, so a quiet one holds about 40 MB and a speaking one about 430 MB.
 * [start] starts it.
 */
class IrodoriModel(private val installed: () -> Boolean, private val limitMs: Long = 20_000, private val start: () -> Process) {
    private val mutex = Mutex()
    private var worker: Pair<Process, BufferedReader>? = null
    private var asked = 0
    private val known = ArrayDeque<String>() // the directions the program still remembers; a new one costs about 0.8 s on a Galaxy S26

    val isInstalled get() = installed()

    suspend fun synthesize(request: JsonObject): Pcm = withContext(Dispatchers.IO) {
        mutex.withLock {
            try {
                val (process, answers) = worker ?: start().let { it to it.inputStream.bufferedReader() }.also { worker = it }
                val id = "${++asked}"
                // Her words wait for this sound, so a program that hangs is ended. Not a child: it must outlive a stopped sentence.
                val limit = CoroutineScope(Dispatchers.IO).launch { delay(limitMs); process.destroy() }
                try {
                    process.outputStream.run {
                        write((JsonObject(request + ("id" to JsonPrimitive(id))).toString() + "\n").encodeToByteArray())
                        flush()
                    }
                    read(answers, id).also {
                        known.remove(direction(request))
                        known += direction(request)
                        if (known.size > REMEMBERED) known.removeFirst()
                    }
                } finally {
                    limit.cancel()
                }
            } catch (e: IOException) {
                stop() // a fresh one next time
                throw e
            }
        }
    }

    private fun direction(request: JsonObject) = "${request["voice"]} ${request["instructions"]}"

    suspend fun knows(request: JsonObject) = mutex.withLock { direction(request) in known }

    /**
     * Collects the sound of sentence [id]. A sentence that was stopped is still finished by the program; its lines are
     * skipped here by the next one.
     */
    private suspend fun read(answers: BufferedReader, id: String): Pcm {
        val sound = mutableListOf<ByteArray>()
        while (true) {
            val line = answers.readLine() ?: throw IOException("The Irodori voice stopped. The phone may be short of memory")
            currentCoroutineContext().ensureActive()
            val answer = Json.parseToJsonElement(line).jsonObject
            val type = answer["type"]?.jsonPrimitive?.content
            if (type == "fatal") throw IOException("The Irodori voice could not start")
            val about = answer["id"]?.jsonPrimitive?.content
            if (about != id && !(type == "error" && about == null)) continue // a request it could not even read has no id
            when (type) {
                "chunk" -> sound += Base64.getDecoder().decode(answer.getValue("pcm").jsonPrimitive.content)
                "end" -> return Pcm(samples(sound), SAMPLE_RATE)
                "error" -> throw IOException("The Irodori voice could not say this")
            }
        }
    }

    private fun samples(sound: List<ByteArray>): FloatArray {
        val out = FloatArray(sound.sumOf { it.size / 2 })
        var at = 0
        for (bytes in sound) for (i in 0 until bytes.size / 2) {
            out[at++] = ((bytes[2 * i].toInt() and 0xff) or (bytes[2 * i + 1].toInt() shl 8)) / 32768f
        }
        return out
    }

    /** Waits for a running sentence, then frees the memory. The program starts again when next used. */
    suspend fun release() = withContext(Dispatchers.IO) { mutex.withLock { stop() } }

    private fun stop() {
        worker?.first?.destroy()
        worker = null
        known.clear()
    }

    companion object {
        private const val REMEMBERED = 8 // in its low-memory mode
        const val SAMPLE_RATE = 48_000
        const val MIN_RAM_GB = 6 // an estimate: measured only on a phone with 12 GB
        const val NEEDED_BYTES = 600_000_000L // 430 MB while speaking on a Galaxy S26, and some room
    }
}

/** Speaks Japanese only. */
class IrodoriEngine(private val model: IrodoriModel, private val voices: IrodoriVoices) : TtsEngine {
    override val id = "irodori"
    override suspend fun isReady() = model.isInstalled

    override suspend fun prepare(voice: VoiceSpec, mood: Mood) {
        val request = voices.request(voice.voiceId, mood, "あ。") // never heard
        if (!model.knows(request)) model.synthesize(request)
    }

    // The voice carries its own pace, so the base speed is not used.
    override suspend fun synthesize(text: String, voice: VoiceSpec, mood: Mood): Pcm {
        val request = voices.request(voice.voiceId, mood, text.replace(NOT_SPOKEN, "").trim())
        var pcm = model.synthesize(request)
        // It plans the length ahead and sometimes too short, which cuts the last sound. A little longer mends that.
        for (scale in listOf(1.1, 1.2)) {
            if (!endsCut(pcm)) break
            pcm = model.synthesize(JsonObject(request + ("duration_scale" to JsonPrimitive(scale))))
        }
        return pcm
    }
}

/** Whether the line is still sounding when it ends: less than 40 ms below a thirtieth of its loud parts. */
internal fun endsCut(pcm: Pcm): Boolean {
    val step = pcm.sampleRate / 100
    val loudness = (0 until pcm.samples.size / step).map { i ->
        var sum = 0.0
        for (k in i * step until (i + 1) * step) sum += pcm.samples[k] * pcm.samples[k]
        sqrt(sum / step)
    }
    if (loudness.isEmpty()) return false
    val loud = loudness.sorted()[(loudness.size - 1) * 95 / 100]
    return loudness.takeLast(4).any { it > loud * 0.0316 }
}

/** Emoji, which would be read by name or disturb the voice. */
internal val NOT_SPOKEN =
    Regex("""[\u231A\u231B\u23E9-\u23FA\u2600-\u27BF\u2B00-\u2BFF\u200D\u20E3\uFE0F\uE000-\uF8FF\x{1F000}-\x{1FAFF}\x{E0020}-\x{E007F}]""")
