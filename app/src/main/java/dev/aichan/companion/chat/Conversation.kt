package dev.aichan.companion.chat

import dev.aichan.companion.core.chat.ChatEvent
import dev.aichan.companion.core.chat.ChatMessage
import dev.aichan.companion.core.chat.ChatProvider
import dev.aichan.companion.core.chat.Role
import dev.aichan.companion.core.perform.Mood
import dev.aichan.companion.core.perform.ReplyParser
import dev.aichan.companion.core.perform.Segment
import dev.aichan.companion.core.state.CompanionState
import dev.aichan.companion.stage.StageController
import dev.aichan.companion.stage.StageEvent
import dev.aichan.companion.voice.SpeechQueue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sin

/** What performs segments one after another and tells a [SpeechQueue.Listener]. */
interface VoiceOutput {
    fun enqueue(segment: Segment)
    fun stop()
    fun prepare(mood: Mood) {}
}

/** What the model is sent: her instructions and the messages so far. */
class Prompt(val system: String, val messages: List<ChatMessage>)

/**
 * One bubble. [text] is what is shown; [message] is what she remembers: the same words with her tags,
 * without which the chat model soon stops using them. A failure notice has no [message].
 * While she speaks, [text] grows with her voice; until then it can be empty.
 */
data class ChatLine(val role: Role, val text: String, val message: ChatMessage?)

data class ChatState(
    /** Whose conversation this is. The CompanionBus may already name the next character. */
    val characterId: String = "",
    val lines: List<ChatLine> = emptyList(),
    /** False until the character's history is loaded. */
    val ready: Boolean = false,
    /** From sending, or a touch she answers, until she has finished speaking. */
    val replying: Boolean = false,
    /** Her answer to a touch, for as long as it is shown. Never part of [lines]. */
    val touchLine: String? = null,
    val muted: Boolean = false,
    val voiceError: String? = null,
    /** What she remembers from before the messages the model still reads, as [MemoryNote] writes it. */
    val note: String = "",
)

/**
 * Runs one conversation: message, streamed reply, voice, face, and what the pet and the widget show.
 * Every function must be called on [scope]'s dispatcher, which must be single-threaded.
 */
class Conversation(
    private val scope: CoroutineScope,
    private val provider: suspend () -> ChatProvider,
    private val prompt: suspend (characterId: String, note: String, asked: List<ChatMessage>) -> Prompt,
    private val notePrompt: suspend (messages: List<ChatMessage>) -> Prompt,
    private val touchLine: (characterId: String, event: StageEvent, messages: List<ChatMessage>) -> String?,
    private val deflectLine: (characterId: String, messages: List<ChatMessage>) -> String,
    /** Her fixed answer when the newest message speaks of dying, disappearing or self-harm; else null. */
    private val safetyLine: (characterId: String, messages: List<ChatMessage>) -> String?,
    private val history: ChatHistory,
    private val stage: StageController,
    voice: (SpeechQueue.Listener) -> VoiceOutput,
    private val publish: (state: CompanionState?, lastLine: String?) -> Unit,
    private val replyFailed: String,
    muted: Boolean = false,
    /** Her Japanese for the voice while it speaks nothing else, or null while it reads her own words. */
    private val japanese: () -> Japanese? = { null },
) {
    private val mutable = MutableStateFlow(ChatState(muted = muted))
    val state: StateFlow<ChatState> = mutable.asStateFlow()

    // The listener is called from any thread; its events are handled here, in order. An event of an older
    // generation belongs to speech that was stopped after the event was sent.
    private val events = Channel<Pair<Int, () -> Unit>>(Channel.UNLIMITED)
    @Volatile private var generation = 0
    private val listener = object : SpeechQueue.Listener {
        override fun onStart(segment: Segment, durationMs: Long, envelope: FloatArray, stepMs: Int) = post {
            // Neither the chosen voice nor the system voice worked, or she would race through the reply in silence.
            if (durationMs == 0L && segment.words.any(Char::isLetterOrDigit)) goSilent() else perform(segment, durationMs, envelope, stepMs)
        }

        override fun onEnd(segment: Segment) = post {
            pending.removeFirstOrNull()
            awaitVoice()
            finishIfDone()
        }

        override fun onIdle() = post(::finishIfDone)
        override fun onInterrupted() = post(::goSilent)
        override fun onError(message: String) = post { mutable.update { it.copy(voiceError = message) } }

        private fun post(event: () -> Unit) {
            events.trySend(generation to event)
        }
    }
    private val spoken = voice(listener)
    private val silent = SilentVoice(scope, listener)
    private var output: VoiceOutput = spoken

    private var characterId = ""
    private val pending = ArrayDeque<Segment>() // handed to the voice, not finished yet
    private var streaming = false
    private var hushed = false // what she says now stays out of the widget and off the pet, where others may see it
    private var revealed = false // her words are shown as she writes them, not as she says them
    private var drafting = false // a message is typed but not sent
    private var loading: Job? = null
    private var reply: Job? = null
    private var settling: Job? = null
    private var holding: Job? = null
    private var noting: Job? = null // writes her note, then lets the model read ahead

    init {
        scope.launch { for ((from, event) in events) if (from == generation) event() }
    }

    /** Switches to a character and her history. */
    fun select(id: String) {
        interrupt()
        noting?.cancel()
        characterId = id
        show(CompanionState.IDLE)
        mutable.update { it.copy(characterId = id, lines = emptyList(), ready = false, voiceError = null, note = "") }
        loading?.cancel()
        loading = scope.launch {
            val note = history.loadNote(id)
            val saved = history.load(id).map { ChatLine(it.role, if (it.role == Role.USER) it.text else withoutTags(it.text), it) }
            mutable.update { it.copy(lines = saved, ready = true, note = note) }
        }
    }

    /** False when there is nothing to send or the history is still loading. */
    fun send(text: String): Boolean {
        val words = text.trim()
        if (words.isEmpty() || !state.value.ready) return false
        drafting = false
        interrupt()
        noting?.cancel() // the model answers first; the note is tried again after that
        mutable.update {
            it.copy(lines = it.lines + ChatLine(Role.USER, words, ChatMessage(Role.USER, words)), replying = true, voiceError = null)
        }
        save()
        output = if (state.value.muted) silent else spoken
        revealed = state.value.muted
        streaming = true
        show(CompanionState.THINKING)
        reply = scope.launch {
            try {
                stream()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                fail(replyFailed)
            }
        }
        return true
    }

    /**
     * She was touched, and may say a line about it. It runs like a reply, but is neither remembered nor sent to the model.
     * While she replies or speaks, a touch changes nothing here.
     */
    fun onTouch(event: StageEvent) {
        if (!state.value.ready || state.value.replying) return
        val messages = state.value.lines.mapNotNull { it.message }
        if (safetyLine(characterId, messages) != null) return // no teasing right after such a talk
        val line = touchLine(characterId, event, messages) ?: return
        interrupt() // what may still be settling from before
        hushed = false
        revealed = true
        mutable.update { it.copy(replying = true, touchLine = withoutTags(line), voiceError = null) }
        output = if (state.value.muted) silent else spoken
        val segments = ReplyParser().run { feed(line) + finish() }
        val dub = japanese().takeIf { output === spoken } ?: return say(segments)
        val ja = dub.scripted(characterId, line)
        if (ja == null) output = silent
        say(if (ja == null) segments else Japanese.dubbed(segments, ja))
    }

    private fun say(segments: List<Segment>) {
        pending += segments
        segments.forEach(output::enqueue)
        if (holding == null) awaitVoice()
    }

    /** Her words wait for her voice, but never longer than [HOLD_MS] for a sentence. */
    private fun awaitVoice() {
        holding?.cancel()
        holding = if (revealed || pending.isEmpty()) null else scope.launch {
            delay(HOLD_MS)
            showAll()
        }
    }

    /**
     * Speaks [segments], her finished reply, each as soon as its Japanese is written. False, with nothing said, when there is
     * none. A sentence whose Japanese is missing or wrong is only shown, and so is everything after it.
     */
    private suspend fun dub(japanese: Japanese, segments: List<Segment>, said: String): Boolean {
        fun untold(segment: Segment) = segment.spoken == null && segment.text.any(Char::isLetter)
        val left = ArrayDeque(segments)
        val lines = segments.filter(::untold).map { it.text }
        var told = 0
        var stuttered = false
        fun tell(answer: List<String>) {
            while (left.isNotEmpty()) {
                var next = left.first()
                if (untold(next)) {
                    val line = answer.getOrNull(told) ?: return
                    if (IdentityGuard.leaks(characterId, line, said)) return
                    told++
                    next = next.copy(spoken = line)
                }
                left.removeFirst()
                val spoken = if (stuttered) next else Japanese.stutter(listOf(next)).single()
                stuttered = stuttered || next.mood == Mood.SHY && next.spoken != null
                say(listOf(spoken))
            }
        }
        if (lines.isEmpty()) {
            tell(emptyList())
            return true
        }
        val written = StringBuilder()
        val asked = japanese.request(characterId, said, lines)
        provider().translate(asked.system, asked.messages).firstOrNull {
            if (it is ChatEvent.Delta) {
                written.append(it.text)
                tell(Japanese.read(written.toString().substringBeforeLast('\n', "")).take(lines.size - 1))
            }
            // One long sentence can come back as several: the last takes what is left.
            if (it is ChatEvent.Done) {
                val all = Japanese.read(written.toString())
                tell(all.take(lines.size - 1) + listOf(all.drop(lines.size - 1).joinToString("")).filter(String::isNotEmpty))
            }
            it !is ChatEvent.Delta
        }
        if (told == 0) return false
        say(left.map { if (untold(it)) it.copy(spoken = "") else it })
        return true
    }

    private suspend fun stream() {
        val said = state.value.lines.filter { it.role == Role.USER }.map { it.text }
        val parser = ReplyParser()
        var mood: Mood? = null
        var shown = ""
        var remembered = ""
        val dub = japanese().takeIf { output === spoken }
        val held = mutableListOf<Segment>() // shown, and waiting for its Japanese
        fun say(segment: Segment) {
            val tags = listOfNotNull(segment.mood.takeIf { it != mood }) + segment.gestures
            mood = segment.mood
            remembered = join(remembered, tags.joinToString("") { "[${it.name.lowercase()}]" } + segment.text)
            if (segment.text.isNotEmpty()) {
                val first = shown.isEmpty()
                shown = join(shown, segment.text)
                // With a voice the words wait for it: [perform] shows them. A safety line never waits.
                val visible = if (revealed) shown else if (first) "" else state.value.lines.last().text
                val line = ChatLine(Role.ASSISTANT, visible, ChatMessage(Role.ASSISTANT, remembered))
                mutable.update { it.copy(lines = (if (first) it.lines else it.lines.dropLast(1)) + line) }
            }
            if (dub != null) {
                if (held.isEmpty() && !hushed) output.prepare(segment.mood ?: Mood.DEFAULT)
                held += segment
            } else {
                say(listOf(segment))
            }
        }

        fun recite(line: String) {
            val segments = ReplyParser().run { feed(line) + finish() }
            val from = held.size
            segments.forEach(::say)
            if (dub == null) return
            val ja = dub.scripted(characterId, line)
            if (ja == null) {
                output = silent
                showAll()
            } else {
                held.subList(from, held.size).clear()
                held += Japanese.dubbed(segments, ja)
            }
        }
        fun deflect() = recite(deflectLine(characterId, state.value.lines.mapNotNull { it.message }))

        /** True when she gave away the model behind her: a scripted line took the place of that sentence and of the rest. */
        fun accept(segments: List<Segment>): Boolean {
            val clean = segments.takeWhile { !IdentityGuard.leaks(characterId, it.text, said.last()) }
            clean.forEach(::say)
            if (clean.size == segments.size) return false
            deflect()
            return true
        }

        var error: String? = null
        // Asked about her origin, she answers with a scripted line at once: the model never hears the question.
        val safety = safetyLine(characterId, state.value.lines.mapNotNull { it.message })
        hushed = safety != null
        if (hushed) revealed = true
        var deflected = safety != null || IdentityGuard.asksOrigin(characterId, said)
        if (safety != null) recite(safety) else if (deflected) deflect() else {
            val model = provider()
            val asked = prompt(characterId, state.value.note, forModel(if (model.cloud) withoutSafetyTalk(state.value.lines) else state.value.lines))
            // Returning true cancels the stream, which stops the model.
            model.stream(asked.system, asked.messages).firstOrNull {
                if (it is ChatEvent.Error) error = it.message
                if (it is ChatEvent.Delta) deflected = accept(parser.feed(it.text))
                it !is ChatEvent.Delta || deflected
            }
        }
        if (error == null && !deflected) accept(parser.finish())
        if (error != null || shown.isEmpty()) return fail(error ?: replyFailed)
        save()
        if (dub != null) {
            if (output === silent || !dub(dub, held, said.last())) {
                output = silent
                showAll()
                say(held)
            }
        }
        streaming = false
        finishIfDone()
        remember(answered = !deflected)
    }

    /**
     * What may leave the phone: not what she answered with a fixed safety line, nor that line.
     * shortcut: only what [safetyLine] recognises, and it misses indirect hints; upgrade together with SafetyGuard.
     */
    private fun withoutSafetyTalk(lines: List<ChatLine>): List<ChatLine> {
        val said = lines.filter { it.message != null }
        val messages = said.mapNotNull { it.message }
        var hidden = false // her answer follows what it answers
        return said.filterIndexed { i, line ->
            if (line.role == Role.USER) hidden = messages[i].noted || safetyLine(characterId, messages.subList(0, i + 1)) != null
            !hidden
        }
    }

    /** Once enough has been said, the oldest part goes into her note. The model writes it while she is still speaking. */
    private fun remember(answered: Boolean) {
        val old = MemoryNote.due(state.value.lines.mapNotNull { it.message })
        if (old.isEmpty()) {
            if (answered) readAhead() // a scripted line must not load the model
            return
        }
        noting?.cancel()
        noting = scope.launch {
            val all = state.value.lines.mapNotNull { it.message }
            val told = MemoryNote.told(characterId, all, old)
                .filter { message -> safetyLine(characterId, all.subList(0, all.indexOfFirst { it === message } + 1)) == null }
            if (told.isNotEmpty()) {
                val written = StringBuilder()
                var done = false
                try {
                    val asked = notePrompt(told)
                    provider().stream(asked.system, asked.messages).firstOrNull {
                        if (it is ChatEvent.Delta) written.append(it.text)
                        done = it is ChatEvent.Done
                        it !is ChatEvent.Delta
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    return@launch // nothing is lost: the messages wait for the next try
                }
                if (!done) return@launch
                keep(MemoryNote.add(characterId, state.value.note, written.toString(), told) ?: return@launch)
            }
            mutable.update { all ->
                all.copy(lines = all.lines.map { line -> if (old.any { it === line.message }) line.copy(message = line.message?.copy(noted = true)) else line })
            }
            save()
            readAhead()
        }
    }

    /** Lets the model read her sheet and the talk so far while nobody waits, so that only the next message is left to read. */
    private fun readAhead() {
        noting?.cancel()
        noting = scope.launch {
            try {
                val model = provider()
                if (model.cloud) return@launch
                val next = prompt(characterId, state.value.note, forModel(state.value.lines))
                model.prepare(next.system, next.messages)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // the next reply reads everything itself, and says what is wrong
            }
        }
    }

    /** The user corrected her memory. Not kept if it would give away the model behind her. */
    fun editNote(note: String) {
        if (!state.value.ready || MemoryNote.fields(note).zip(MemoryNote.fields(state.value.note)).any { (new, old) -> new != old && MemoryNote.forbidden(characterId, new) }) return
        noting?.cancel() // it started from the old note; it is tried again after the next reply
        keep(note)
    }

    private fun keep(note: String) {
        mutable.update { it.copy(note = note) }
        history.saveNote(characterId, note)
    }

    /** Stops the reply and the voice. What she has said so far stays. */
    fun stop() {
        interrupt()
        show(CompanionState.IDLE)
    }

    fun setMuted(muted: Boolean) {
        mutable.update { it.copy(muted = muted, voiceError = null) }
        if (muted && state.value.replying) goSilent() // turning the sound on again counts from the next reply
    }

    fun clear() {
        stop()
        loading?.cancel()
        noting?.cancel()
        keep("")
        mutable.update { it.copy(lines = emptyList(), ready = true) }
        save()
        publish(null, "")
    }

    fun typing(active: Boolean) {
        drafting = active
        if (state.value.replying) return
        // The first message of a talk: the model is loaded while it is being typed.
        if (active && state.value.ready && noting?.isActive != true) readAhead()
        settling?.cancel()
        show(if (active) CompanionState.LISTENING else CompanionState.IDLE)
    }

    private fun interrupt() {
        reply?.cancel()
        settling?.cancel()
        streaming = false
        silence()
        pending.clear()
        showAll()
        awaitVoice()
        if (state.value.replying) {
            mutable.update { it.copy(replying = false) }
            save()
        }
    }

    private fun silence() {
        spoken.stop()
        silent.stop()
        generation++ // only now: until stop() returns, a running callback still belongs to the old speech
        stage.stopSpeaking()
    }

    /** Plays the rest of this reply without sound. */
    private fun goSilent() {
        if (output === silent) return
        silence()
        output = silent
        showAll()
        pending.forEach(silent::enqueue)
    }

    /** Shows what she has written without waiting for her voice any longer. */
    private fun showAll() {
        revealed = true
        showLast { withoutTags(it.message!!.text) }
    }

    private fun showLast(text: (ChatLine) -> String) = mutable.update {
        val last = it.lines.lastOrNull()?.takeIf { line -> line.role == Role.ASSISTANT && line.message != null } ?: return@update it
        it.copy(lines = it.lines.dropLast(1) + last.copy(text = text(last)))
    }

    private fun perform(segment: Segment, durationMs: Long, envelope: FloatArray, stepMs: Int) {
        // The state first: a change of state drops the expression.
        // After a touch this is safe too: the stage lays its reaction over the expression, which shows as that fades.
        show(CompanionState.SPEAKING)
        if (segment.text.isNotEmpty()) publish(null, if (hushed) "" else segment.text)
        holding?.cancel()
        if (!revealed) showLast { join(it.text, segment.text) }
        segment.mood?.let { stage.setExpression(it.name.lowercase()) }
        segment.gestures.forEach { stage.gesture(it.name.lowercase()) }
        if (durationMs > 0) stage.speak(segment.words, durationMs, envelope, stepMs)
    }

    private fun finishIfDone() {
        if (streaming || pending.isNotEmpty() || !state.value.replying) return
        mutable.update { it.copy(replying = false) }
        settle(LINGER_MS) // her last expression stays for a moment
    }

    private fun fail(message: String) {
        interrupt()
        mutable.update { it.copy(lines = it.lines + ChatLine(Role.ASSISTANT, message, null)) }
        show(CompanionState.OOPS)
        settle(OOPS_MS)
    }

    private fun settle(afterMs: Long) {
        settling = scope.launch {
            delay(afterMs)
            show(if (drafting) CompanionState.LISTENING else CompanionState.IDLE)
        }
    }

    private fun show(state: CompanionState) {
        if (state != CompanionState.SPEAKING) mutable.update { it.copy(touchLine = null) }
        stage.setState(state.name.lowercase())
        publish(state, null)
    }

    private fun save() = history.save(characterId, state.value.lines.mapNotNull { it.message })

    companion object {
        const val LINGER_MS = 1500L
        const val OOPS_MS = 2500L
        const val HOLD_MS = 10_000L

        /** Joins consecutive messages of one side, left by a failed or stopped reply: some models refuse those. */
        internal fun forModel(lines: List<ChatLine>): List<ChatMessage> {
            val messages = mutableListOf<ChatMessage>()
            for (next in lines.mapNotNull { it.message }.filterNot { it.noted }) {
                val last = messages.lastOrNull()
                if (last?.role == next.role) messages[messages.lastIndex] = last.copy(text = "${last.text}\n${next.text}") else messages += next
            }
            return PromptBuilder.historyWindow(messages)
        }

        internal fun withoutTags(text: String) =
            ReplyParser().run { feed(text) + finish() }.fold("") { all, segment -> join(all, segment.text) }

        /** The parser trims its sentences; Chinese needs no space between them. */
        private fun join(a: String, b: String) =
            if (a.isEmpty() || b.isEmpty() || a.last() >= CJK || b.first() >= CJK) a + b else "$a $b"

        private const val CJK = '\u2E80'
    }
}

/** Performs segments with a moving mouth but no sound, at about the pace of speech. */
internal class SilentVoice(private val scope: CoroutineScope, private val listener: SpeechQueue.Listener) : VoiceOutput {
    private val waiting = ArrayDeque<Segment>()
    private var job: Job? = null

    override fun enqueue(segment: Segment) {
        waiting += segment
        if (job?.isActive == true) return
        job = scope.launch {
            while (true) {
                val next = waiting.removeFirstOrNull() ?: break
                val ms = next.text.sumOf { if (it >= '\u2E80') 200L else 60L }
                listener.onStart(next, ms, FloatArray((ms / STEP_MS).toInt()) { 0.5f * abs(sin(it * 0.6f)) }, STEP_MS)
                delay(ms)
                listener.onEnd(next)
            }
            listener.onIdle()
        }
    }

    override fun stop() {
        job?.cancel()
        waiting.clear()
    }

    private companion object {
        const val STEP_MS = 50
    }
}
