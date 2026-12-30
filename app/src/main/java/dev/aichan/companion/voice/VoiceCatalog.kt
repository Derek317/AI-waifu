package dev.aichan.companion.voice

import dev.aichan.companion.core.perform.Mood
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
enum class EngineId {
    @SerialName("system") SYSTEM,
    @SerialName("kokoro") KOKORO,
    @SerialName("cloud") CLOUD,
    @SerialName("irodori") IRODORI,
}

/** An instruction in both languages; the one that matches the spoken text is sent. */
@Serializable
data class Style(val zh: String, val en: String)

@Serializable
data class MoodVoice(val speed: Float, val style: Style)

/** [style] is who she is; the mood's style, how she feels now, follows it. Only the cloud engine reads styles. */
@Serializable
data class EngineVoice(
    val voice: String,
    val speed: Float,
    val style: Style = Style("", ""),
    val moods: Map<String, MoodVoice> = emptyMap(),
)

/** One character on one engine, with every fallback already applied. */
class Profile(private val voice: EngineVoice, private val defaultMoods: Map<String, MoodVoice>) {
    val voiceId get() = voice.voice
    val baseSpeed get() = voice.speed

    fun speed(mood: Mood) = find(mood)?.speed ?: 1f

    fun style(mood: Mood, chinese: Boolean): String {
        val feeling = find(mood)?.style
        return if (chinese) voice.style.zh + feeling?.zh.orEmpty() else "${voice.style.en} ${feeling?.en.orEmpty()}".trim()
    }

    private fun find(mood: Mood): MoodVoice? =
        listOf(mood.name.lowercase(), "default").firstNotNullOfOrNull { voice.moods[it] ?: defaultMoods[it] }
}

/** assets/catalog/voices.json: the one place where voices are tuned. */
@Serializable
class VoiceCatalog(
    private val default: Map<EngineId, EngineVoice>,
    private val moods: Map<String, MoodVoice>,
    val characters: Map<String, Map<EngineId, EngineVoice>>,
) {
    fun profile(characterId: String, engine: EngineId) =
        Profile(characters[characterId]?.get(engine) ?: default.getValue(engine), moods)

    companion object {
        fun parse(json: String): VoiceCatalog = catalogJson.decodeFromString(json)
    }
}

/** Unknown keys are the notes and source addresses written for people. */
internal val catalogJson = Json { ignoreUnknownKeys = true }
