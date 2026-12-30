package dev.aichan.companion.voice

import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okio.Buffer
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.archivers.tar.TarConstants
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.security.MessageDigest

class VoiceModelStoreTest {
    @get:Rule val temp = TemporaryFolder()

    private fun archive(vararg names: String, link: Byte? = null): ByteArray {
        val bytes = ByteArrayOutputStream()
        TarArchiveOutputStream(BZip2CompressorOutputStream(bytes)).use { tar ->
            names.forEach { name ->
                val entry = if (link == null) TarArchiveEntry(name, true) else TarArchiveEntry(name, link).apply { linkName = "/etc" }
                val body = if (link == null) name.toByteArray() else ByteArray(0)
                entry.size = body.size.toLong()
                tar.putArchiveEntry(entry)
                tar.write(body)
                tar.closeArchiveEntry()
            }
        }
        return bytes.toByteArray()
    }

    private fun unpack(bytes: ByteArray, vararg wanted: String): File {
        val target = File(temp.root, "target")
        runBlocking { unpackTarBz2(bytes.inputStream(), target, wanted.toSet()) }
        return target
    }

    @Test
    fun `only wanted files are written`() {
        val target = unpack(archive("m/a.txt", "m/skip.txt"), "m/a.txt")
        assertEquals("m/a.txt", File(target, "m/a.txt").readText())
        assertFalse(File(target, "m/skip.txt").exists())
    }

    @Test
    fun `paths that leave the folder are refused`() {
        listOf("../a", "m/../../a", "/etc/a", "C:/a", "m\\..\\a", "..").forEach { name ->
            assertThrows(name, IOException::class.java) { safeEntryName(name) }
        }
        assertEquals("m/a..b", safeEntryName("./m/a..b"))
        assertThrows(IOException::class.java) { unpack(archive("../evil.txt"), "../evil.txt") }
        assertFalse(File(temp.root, "evil.txt").exists())
    }

    @Test
    fun `links are refused`() {
        listOf(TarConstants.LF_SYMLINK, TarConstants.LF_LINK).forEach { kind ->
            assertThrows(IOException::class.java) { unpack(archive("m/a.txt", link = kind), "m/a.txt") }
        }
    }

    @Test
    fun `an archive without a needed file is refused`() {
        assertThrows(IOException::class.java) { unpack(archive("m/a.txt"), "m/a.txt", "m/b.txt") }
    }

    private fun store(server: MockWebServer, body: ByteArray, files: List<String>) = VoiceModelStore(
        File(temp.root, "models"),
        VoiceModel(
            "v", server.url("/v").toString(), body.size.toLong(),
            MessageDigest.getInstance("SHA-256").digest(body).joinToString("") { "%02x".format(it) }, "m", files,
        ),
    )

    @Test
    fun `install, then delete`() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            val body = archive("m/a.txt")
            server.enqueue(MockResponse.Builder().body(Buffer().write(body)).build())
            val store = store(server, body, listOf("a.txt"))
            assertEquals(ModelState.Missing, store.state.value)
            store.install()
            assertEquals(ModelState.Ready, store.state.value)
            assertTrue(File(store.folder!!, "a.txt").isFile)
            assertEquals(listOf("v"), File(temp.root, "models").list()!!.toList()) // no archive left behind
            store.delete()
            assertNull(store.folder)
            assertEquals(0, File(temp.root, "models").list()!!.size)
        }
    }

    @Test
    fun `a failed unpack is not an installed model`() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            val body = archive("m/a.txt")
            server.enqueue(MockResponse.Builder().body(Buffer().write(body)).build())
            val store = store(server, body, listOf("a.txt", "b.txt"))
            store.install()
            assertTrue(store.state.value is ModelState.Failed)
            assertNull(store.folder)
        }
    }

    @Test
    fun `the shipped entry keeps every file the engine loads`() {
        val model = VoiceModelCatalog.parse(File("src/main/assets/catalog/voice-models.json").readText()).models.single()
        assertEquals(64, model.sha256.length)
        val needed = listOf(
            "model.int8.onnx", "voices.bin", "tokens.txt", "lexicon-us-en.txt", "lexicon-zh.txt",
            "phone-zh.fst", "date-zh.fst", "number-zh.fst",
        )
        assertTrue(model.files.containsAll(needed))
    }
}
