package dev.aichan.companion

import android.app.Application
import dev.aichan.companion.chat.ChatProviders
import dev.aichan.companion.core.state.CompanionBus
import dev.aichan.companion.core.state.CompanionState
import dev.aichan.companion.pet.PetController
import dev.aichan.companion.pet.PetWidgetProvider
import dev.aichan.companion.voice.Voices
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.launch

class CompanionApp : Application() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var releasing: Job? = null

    override fun onCreate() {
        super.onCreate()
        CompanionBus.init(this)
        PetWidgetProvider.start(this)
        PetController.attach(this) { visible ->
            releasing?.cancel()
            if (!visible) releaseModels(BACKGROUND_MS)
        }
    }

    // TRIM_MEMORY_UI_HIDDEN comes on every switch to another app; the delay above is for that.
    // Since Android 14 only that one and TRIM_MEMORY_BACKGROUND are sent.
    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level == TRIM_MEMORY_RUNNING_CRITICAL || level >= TRIM_MEMORY_BACKGROUND) releaseModels(0)
    }

    /** The next message loads them again. */
    private fun releaseModels(afterMs: Long) {
        releasing?.cancel()
        releasing = scope.launch {
            awaitQuiet(CompanionBus.snapshot.map { it.state }, afterMs)
            ChatProviders.release()
            Voices.releaseModel(silence = !PetController.appVisible)
        }
    }

    private companion object {
        // Below the 10 seconds after which Android freezes a background process, timers and all.
        const val BACKGROUND_MS = 6_000L
    }
}

/** Returns once no reply has been running for [quietMs]. */
@OptIn(ExperimentalCoroutinesApi::class)
internal suspend fun awaitQuiet(states: Flow<CompanionState>, quietMs: Long) =
    states.map { it.replying }.distinctUntilChanged().transformLatest { replying ->
        if (!replying) {
            delay(quietMs)
            emit(Unit)
        }
    }.first()
