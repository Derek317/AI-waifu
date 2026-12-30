package dev.aichan.companion.core.state

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class CompanionState {
    IDLE, LISTENING, THINKING, SPEAKING, HAPPY, OOPS, SLEEPING;

    /** Whether a reply is running. */
    val replying get() = this == THINKING || this == SPEAKING
}

data class Snapshot(val characterId: String, val state: CompanionState, val lastLine: String)

/** What she is doing now, for the chat, the overlay and the widget. Survives process death. */
object CompanionBus {
    private val mutable = MutableStateFlow(Snapshot("deepseek", CompanionState.IDLE, ""))
    val snapshot: StateFlow<Snapshot> = mutable.asStateFlow()

    private var prefs: SharedPreferences? = null

    /** Called once by CompanionApp, before any activity, service or receiver runs. */
    @Synchronized
    fun init(context: Context) {
        val saved = context.getSharedPreferences("companion_state", Context.MODE_PRIVATE)
        prefs = saved
        val state = CompanionState.entries.find { it.name == saved.getString("state", null) }
        mutable.value = Snapshot(
            characterId = saved.getString("characterId", null) ?: mutable.value.characterId,
            state = afterRestart(state),
            lastLine = saved.getString("lastLine", null).orEmpty(),
        )
    }

    /** Leave a value out to keep it as it is. */
    @Synchronized
    fun update(characterId: String? = null, state: CompanionState? = null, lastLine: String? = null) {
        val old = mutable.value
        val new = Snapshot(characterId ?: old.characterId, state ?: old.state, lastLine ?: old.lastLine)
        if (new == old) return
        mutable.value = new
        prefs?.edit {
            putString("characterId", new.characterId)
            putString("state", new.state.name)
            putString("lastLine", new.lastLine)
        }
    }

    /** Only sleep outlives the process; whatever else she was doing died with it. */
    internal fun afterRestart(state: CompanionState?) =
        if (state == CompanionState.SLEEPING) CompanionState.SLEEPING else CompanionState.IDLE
}
