package dev.aichan.companion.voice

import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsKokoroModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import dev.aichan.companion.core.perform.Mood
import dev.aichan.companion.core.voice.Pcm
import dev.aichan.companion.core.voice.TtsEngine
import dev.aichan.companion.core.voice.VoiceSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/** The loaded model, shared by every character. Nothing native is touched before the first sentence. */
class KokoroModel(private val store: VoiceModelStore) {
    private val mutex = Mutex()
    private var tts: OfflineTts? = null

    val isInstalled get() = store.folder != null

    suspend fun synthesize(text: String, speaker: Int, speed: Float): Pcm = withContext(Dispatchers.Default) {
        mutex.withLock {
            val tts = tts ?: load().also { tts = it }
            // One segment is one sentence, so there is nothing for generateWithCallback to stop part-way.
            val audio = tts.generate(text, speaker, speed)
            Pcm(audio.samples, audio.sampleRate)
        }
    }

    /** Waits for a running sentence, then frees the memory. The model loads again when next used. */
    suspend fun release() = withContext(Dispatchers.Default) {
        mutex.withLock {
            tts?.release()
            tts = null
        }
    }

    // API: https://github.com/k2-fsa/sherpa-onnx/blob/v2.0.4/sherpa-onnx/kotlin-api/Tts.kt
    // dataDir (espeak-ng) and lang are ignored since 2.0.0; the lexicons are required:
    // https://github.com/k2-fsa/sherpa-onnx/blob/v2.0.4/sherpa-onnx/csrc/offline-tts-kokoro-model-config.cc
    // Thread count: getOfflineTtsConfig in Tts.kt. Rule order: upstream's kokoro-multi-lang-v1_0 example, v1_1 has none:
    // https://github.com/k2-fsa/sherpa-onnx/blob/v2.0.4/android/SherpaOnnxTtsEngine/app/src/main/java/com/k2fsa/sherpa/onnx/tts/engine/TtsEngine.kt
    private fun load(): OfflineTts {
        val folder = store.folder ?: throw IOException("The on-device voice model is not downloaded")
        fun paths(vararg names: String) = names.joinToString(",") { File(folder, it).path }
        val config = OfflineTtsConfig(
            model = OfflineTtsModelConfig(
                kokoro = OfflineTtsKokoroModelConfig(
                    model = paths("model.int8.onnx"),
                    voices = paths("voices.bin"),
                    tokens = paths("tokens.txt"),
                    lexicon = paths("lexicon-us-en.txt", "lexicon-zh.txt"),
                ),
                numThreads = 4,
            ),
            ruleFsts = paths("phone-zh.fst", "date-zh.fst", "number-zh.fst"),
        )
        try {
            return OfflineTts(config = config)
        } catch (e: LinkageError) {
            throw IOException("The on-device voice does not run on this phone", e)
        } catch (e: IllegalArgumentException) {
            throw IOException("The on-device voice model could not be loaded. Delete it and download it again.", e)
        }
    }
}

class SherpaKokoroEngine(private val model: KokoroModel, private val profile: Profile) : TtsEngine {
    override val id = "kokoro"
    override suspend fun isReady() = model.isInstalled
    override suspend fun synthesize(text: String, voice: VoiceSpec, mood: Mood) =
        model.synthesize(text, voice.voiceId.toInt(), voice.baseSpeed * profile.speed(mood))
}
