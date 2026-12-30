package dev.aichan.companion.voice

import dev.aichan.companion.core.perform.Mood
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class VoiceCatalogTest {
    // Unit tests run in the module's folder.
    private val shipped = VoiceCatalog.parse(File("src/main/assets/catalog/voices.json").readText())

    @Test
    fun `the shipped catalogue covers every character, engine and mood`() {
        assertEquals(
            setOf("deepseek", "glm", "kimi", "minimax", "qwen", "gpt", "claude", "gemini", "grok"),
            shipped.characters.keys,
        )
        shipped.characters.forEach { (id, engines) ->
            assertEquals(id, EngineId.entries.toSet(), engines.keys)
            Mood.entries.forEach { mood ->
                assertTrue(shipped.profile(id, EngineId.KOKORO).speed(mood) > 0)
                assertTrue(shipped.profile(id, EngineId.CLOUD).style(mood, chinese = true).isNotEmpty())
            }
            // Each mood must be its own entry, not the silent fallback to "default".
            assertEquals(Mood.entries.size, Mood.entries.map { shipped.profile(id, EngineId.CLOUD).style(it, chinese = false) }.toSet().size)
        }
    }

    @Test
    fun `every character has her own Chinese female Kokoro voice`() {
        val voices = shipped.characters.keys.map { shipped.profile(it, EngineId.KOKORO).voiceId.toInt() }
        assertEquals(9, voices.toSet().size)
        assertTrue(voices.all { it in 3..57 })
    }

    @Test
    fun `only female cloud presets, and no two characters sound the same on paper`() {
        val cloud = shipped.characters.keys.map { shipped.profile(it, EngineId.CLOUD) }
        assertTrue(cloud.all { it.voiceId in listOf("anna", "bella", "claire", "diana") })
        assertEquals(9, cloud.map { it.voiceId to it.style(Mood.DEFAULT, true) }.toSet().size)
    }

    private val small = VoiceCatalog.parse(
        """{"notes":"x",
        "moods":{"default":{"speed":1.5,"style":{"zh":"平","en":"plain"}},"happy":{"speed":1.1,"style":{"zh":"乐","en":"glad"}}},
        "default":{"system":{"voice":"","speed":1},"kokoro":{"voice":"3","speed":1},"cloud":{"voice":"claire","speed":1}},
        "characters":{"a":{"cloud":{"voice":"anna","speed":0.9,"style":{"zh":"柔，","en":"Softly,"},
        "moods":{"happy":{"speed":2,"style":{"zh":"笑","en":"laughing"}}}}}}}""",
    )

    @Test
    fun `an unknown character or engine entry falls back to the default voice`() {
        assertEquals("3", small.profile("nobody", EngineId.KOKORO).voiceId)
        assertEquals("3", small.profile("a", EngineId.KOKORO).voiceId)
        assertEquals("glad", small.profile("nobody", EngineId.CLOUD).style(Mood.HAPPY, chinese = false))
    }

    @Test
    fun `a character's own mood wins, and a missing mood uses the default mood`() {
        val a = small.profile("a", EngineId.CLOUD)
        assertEquals(2f, a.speed(Mood.HAPPY), 0f)
        assertEquals("Softly, laughing", a.style(Mood.HAPPY, chinese = false))
        assertEquals(1.5f, a.speed(Mood.SHY), 0f)
        assertEquals("柔，平", a.style(Mood.SHY, chinese = true))
    }

    @Test
    fun `clips are recognised by content`() {
        assertEquals("wav", VoiceSettings.clipType("RIFF....WAVE".toByteArray()))
        assertEquals("mpeg", VoiceSettings.clipType("ID3...".toByteArray()))
        assertEquals("mpeg", VoiceSettings.clipType(byteArrayOf(-1, 0xfb.toByte(), 0)))
        assertEquals("opus", VoiceSettings.clipType("OggS...".toByteArray()))
        assertEquals(null, VoiceSettings.clipType("<html>".toByteArray()))
    }
}
