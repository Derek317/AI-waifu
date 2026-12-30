package dev.aichan.companion.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.SystemClock
import android.util.Log
import dev.aichan.companion.BuildConfig
import dev.aichan.companion.core.voice.Pcm
import kotlinx.coroutines.delay
import java.io.IOException

class AudioTrackSink(context: Context) : AudioSink {
    override var onInterrupted: () -> Unit = {}

    private val manager = context.getSystemService(AudioManager::class.java)
    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        .setAudioAttributes(attributes)
        .setOnAudioFocusChangeListener { change ->
            // Being asked to duck needs nothing: the system lowers the volume itself.
            if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) onInterrupted()
        }
        .build()
    private var focused = false

    @Synchronized
    private fun takeFocus() {
        if (focused) return
        focused = manager.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        if (!focused) throw IOException("Another app is using the sound")
    }

    @Synchronized
    override fun release() {
        if (focused) manager.abandonAudioFocusRequest(focus)
        focused = false
    }

    override suspend fun play(pcm: Pcm, onStart: () -> Unit) {
        takeFocus()
        val format = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
            .setSampleRate(pcm.sampleRate)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
            .build()
        val minimum = AudioTrack.getMinBufferSize(pcm.sampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT)
        if (minimum <= 0) throw IOException("The phone cannot play audio at ${pcm.sampleRate} Hz")
        val track = try {
            AudioTrack.Builder()
                .setAudioAttributes(attributes)
                .setAudioFormat(format)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setBufferSizeInBytes(maxOf(minimum, pcm.sampleRate * Float.SIZE_BYTES / 4))
                .build()
        } catch (e: UnsupportedOperationException) {
            throw IOException("The phone could not open its audio output", e)
        }
        try {
            // A track starts only once its buffer is full, so a short sentence needs silence behind it.
            val audio = pcm.samples.copyOf(pcm.samples.size + track.bufferSizeInFrames)
            var written = 0
            var heard = 0
            var movedAt = SystemClock.elapsedRealtime()
            while (heard < pcm.samples.size) {
                if (written < audio.size) {
                    val count = track.write(audio, written, audio.size - written, AudioTrack.WRITE_NON_BLOCKING)
                    if (count < 0) throw IOException("The audio output stopped (error $count)")
                    written += count
                }
                if (track.playState != AudioTrack.PLAYSTATE_PLAYING) track.play()
                val position = track.playbackHeadPosition
                val now = SystemClock.elapsedRealtime()
                if (position > heard) {
                    if (heard == 0) {
                        if (BuildConfig.DEBUG) Log.d("Voice", "Heard from now, ${pcm.durationMs} ms")
                        onStart()
                    }
                    heard = position
                    movedAt = now
                } else if (now - movedAt > STALL_MS) {
                    throw IOException("The audio output does not respond")
                }
                delay(POLL_MS)
            }
        } finally {
            // pause and flush drop what is buffered; stop() would play it to the end.
            runCatching {
                track.pause()
                track.flush()
            }
            track.release()
        }
    }

    private companion object {
        const val POLL_MS = 10L
        const val STALL_MS = 3_000L
    }
}
