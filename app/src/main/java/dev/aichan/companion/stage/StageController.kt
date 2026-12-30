package dev.aichan.companion.stage

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive

/**
 * Drives `window.stage` of the page shown by [StageView]. Safe to call from any thread.
 * While no page is ready only the latest call of each kind is kept; a new page gets the
 * character, state and expression again.
 */
class StageController(private val clock: () -> Long = { System.nanoTime() / 1_000_000 }) {
    private var page: ((String) -> Unit)? = null
    private var ready = false
    private val kept = mutableMapOf<String, String>() // load, setState, setExpression: what a new page needs
    private val waiting = linkedMapOf<String, Pair<String, Long>>() // method -> script, expiry

    private val touches = MutableSharedFlow<StageEvent>(extraBufferCapacity = 8, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** Every reaction to a touch, as it starts. A late collector does not get old ones. */
    val events: SharedFlow<StageEvent> = touches.asSharedFlow()

    fun load(baseUrl: String) = call("load", JsonPrimitive(baseUrl))

    fun setExpression(id: String) = call("setExpression", JsonPrimitive(id))

    fun gesture(name: String) = call("gesture", JsonPrimitive(name))

    fun setState(name: String) = call("setState", JsonPrimitive(name))

    /** [envelope] is loudness 0..1, one value per [stepMs]. */
    fun speak(text: String, durationMs: Long, envelope: FloatArray, stepMs: Int) = call(
        "speak",
        JsonPrimitive(text),
        JsonPrimitive(durationMs),
        JsonArray(envelope.map { JsonPrimitive(if (it.isFinite()) it else 0f) }),
        JsonPrimitive(stepMs),
        lifeMs = durationMs,
    )

    fun stopSpeaking() = call("stopSpeaking")

    /** Reacts as if she had been touched there, which also sends an event. */
    fun touch(region: StageRegion, touch: StageTouch = StageTouch.TAP) =
        call("touch", JsonPrimitive(region.name.lowercase()), JsonPrimitive(touch.name.lowercase()))

    /** For debugging: idle glances, sway and small actions on or off. */
    fun setIdleLife(on: Boolean) = call("setIdleLife", JsonPrimitive(on))

    /** A message of the page. Not trusted: anything malformed is dropped. */
    internal fun onMessage(message: String?) {
        StageEvent.parse(message)?.let(touches::tryEmit)
    }

    /** [run] evaluates a script in a page that is still loading. */
    @Synchronized
    internal fun attach(run: (String) -> Unit) {
        page = run
        ready = false
    }

    /** Ignored when another view has attached since: Compose may release the old view after making the new one. */
    @Synchronized
    internal fun detach(run: Any?) {
        if (run !== page) return
        page = null
        ready = false
    }

    @Synchronized
    internal fun onReady() {
        val run = page ?: return
        if (ready) return
        ready = true
        val now = clock()
        val scripts = LinkedHashSet<String>()
        listOf("load", "setState", "setExpression").forEach { method -> kept[method]?.let(scripts::add) }
        waiting.values.forEach { (script, expiry) -> if (expiry > now) scripts.add(script) }
        waiting.clear()
        scripts.forEach(run)
    }

    @Synchronized
    private fun call(method: String, vararg args: JsonElement, lifeMs: Long? = null) {
        // JsonElement.toString() is escaped JSON, which is also a JavaScript literal.
        val script = "window.stage.$method(${args.joinToString(",")})"
        val lasting = method in setOf("load", "setState", "setExpression")
        if (method == "setState" && kept[method] != script) kept.remove("setExpression")
        if (lasting) kept[method] = script
        val run = page
        if (ready && run != null) return run(script)
        if (lasting) return // replayed from kept, in an order where the state cannot undo a newer expression
        if (method == "stopSpeaking") waiting.remove("speak")
        waiting.remove(method)
        waiting[method] = script to (lifeMs?.let { clock() + it } ?: Long.MAX_VALUE)
    }
}
