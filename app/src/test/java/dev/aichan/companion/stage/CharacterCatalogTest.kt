package dev.aichan.companion.stage

import kotlinx.coroutines.test.runTest
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.Locale

class CharacterCatalogTest {
    @get:Rule val folder = TemporaryFolder()

    private val catalog = CharacterCatalog.parse(File("src/main/assets/catalog/character-packs.json").readText())

    private fun sha256(bytes: ByteArray) =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    @Test
    fun `lists the nine characters, each complete and from a pinned commit`() {
        assertEquals(
            listOf("deepseek", "glm", "kimi", "minimax", "qwen", "gpt", "claude", "gemini", "grok"),
            catalog.map { it.id },
        )
        assertEquals(listOf("deepseek"), catalog.filter { it.bundled }.map { it.id })
        for (entry in catalog) {
            assertTrue(entry.id, CharacterPacks.ID.matches(entry.id) && Regex("#[0-9A-Fa-f]{6}").matches(entry.accent))
            assertTrue(entry.id, entry.license.isNotBlank() && entry.credits.isNotBlank() && entry.licenseUrls.size == 2)
            val files = entry.sources.flatMap { it.files }
            assertEquals(entry.id, files.size, files.map { it.to }.toSet().size)
            for (file in files) {
                PackInstaller.target(folder.root, file.to)
                assertTrue(file.to, file.size > 0 && Regex("[0-9a-f]{64}").matches(file.sha256))
            }
            assertTrue(entry.sources.all { Regex("[0-9a-f]{40}").matches(it.commit) })
            // Where CharacterPacks and PoseStore look.
            assertTrue(files.map { it.to }.containsAll(listOf("pack.json", "rig.json", "LICENSE.md", "chibi/idle.webp", "chibi/character.json")))
        }
        assertTrue(catalog.first { it.id == "gpt" }.sources[0].files.all { it.path == "LICENSE.md" || it.path.startsWith("characters/astra/") })
        assertEquals("GPT 娘", catalog.first { it.id == "gpt" }.text(Locale.TAIWAN).name)
    }

    @Test
    fun `the bundled character is exactly what the catalogue says`() {
        for (file in catalog.first { it.bundled }.sources.flatMap { it.files }) {
            val place = if (file.to.startsWith("chibi/")) file.to else "live2d/${file.to}"
            val bytes = File("src/main/assets/characters/deepseek/$place").readBytes()
            assertEquals(file.to, file.size, bytes.size.toLong())
            assertEquals(file.to, file.sha256, sha256(bytes))
        }
    }

    @Test
    fun `the home page has the catalogue's cute picture of every character`() {
        for (entry in catalog) {
            val file = entry.sources.flatMap { it.files }.first { it.to == "chibi/idle.webp" }
            assertEquals(entry.id, file.sha256, sha256(File("src/main/assets/characters/${entry.id}/chibi/idle.webp").readBytes()))
        }
    }

    @Test
    fun `a path that leaves the folder is refused`() {
        for (path in listOf("../a", "a/../../b", "/a", "C:/a", "a\\b", "", ".", "a//b", "a/./b", "a\u0000")) {
            assertThrows(path, IOException::class.java) { PackInstaller.target(folder.root, path) }
        }
        assertEquals(File(folder.root, "parts/a.png"), PackInstaller.target(folder.root, "parts/a.png"))
        for (id in listOf("..", "a/b", "", "A", "a.downloading")) {
            assertThrows(id, IOException::class.java) { PackInstaller(folder.root).folder(id) }
        }
    }

    private fun entry(vararg files: Pair<String, String>, badChecksum: String? = null) = CharacterEntry(
        "kimi", false, "#000000", emptyMap(), "", emptyList(), "",
        listOf(PackSource("r", "c", files.map { (to, text) ->
            PackFile(to, to, text.length.toLong(), sha256((if (to == badChecksum) "x" else text).toByteArray()))
        })),
    )

    @Test
    fun `a character appears only when every file is there`() = runTest {
        val contents = arrayOf("pack.json" to "{}", "parts/a.png" to "aaaa", "chibi/idle.webp" to "bb")
        MockWebServer().use { server ->
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest) =
                    MockResponse(body = contents.first { "/${it.first}" == request.url.encodedPath }.second)
            }
            server.start()
            val installer = PackInstaller(folder.root) { _, file -> server.url("/${file.path}").toString() }

            assertThrows(IOException::class.java) {
                kotlinx.coroutines.runBlocking { installer.install(entry(*contents, badChecksum = "chibi/idle.webp")) {} }
            }
            assertFalse(installer.isInstalled("kimi"))
            assertFalse(File(folder.root, "kimi").exists())

            var progress = 0L
            installer.install(entry(*contents)) { progress = it }
            assertEquals(8L, progress)
            assertTrue(installer.isInstalled("kimi"))
            assertEquals("bb", File(folder.root, "kimi/chibi/idle.webp").readText())
            assertEquals(4, server.requestCount) // the second try fetched only the file that had failed

            installer.delete("kimi")
            assertEquals(emptyList<String>(), folder.root.list()!!.toList())
        }
    }

    @Test
    fun `an unsafe path stops the download before anything is written`() {
        val root = File(folder.root, "packs")
        assertThrows(IOException::class.java) {
            kotlinx.coroutines.runBlocking { PackInstaller(root).install(entry("pack.json" to "{}", "../evil" to "x")) {} }
        }
        assertEquals(emptyList<String>(), folder.root.list()!!.toList())
    }
}
