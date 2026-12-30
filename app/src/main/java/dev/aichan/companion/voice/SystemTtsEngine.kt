package dev.aichan.companion.voice

import android.content.Context
import android.media.AudioFormat
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import dev.aichan.companion.core.perform.Mood
import dev.aichan.companion.core.voice.Pcm
import dev.aichan.companion.core.voice.TtsEngine
import dev.aichan.companion.core.voice.VoiceSpec
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.Locale

/** The phone's own text-to-speech service, made on first use and shared by every character. */
class SystemTts(private val context: Context) {
    private val mutex = Mutex()
    private var tts: TextToSpeech? = null

    suspend fun isReady() = try {
        mutex.withLock { connect() }
        true
    } catch (_: IOException) {
        false
    }

    suspend fun synthesize(text: String, speed: Float): Pcm = withContext(Dispatchers.IO) {
        mutex.withLock {
            val tts = connect()
            val chinese = isChinese(text)
            val language = tts.setLanguage(if (chinese) Locale.SIMPLIFIED_CHINESE else Locale.US)
            if (language < TextToSpeech.LANG_AVAILABLE) {
                throw IOException("The phone has no ${if (chinese) "Chinese" else "English"} system voice. Add one in the phone's text-to-speech settings.")
            }
            tts.setSpeechRate(speed)
            capture(tts, text)
        }
    }

    // https://developer.android.com/reference/android/speech/tts/UtteranceProgressListener
    // The samples come from the callbacks because the file's header always says "integer PCM", even for float audio:
    // https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/core/java/android/speech/tts/FileSynthesisCallback.java
    private suspend fun capture(tts: TextToSpeech, text: String): Pcm {
        val result = CompletableDeferred<Pcm>()
        val id = "aichan-${++count}"
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            private val audio = ByteArrayOutputStream()
            private var sampleRate = 0
            private var channels = 0
            private var format = 0

            override fun onBeginSynthesis(utteranceId: String, sampleRateInHz: Int, audioFormat: Int, channelCount: Int) {
                if (utteranceId != id) return
                sampleRate = sampleRateInHz
                format = audioFormat
                channels = channelCount
            }

            override fun onAudioAvailable(utteranceId: String, bytes: ByteArray) {
                if (utteranceId == id) audio.write(bytes)
            }

            override fun onDone(utteranceId: String) {
                if (utteranceId != id) return
                val samples = when (format) {
                    AudioFormat.ENCODING_PCM_8BIT -> SampleFormat.U8
                    AudioFormat.ENCODING_PCM_16BIT -> SampleFormat.S16
                    AudioFormat.ENCODING_PCM_FLOAT -> SampleFormat.F32
                    else -> null
                }
                if (samples == null) fail("The system voice sent an unknown audio format ($format)")
                else runCatching { decodePcm(audio.toByteArray(), sampleRate, channels, samples) }
                    .fold(result::complete, result::completeExceptionally)
            }

            override fun onStart(utteranceId: String) = Unit

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String) {
                if (utteranceId == id) fail("The system voice failed")
            }

            override fun onError(utteranceId: String, errorCode: Int) {
                if (utteranceId == id) fail("The system voice failed (error $errorCode)")
            }

            override fun onStop(utteranceId: String, interrupted: Boolean) {
                if (utteranceId == id) fail("The system voice was interrupted")
            }

            private fun fail(message: String) {
                result.completeExceptionally(IOException(message))
            }
        })
        val file = File(context.cacheDir, "system-tts.wav")
        try {
            if (tts.synthesizeToFile(text, Bundle(), file, id) != TextToSpeech.SUCCESS) {
                forget()
                throw IOException("The system voice refused the text")
            }
            return withTimeoutOrNull(SYNTHESIS_TIMEOUT_MS) { result.await() } ?: run {
                forget() // the service died without a word; connect to it again next time
                throw IOException("The system voice did not answer")
            }
        } finally {
            if (!result.isCompleted) tts.stop()
            file.delete()
        }
    }

    private suspend fun connect(): TextToSpeech {
        tts?.let { return it }
        val status = CompletableDeferred<Int>()
        val fresh = TextToSpeech(context) { status.complete(it) }
        var ready = false
        try {
            ready = withTimeoutOrNull(CONNECT_TIMEOUT_MS) { status.await() } == TextToSpeech.SUCCESS
        } finally {
            if (!ready) fresh.shutdown()
        }
        if (!ready) throw IOException("The phone has no working system voice")
        tts = fresh
        return fresh
    }

    private fun forget() {
        tts?.shutdown()
        tts = null
    }

    private companion object {
        const val CONNECT_TIMEOUT_MS = 10_000L
        const val SYNTHESIS_TIMEOUT_MS = 20_000L
        var count = 0
    }
}

class SystemTtsEngine(private val tts: SystemTts, private val profile: Profile) : TtsEngine {
    override val id = "system"
    override suspend fun isReady() = tts.isReady()
    override suspend fun synthesize(text: String, voice: VoiceSpec, mood: Mood) =
        tts.synthesize(text, voice.baseSpeed * profile.speed(mood))
}
