package dev.aichan.companion.core.perform

enum class Mood { DEFAULT, HAPPY, FOCUSED, AMUSED, SLEEPY, SHY, SURPRISED, SMUG, SIGNATURE }

enum class Gesture { NOD, SHAKE, TILT }

/**
 * One sentence to perform.
 * [mood] is the mood in force for this text, or null while the reply has not set one.
 * [text] is empty only when a reply ends with a tag that no text follows: change the face, say nothing.
 */
data class Segment(
    val text: String,
    val mood: Mood?,
    val gestures: List<Gesture>,
    /** What the voice says instead of [text], when it speaks another language than the user reads. */
    val spoken: String? = null,
) {
    val words get() = spoken ?: text
}
