package dev.aichan.companion.ui

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.PI
import kotlin.math.roundToInt

// The arithmetic of the home page, kept free of Compose so that it can be tested.

/**
 * How many places the item at [index] is from the middle; negative is left. The ring turns by raising [position],
 * which may grow without end: the last item is always followed by the first.
 */
internal fun ringOffset(index: Int, position: Float, count: Int): Float {
    val turned = (index - position).mod(count.toFloat())
    return if (turned >= count / 2f) turned - count else turned
}

/** The item nearest to the middle. */
internal fun centred(position: Float, count: Int): Int = position.roundToInt().mod(count)

/** The position nearest to [position] that has [index] in the middle, so the ring takes the short way there. */
internal fun positionOf(index: Int, position: Float, count: Int): Float =
    floor(position + 0.5f).let { it + ringOffset(index, it, count) }

/** 1 in the middle, 0 from one place away on, smooth in between. */
internal fun emphasis(offset: Float): Float = (cos(PI.toFloat() * abs(offset).coerceAtMost(1f)) + 1) / 2

private const val DRIFT_MS = 3000f // from one character to the next

/**
 * How far the ring drifts in a frame of [frameMs], [sinceMs] after it set off, which it does gently. One long frame
 * counts as a short one: the app may have been in the background for hours in between.
 */
internal fun driftStep(frameMs: Float, sinceMs: Float): Float =
    frameMs.coerceAtMost(50f) / DRIFT_MS * (sinceMs / 800f).coerceIn(0f, 1f)

/** The parts of the calling animation, in milliseconds from the double tap. Her stage slides in once she is gone. */
internal const val CALL_RISE_MS = 700
internal const val CALL_HOLD_MS = 1500
internal const val CALL_LEAVE_MS = 550
internal const val CALL_GONE_MS = CALL_RISE_MS + CALL_HOLD_MS + CALL_LEAVE_MS
internal const val STAGE_SLIDE_MS = 650
internal const val CALL_MS = CALL_GONE_MS + STAGE_SLIDE_MS

/**
 * One moment of the calling animation. [rise] is 0 where she stood and 1 in the top third, [leave] is 1 once she is
 * above the screen, [aura] is its strength, [dim] is how far the home page has given way to the chat, [slide] is 1 once
 * her stage is in its place.
 */
internal data class CallFrame(val rise: Float, val leave: Float, val aura: Float, val dim: Float, val slide: Float)

internal fun callFrame(ms: Float): CallFrame {
    fun part(from: Int, length: Int) = ((ms - from) / length).coerceIn(0f, 1f)
    val rise = part(0, CALL_RISE_MS)
    val leave = part(CALL_RISE_MS + CALL_HOLD_MS, CALL_LEAVE_MS)
    // Full for the whole hold, so it comes in while she rises and goes with her.
    val aura = part(CALL_RISE_MS / 3, CALL_RISE_MS * 2 / 3) - leave
    val slide = part(CALL_GONE_MS, STAGE_SLIDE_MS)
    return CallFrame(
        rise = 1 - (1 - rise) * (1 - rise) * (1 - rise),
        leave = leave * leave * leave,
        aura = max(0f, aura),
        dim = part(0, CALL_RISE_MS / 2),
        slide = 1 - (1 - slide) * (1 - slide) * (1 - slide),
    )
}

/** What the home page is doing. [id] is whom it concerns. */
internal sealed interface Call {
    data object None : Call

    /** The licence is shown. */
    data class Asking(val id: String) : Call

    /** She is being downloaded and comes as soon as she is here. */
    data class Awaiting(val id: String) : Call

    /** The animation runs and the chat is on its way. */
    data class Coming(val id: String) : Call
}

internal sealed interface CallEvent {
    data class Called(val id: String, val installed: Boolean) : CallEvent
    data object Accepted : CallEvent
    data object Refused : CallEvent

    /** Someone else is in the middle now. */
    data object MovedAway : CallEvent
    data class Installed(val ids: Set<String>) : CallEvent
    data object DownloadEnded : CallEvent

    /** The home page is in front again, after the chat or after Back during the animation. */
    data object Returned : CallEvent
}

internal fun Call.next(event: CallEvent): Call = when (event) {
    is CallEvent.Called -> if (this is Call.Coming) this else if (event.installed) Call.Coming(event.id) else Call.Asking(event.id)
    CallEvent.Accepted -> if (this is Call.Asking) Call.Awaiting(id) else this
    CallEvent.Refused -> if (this is Call.Asking) Call.None else this
    CallEvent.MovedAway, CallEvent.DownloadEnded -> if (this is Call.Awaiting) Call.None else this
    is CallEvent.Installed -> if (this is Call.Awaiting && id in event.ids) Call.Coming(id) else this
    CallEvent.Returned -> if (this is Call.Coming) Call.None else this
}
