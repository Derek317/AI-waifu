package dev.aichan.companion.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.aichan.companion.core.perform.Gesture
import dev.aichan.companion.core.perform.Mood
import dev.aichan.companion.core.state.CompanionState
import dev.aichan.companion.stage.CharacterPacks
import dev.aichan.companion.stage.StageController
import dev.aichan.companion.stage.StageEvent
import dev.aichan.companion.stage.StageRegion
import dev.aichan.companion.stage.StageTouch
import dev.aichan.companion.stage.StageView
import kotlin.math.abs
import kotlin.math.sin

/** Drives every StageController call, for checking the stage on a device. */
@Composable
fun StageDebugScreen(navigate: (Screen) -> Unit) {
    val context = LocalContext.current
    val stage = remember { StageController() }
    val base = remember { CharacterPacks.baseUrl(context, "deepseek") }
    val extra = remember { CharacterPacks.read(context, "deepseek")?.expressions.orEmpty().map { it.id } }
    val load = { base?.let(stage::load) ?: Unit }
    var last by remember { mutableStateOf<StageEvent?>(null) }
    var idleLife by remember { mutableStateOf(true) }
    LaunchedEffect(stage) { load() }
    LaunchedEffect(stage) { stage.events.collect { last = it } }

    Column {
        StageView(stage, Modifier.weight(1f).fillMaxWidth())
        Text(last?.run { "$touch $region: $reaction, intensity $intensity" } ?: "No touch yet")
        FlowRow(Modifier.heightIn(max = 240.dp).verticalScroll(rememberScrollState())) {
            @Composable
            fun button(label: String, onClick: () -> Unit) = TextButton(onClick = onClick) { Text(label) }

            button("load") { load() }
            (Mood.entries.map { it.name.lowercase() } + extra).distinct().forEach { id ->
                button(id) { stage.setExpression(id) }
            }
            Gesture.entries.map { it.name.lowercase() }.forEach { name -> button(name) { stage.gesture(name) } }
            CompanionState.entries.map { it.name.lowercase() }.forEach { name ->
                button("state:$name") { stage.setState(name) }
            }
            button("speak") {
                // 2 s of syllable-like pulses with a silent stretch from 800 to 1200 ms.
                val envelope = FloatArray(40) { if (it in 16..23) 0f else 0.35f + 0.65f * abs(sin(it.toFloat())) }
                stage.speak("你好，我是深度求索。Nice to meet you!", 2000, envelope, 50)
            }
            button("stopSpeaking") { stage.stopSpeaking() }
            button("idle life ${if (idleLife) "off" else "on"}") {
                idleLife = !idleLife
                stage.setIdleLife(idleLife)
            }
            StageRegion.entries.forEach { region ->
                StageTouch.entries.forEach { touch ->
                    button("${touch.name.lowercase()}:${region.name.lowercase()}") { stage.touch(region, touch) }
                }
            }
        }
    }
}
