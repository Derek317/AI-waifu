package dev.aichan.companion.stage

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull

/** What a touch can land on. MISS is the empty space around her. */
enum class StageRegion { HEAD, HAIR, FACE, EYES, EARS, CHEST, ARMS, SKIRT, TAIL, ACCESSORY, MISS }

enum class StageTouch { TAP, DOUBLE, LONG }

/**
 * She was touched and reacts to it. [reaction] is an id from web/src/tuning.js, such as "poke_pout".
 * [intensity] is 0..1 and rises when she is touched again and again.
 */
data class StageEvent(val region: StageRegion, val touch: StageTouch, val reaction: String, val intensity: Float) {
    companion object {
        private const val MAX_LENGTH = 256
        private val KEYS = setOf("type", "region", "gesture", "reaction", "intensity")
        private val REACTION = Regex("[a-z][a-z0-9_]{0,31}")

        /** Reads one message of the stage page. Anything but the exact expected shape gives null. */
        fun parse(message: String?): StageEvent? {
            if (message == null || message.length > MAX_LENGTH) return null
            val json = runCatching { Json.parseToJsonElement(message) }.getOrNull() as? JsonObject ?: return null
            if (json.keys != KEYS) return null
            fun text(key: String) = (json[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
            if (text("type") != "touch") return null
            val region = StageRegion.entries.find { it.name.lowercase() == text("region") } ?: return null
            val touch = StageTouch.entries.find { it.name.lowercase() == text("gesture") } ?: return null
            val reaction = text("reaction")?.takeIf(REACTION::matches) ?: return null
            val number = (json["intensity"] as? JsonPrimitive)?.takeUnless { it.isString }?.doubleOrNull
            val intensity = number?.takeIf { it in 0.0..1.0 } ?: return null
            return StageEvent(region, touch, reaction, intensity.toFloat())
        }
    }
}
