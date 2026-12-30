package dev.aichan.companion

import dev.aichan.companion.core.state.CompanionBus
import dev.aichan.companion.core.state.CompanionState
import dev.aichan.companion.core.state.CompanionState.IDLE
import dev.aichan.companion.core.state.CompanionState.SLEEPING
import dev.aichan.companion.core.state.CompanionState.SPEAKING
import dev.aichan.companion.core.state.CompanionState.THINKING
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class QuietTest {
    @Test
    fun `models are released only after a reply has been over for a while`() = runTest {
        val state = MutableStateFlow(THINKING)
        val waiting = launch { awaitQuiet(state, 1000) }
        advanceTimeBy(60_000)
        state.value = SPEAKING
        advanceTimeBy(60_000)
        state.value = IDLE
        advanceTimeBy(900)
        state.value = SPEAKING // the next sentence after a pause
        advanceTimeBy(60_000)
        assertFalse(waiting.isCompleted)
        state.value = IDLE
        advanceTimeBy(1001)
        runCurrent()
        assertTrue(waiting.isCompleted)
    }

    @Test
    fun `whatever she was doing when the process died is over, except sleep`() {
        for (state in CompanionState.entries) {
            assertEquals(if (state == SLEEPING) SLEEPING else IDLE, CompanionBus.afterRestart(state))
        }
    }
}
