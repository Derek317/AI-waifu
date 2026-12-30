package dev.aichan.companion.voice

import dev.aichan.companion.core.perform.Mood
import dev.aichan.companion.core.perform.Segment
import dev.aichan.companion.core.voice.Pcm
import dev.aichan.companion.core.voice.TtsEngine
import dev.aichan.companion.core.voice.VoiceSpec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException

/** An engine with the voice it should use. */
class Speaker(val engine: TtsEngine, val voice: VoiceSpec)

interface AudioSink {
    /** Set by the queue. Called when another app takes the sound for itself. */
    var onInterrupted: () -> Unit

    /** Returns once the last sample was heard. Calls [onStart] when the first one is; silent at once if cancelled. */
    suspend fun play(pcm: Pcm, onStart: () -> Unit)

    /** Lets other apps be loud again. Safe to repeat, from any thread. */
    fun release()
}

/**
 * Speaks segments in order, preparing one ahead while another plays.
 *
 * [speakers] gives the engines to try for the next segment, best first; it is asked once per segment.
 * [scope] must not run on the main thread.
 */
class SpeechQueue(
    private val scope: CoroutineScope,
    private val sink: AudioSink,
    private val listener: Listener,
    private val stepMs: Int = 20,
    private val speakers: () -> List<Speaker>,
) {
    /**
     * Called from any thread, one call at a time and never after [stop] has returned.
     * [stop] waits for a running call, so hand work over (`post`, a StateFlow) and never block here.
     */
    interface Listener {
        /** [envelope] is loudness 0..1, one value per [stepMs]. With nothing to say, [durationMs] is 0 and it is empty. */
        fun onStart(segment: Segment, durationMs: Long, envelope: FloatArray, stepMs: Int)
        fun onEnd(segment: Segment)

        /** Everything queued so far is done. More may still be added. */
        fun onIdle()

        /** Another app took the sound, or the voice was released: everything queued was dropped, without its [onEnd]. */
        fun onInterrupted() = onIdle()
        fun onError(message: String)
    }

    private class Ready(val segment: Segment, val pcm: Pcm?)

    private val lock = Any()
    private var session: Session? = null

    init {
        sink.onInterrupted = ::interrupt
    }

    /** Drops everything queued and says so, unlike [stop]. */
    fun interrupt() = synchronized(lock) { if (session != null) { stop(); listener.onInterrupted() } }

    fun enqueue(segment: Segment) = synchronized(lock) { (session ?: Session().also { session = it }).add(segment) }

    /** Lets the voice get ready for [mood] while there is nothing to say yet. */
    fun prepare(mood: Mood) {
        scope.launch {
            try {
                speakers().firstOrNull()?.let { it.engine.prepare(it.voice, mood) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // the first sentence will meet the same problem and report it
            }
        }
    }

    /** Silences her at once and forgets everything queued. */
    fun stop() {
        synchronized(lock) {
            session?.cancel()
            session = null
        }
        sink.release()
    }

    /** What was queued between two stops. A stopped session can still be finishing a native call; it just cannot speak. */
    private inner class Session {
        private val waiting = Channel<Segment>(Channel.UNLIMITED)
        private var unfinished = 0
        private val job = scope.launch {
            val ready = Channel<Ready>() // no buffer: the synthesizer holds one finished segment until it is taken
            launch { for (segment in waiting) ready.send(Ready(segment, synthesize(segment))) }
            for (next in ready) perform(next)
        }

        fun add(segment: Segment) {
            unfinished++
            waiting.trySend(segment)
        }

        fun cancel() {
            job.cancel()
            // It may have been taking the audio focus just as stop() gave it back.
            job.invokeOnCompletion { synchronized(lock) { if (session == null) sink.release() } }
        }

        private inline fun tell(call: Listener.() -> Unit) = synchronized(lock) { if (session === this) listener.call() }

        private suspend fun synthesize(segment: Segment): Pcm? {
            if (segment.words.none(Char::isLetterOrDigit)) return null
            for (speaker in speakers()) {
                try {
                    val pcm = speaker.engine.synthesize(segment.words, speaker.voice, segment.mood ?: Mood.DEFAULT)
                    if (pcm.samples.isEmpty()) throw IOException("The ${speaker.engine.id} voice made no sound for this text")
                    return pcm
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    tell { onError(e.message ?: e.toString()) }
                }
            }
            return null
        }

        private suspend fun perform(next: Ready) {
            var started = false
            if (next.pcm != null) {
                val levels = envelope(next.pcm, stepMs)
                try {
                    sink.play(next.pcm) {
                        started = true
                        tell { onStart(next.segment, next.pcm.durationMs, levels, stepMs) }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    tell { onError(e.message ?: e.toString()) }
                }
            }
            if (!started) tell { onStart(next.segment, 0, FloatArray(0), stepMs) }
            tell { onEnd(next.segment) }
            tell {
                if (--unfinished == 0) {
                    sink.release()
                    onIdle()
                }
            }
        }
    }
}
