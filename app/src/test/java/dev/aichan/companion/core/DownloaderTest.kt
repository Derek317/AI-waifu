package dev.aichan.companion.core

import dev.aichan.companion.core.download.DownloadProgress
import dev.aichan.companion.core.download.Downloader
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.SocketEffect
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlin.random.Random

class DownloaderTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val server = MockWebServer()
    private val content = Random(1).nextBytes(300_000)
    private val sha256 = MessageDigest.getInstance("SHA-256").digest(content).joinToString("") { "%02x".format(it) }
    private val dest by lazy { File(folder.root, "models/model.bin") }
    private val part by lazy { File(folder.root, "models/model.bin.part") }

    @Before
    fun start() = server.start()

    @After
    fun stop() = server.close()

    private fun download(sha256: String = this.sha256): List<DownloadProgress> =
        runBlocking { Downloader().download(server.url("/model.bin").toString(), dest, sha256).toList() }

    private fun body(bytes: ByteArray) = MockResponse.Builder().body(Buffer().write(bytes))

    private fun writePart(bytes: ByteArray) {
        part.parentFile!!.mkdirs()
        part.writeBytes(bytes)
    }

    @Test
    fun `downloads, verifies and renames`() {
        server.enqueue(body(content).build())
        val progress = download(sha256.uppercase())
        assertEquals(DownloadProgress(300_000, 300_000), progress.last())
        assertArrayEquals(content, dest.readBytes())
        assertFalse(part.exists())
        assertNull(server.takeRequest().headers["Range"])
    }

    @Test
    fun `resumes where a broken connection stopped`() {
        server.enqueue(body(content).onResponseBody(SocketEffect.CloseSocket()).build())
        assertThrows(IOException::class.java) { download() }
        assertFalse(dest.exists())
        val have = part.length().toInt()
        assertTrue("$have bytes kept", have in 1 until content.size)
        assertArrayEquals(content.copyOf(have), part.readBytes())

        server.enqueue(
            body(content.copyOfRange(have, content.size)).code(206)
                .setHeader("Content-Range", "bytes $have-299999/300000").build(),
        )
        val progress = download()
        server.takeRequest()
        assertEquals("bytes=$have-", server.takeRequest().headers["Range"])
        assertEquals(DownloadProgress(300_000, 300_000), progress.last())
        assertArrayEquals(content, dest.readBytes())
    }

    @Test
    fun `starts over when the server ignores the range`() {
        writePart(content.copyOf(1000))
        server.enqueue(body(content).build())
        download()
        assertArrayEquals(content, dest.readBytes())
    }

    @Test
    fun `refuses a range it did not ask for`() {
        writePart(content.copyOf(1000))
        server.enqueue(body(content).code(206).setHeader("Content-Range", "bytes 0-299999/300000").build())
        assertThrows(IOException::class.java) { download() }
        assertEquals(1000, part.length())
    }

    @Test
    fun `finishes a file that was complete but not yet checked`() {
        writePart(content)
        server.enqueue(MockResponse.Builder().code(416).build())
        download()
        assertArrayEquals(content, dest.readBytes())
    }

    @Test
    fun `wrong checksum leaves nothing behind, so the next try starts clean`() {
        server.enqueue(body(content).build())
        val error = assertThrows(IOException::class.java) { download("0".repeat(64)) }
        assertTrue(error.message!!.contains("Checksum"))
        assertFalse(dest.exists())
        assertFalse(part.exists())
    }

    @Test
    fun `http error keeps the part file`() {
        writePart(content.copyOf(1000))
        server.enqueue(MockResponse.Builder().code(503).build())
        assertThrows(IOException::class.java) { download() }
        assertEquals(1000, part.length())
    }

    @Test
    fun `an already verified file is not fetched again, a stale one is replaced`() {
        dest.parentFile!!.mkdirs()
        dest.writeBytes(content)
        download()
        assertEquals(0, server.requestCount)

        dest.writeText("old revision")
        server.enqueue(body(content).build())
        download()
        assertArrayEquals(content, dest.readBytes())
    }
}
