package dev.aichan.companion.voice

import dev.aichan.companion.core.voice.Pcm
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

class AudioTest {
    private fun little(size: Int, fill: ByteBuffer.() -> Unit): ByteArray =
        ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN).apply(fill).array()

    private fun wav(code: Int, bits: Int, channels: Int, data: ByteArray, statedSize: Int = data.size, before: ByteArray = ByteArray(0)) =
        "RIFF".toByteArray() + ByteArray(4) + "WAVE".toByteArray() + before +
            "fmt ".toByteArray() + little(20) {
                putInt(16)
                putShort(code.toShort())
                putShort(channels.toShort())
                putInt(24000)
                putInt(24000 * channels * bits / 8)
                putShort((channels * bits / 8).toShort())
                putShort(bits.toShort())
            } + "data".toByteArray() + little(4) { putInt(statedSize) } + data

    private val shorts = little(6) { putShort(0); putShort(16384); putShort(-32768) }

    @Test
    fun `16-bit wav`() {
        val pcm = decodeWav(wav(1, 16, 1, shorts))
        assertEquals(24000, pcm.sampleRate)
        assertArrayEquals(floatArrayOf(0f, 0.5f, -1f), pcm.samples, 0f)
    }

    @Test
    fun `float wav is clipped to range`() {
        val data = little(12) { putFloat(0.25f); putFloat(-2f); putFloat(Float.NaN) }
        assertArrayEquals(floatArrayOf(0.25f, -1f, 0f), decodeWav(wav(3, 32, 1, data)).samples, 0f)
    }

    @Test
    fun `stereo is mixed down`() {
        val data = little(4) { putShort(16384); putShort(-16384) }
        assertArrayEquals(floatArrayOf(0f), decodeWav(wav(1, 16, 2, data)).samples, 0f)
    }

    @Test
    fun `other chunks are skipped, with their padding`() {
        val list = "LIST".toByteArray() + little(4) { putInt(3) } + ByteArray(4)
        assertEquals(3, decodeWav(wav(1, 16, 1, shorts, before = list)).samples.size)
    }

    @Test
    fun `a streamed wav with an unknown size is read to its end`() {
        listOf(-1, 0).forEach { assertEquals(3, decodeWav(wav(1, 16, 1, shorts, statedSize = it)).samples.size) }
    }

    @Test
    fun `anything else is refused, not played as noise`() {
        listOf(ByteArray(0), "ID3 an mp3 file, not a wav".toByteArray(), wav(1, 24, 1, ByteArray(6)), wav(1, 16, 1, shorts).copyOf(30))
            .forEach { assertThrows(IOException::class.java) { decodeWav(it) } }
    }

    @Test
    fun `raw pcm`() {
        assertArrayEquals(floatArrayOf(0f, 0.5f, -1f), decodePcm(shorts + 7, 16000, 1, SampleFormat.S16).samples, 0f)
        assertArrayEquals(floatArrayOf(-1f, 0f), decodePcm(byteArrayOf(0, -128), 16000, 1, SampleFormat.U8).samples, 0f)
    }

    @Test
    fun `envelope has one value per step and peaks at 1`() {
        val pcm = Pcm(FloatArray(1000) { if (it < 320) 0f else if (it < 640) 0.2f else 0.4f }, 16000)
        assertArrayEquals(floatArrayOf(0f, 0.5f, 1f, 1f), envelope(pcm, 20), 0.001f)
        assertEquals(62L, pcm.durationMs)
    }

    @Test
    fun `envelope of silence stays silent`() {
        assertArrayEquals(FloatArray(2), envelope(Pcm(FloatArray(640) { 0.0001f }, 16000), 20), 0f)
        assertEquals(0, envelope(Pcm(FloatArray(0), 16000), 20).size)
    }

    @Test
    fun `script decides the language`() {
        assertTrue(isChinese("DeepSeek 来啦！"))
        assertFalse(isChinese("Hello, 42!"))
    }
}
