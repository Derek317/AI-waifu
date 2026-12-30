package dev.aichan.companion.voice

import dev.aichan.companion.core.voice.Pcm
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

enum class SampleFormat(val bytes: Int) { U8(1), S16(2), F32(4) }

/** Raw little-endian samples, mixed down to mono. An incomplete last frame is dropped. */
fun decodePcm(bytes: ByteArray, sampleRate: Int, channels: Int, format: SampleFormat): Pcm {
    if (sampleRate <= 0 || channels <= 0) throw IOException("The audio has no valid sample rate or channel count")
    val data = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    val samples = FloatArray(bytes.size / (format.bytes * channels)) {
        var sum = 0f
        repeat(channels) {
            sum += when (format) {
                SampleFormat.U8 -> ((data.get().toInt() and 0xff) - 128) / 128f
                SampleFormat.S16 -> data.short / 32768f
                SampleFormat.F32 -> data.float.let { if (it.isFinite()) it.coerceIn(-1f, 1f) else 0f }
            }
        }
        sum / channels
    }
    return Pcm(samples, sampleRate)
}

/** RIFF/WAVE with 8 or 16-bit integer or 32-bit float samples. */
fun decodeWav(bytes: ByteArray): Pcm {
    val data = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    fun tag(at: Int) = String(bytes, at, 4, Charsets.ISO_8859_1)
    if (bytes.size < 12 || tag(0) != "RIFF" || tag(8) != "WAVE") throw IOException("The audio is not a WAV file")

    var format: SampleFormat? = null
    var channels = 0
    var sampleRate = 0
    var at = 12
    while (at + 8 <= bytes.size) {
        val id = tag(at)
        val start = at + 8
        val left = bytes.size - start
        // A streamed WAV states a data size of 0xFFFFFFFF or 0; both mean "to the end".
        val stated = data.getInt(at + 4)
        val size = if (stated < 0 || (id == "data" && stated == 0)) left else minOf(stated, left)
        if (id == "fmt ") {
            if (size < 16) throw IOException("The WAV header is cut short")
            var code = data.getShort(start).toInt() and 0xffff
            // WAVE_FORMAT_EXTENSIBLE keeps the real code at the start of its sub-format id.
            if (code == 0xfffe && size >= 26) code = data.getShort(start + 24).toInt() and 0xffff
            channels = data.getShort(start + 2).toInt()
            sampleRate = data.getInt(start + 4)
            val bits = data.getShort(start + 14).toInt()
            format = when {
                code == 1 && bits == 8 -> SampleFormat.U8
                code == 1 && bits == 16 -> SampleFormat.S16
                code == 3 && bits == 32 -> SampleFormat.F32
                else -> throw IOException("Unsupported WAV format $code with $bits bits")
            }
        } else if (id == "data") {
            val found = format ?: throw IOException("The WAV file has no format header")
            return decodePcm(bytes.copyOfRange(start, start + size), sampleRate, channels, found)
        }
        val next = start.toLong() + size + (size and 1) // chunks are padded to an even length
        if (next > bytes.size) break
        at = next.toInt()
    }
    throw IOException("The WAV file has no audio data")
}

val Pcm.durationMs: Long get() = samples.size * 1000L / sampleRate

/** RMS loudness, one value per [stepMs], scaled so that the loudest step is 1. */
fun envelope(pcm: Pcm, stepMs: Int): FloatArray {
    val step = (pcm.sampleRate.toLong() * stepMs / 1000).toInt().coerceAtLeast(1)
    val levels = FloatArray((pcm.samples.size + step - 1) / step) { i ->
        val from = i * step
        val to = minOf(from + step, pcm.samples.size)
        var sum = 0.0
        for (n in from until to) sum += pcm.samples[n].toDouble() * pcm.samples[n]
        sqrt(sum / (to - from)).toFloat()
    }
    val peak = levels.maxOrNull() ?: 0f
    if (peak < 0.001f) return FloatArray(levels.size) // silence must not be scaled up into speech
    return FloatArray(levels.size) { levels[it] / peak }
}

/** Han characters mean Chinese; anything else is read as English. */
fun isChinese(text: String) = text.any { Character.UnicodeScript.of(it.code) == Character.UnicodeScript.HAN }
