package dev.aichan.companion.chat

import dev.aichan.companion.core.chat.ChatMessage
import dev.aichan.companion.stage.StageEvent
import dev.aichan.companion.stage.StageRegion
import dev.aichan.companion.stage.StageTouch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.Locale
import kotlin.random.Random

/** One line with its mood tag. [zh] is Traditional Chinese; the research sheets give no Simplified lines. [ja] is only spoken. */
@Serializable
data class TouchLine(val en: String, val zh: String, val ja: String = "")

@Serializable
class TouchPools(val gentle: List<TouchLine>, val repeated: List<TouchLine>, val annoyed: List<TouchLine>)

/**
 * Picks what she says when touched, or null to stay quiet, which is most of the time.
 * [load] gives the text of assets/touch/<id>.json: pools of lines by regions, such as "head hair". A region that is not
 * there, such as the tail of a character without one, has no lines.
 */
class TouchLinePicker(
    private val random: Random = Random,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000 },
    private val load: (characterId: String) -> String,
) {
    private val characters = mutableMapOf<String, Map<StageRegion, TouchPools>>()
    private var last: TouchLine? = null
    private var quietUntil = Long.MIN_VALUE

    /** In [language]; on AUTO that of the user's newest words among [messages], or else of [locale]. */
    fun pick(characterId: String, event: StageEvent, messages: List<ChatMessage>, language: ReplyLanguage, locale: Locale): String? {
        if (clock() < quietUntil) return null
        val pools = characters.getOrPut(characterId) { parse(load(characterId)) }[event.region] ?: return null
        // Between what the stage sends for the first, second and fourth tap there; see web/src/tuning.js.
        val (repeatedFrom, annoyedFrom) = when (event.region) {
            StageRegion.EARS, StageRegion.TAIL, StageRegion.CHEST, StageRegion.SKIRT -> 0.75f to 0.95f
            StageRegion.FACE -> 0.55f to 0.75f
            else -> 0.45f to 0.75f
        }
        val pool = when {
            event.intensity >= annoyedFrom -> pools.annoyed
            event.intensity >= repeatedFrom -> pools.repeated
            else -> pools.gentle
        }
        if (pool === pools.gentle && event.touch == StageTouch.TAP && random.nextInt(GENTLE_ONE_IN) != 0) return null
        val line = pool.filter { it != last }.randomOrNull(random) ?: return null
        last = line
        quietUntil = clock() + COOLDOWN_MS
        return if (PromptBuilder.scripted(language, messages, locale) == ReplyLanguage.ENGLISH) line.en else line.zh
    }

    companion object {
        const val COOLDOWN_MS = 6_000L
        const val GENTLE_ONE_IN = 3

        internal fun parse(text: String): Map<StageRegion, TouchPools> =
            Json.decodeFromString<Map<String, TouchPools>>(text).flatMap { (regions, pools) ->
                regions.split(' ').map { StageRegion.valueOf(it.uppercase(Locale.ROOT)) to pools }
            }.toMap()
    }
}
