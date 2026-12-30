package dev.aichan.companion.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.aichan.companion.core.state.CompanionBus
import dev.aichan.companion.core.state.CompanionState
import dev.aichan.companion.pet.PetController
import dev.aichan.companion.pet.PoseMap
import dev.aichan.companion.pet.PoseStore
import java.time.LocalTime

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PetDebugScreen(navigate: (Screen) -> Unit) {
    val context = LocalContext.current
    val snapshot by CompanionBus.snapshot.collectAsStateWithLifecycle()
    var line by remember { mutableStateOf("Hello! 你好！") }
    var enabled by remember { mutableStateOf(PetController.isEnabled(context)) }
    val pixels = with(LocalDensity.current) { 96.dp.roundToPx() }

    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("${snapshot.characterId}: ${snapshot.state}")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CompanionState.entries.forEach {
                Button(onClick = { CompanionBus.update(state = it) }) { Text(it.name) }
            }
        }
        OutlinedTextField(line, { line = it }, label = { Text("Last line") })
        Button(onClick = { CompanionBus.update(lastLine = line) }) { Text("Set last line") }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { context.startActivity(PetController.permissionIntent(context)) }) {
                Text("Overlay permission")
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(enabled, {
                enabled = it
                PetController.setEnabled(context, it)
            })
            Text("Show pet when the app is in the background")
        }
        val poses = remember(snapshot.characterId) { PoseStore.poses(context, snapshot.characterId) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CompanionState.entries.forEach { state ->
                val pose = PoseMap.pick(state, LocalTime.now().hour, 0, null, poses)
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    PoseStore.load(context, snapshot.characterId, pose, pixels, pixels)?.let {
                        Image(it.asImageBitmap(), contentDescription = null, Modifier.size(96.dp))
                    }
                    Text("${state.name}\n$pose")
                }
            }
        }
    }
}
