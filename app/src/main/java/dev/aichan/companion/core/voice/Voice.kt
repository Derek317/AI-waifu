package dev.aichan.companion.core.voice

import dev.aichan.companion.core.perform.Mood

/** Mono samples, -1 to 1. */
class Pcm(val samples: FloatArray, val sampleRate: Int)

data class VoiceSpec(val engineId: String, val voiceId: String, val baseSpeed: Float)

interface TtsEngine {
    val id: String
    suspend fun isReady(): Boolean
    suspend fun synthesize(text: String, voice: VoiceSpec, mood: Mood): Pcm

    /** Gets ready to speak in [mood], if that takes time, before there is anything to say. */
    suspend fun prepare(voice: VoiceSpec, mood: Mood) {}
}
