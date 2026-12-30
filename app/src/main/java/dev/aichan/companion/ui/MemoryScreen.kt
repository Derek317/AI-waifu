package dev.aichan.companion.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.aichan.companion.R
import dev.aichan.companion.chat.MemoryNote
import dev.aichan.companion.core.state.CompanionBus
import dev.aichan.companion.stage.CharacterStore
import kotlin.math.ceil

/** What she remembers about the user, to read and correct. Her character is not here and cannot be changed. */
@Composable
fun MemoryScreen() {
    val conversation = chatViewModel().conversation
    val chat by conversation.state.collectAsStateWithLifecycle()
    val snapshot by CompanionBus.snapshot.collectAsStateWithLifecycle()
    val id = snapshot.characterId
    val locale = LocalConfiguration.current.locales[0]
    val name = CharacterStore.get(LocalContext.current).catalog.find { it.id == id }?.text(locale)?.name ?: id

    // Only the fields the user has changed: she may add to the others while this screen is open.
    var typed by rememberSaveable(id) { mutableStateOf(mapOf<Int, String>()) }
    var saved by rememberSaveable(id) { mutableStateOf(false) }
    val kept = MemoryNote.fields(chat.note)
    val texts = kept.mapIndexed { i, text -> typed[i] ?: text }
    val note = MemoryNote.edited(texts)
    val fullness = MemoryNote.fullness(note)
    val forbidden = typed.filter { MemoryNote.forbidden(id, it.value) }.keys

    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(stringResource(R.string.memory_about, name))
        if (chat.ready && chat.note.isEmpty()) Text(stringResource(R.string.memory_empty))
        stringArrayResource(R.array.memory_fields).forEachIndexed { i, label ->
            OutlinedTextField(
                texts[i],
                onValueChange = {
                    typed = if (it == kept[i]) typed - i else typed + (i to it)
                    saved = false
                },
                Modifier.fillMaxWidth(),
                enabled = chat.ready,
                label = { Text(label) },
                isError = i in forbidden,
                supportingText = if (i in forbidden) ({ Text(stringResource(R.string.memory_forbidden)) }) else null,
            )
        }
        Text(stringResource(R.string.memory_full, ceil(fullness * 100).toInt()))
        if (fullness > 1) {
            Text(stringResource(R.string.memory_too_full), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = MaterialTheme.colorScheme.error)
        } else {
            Text(stringResource(R.string.memory_drops), style = MaterialTheme.typography.bodySmall)
        }
        Button(enabled = chat.ready && typed.isNotEmpty() && forbidden.isEmpty() && fullness <= 1, onClick = {
            conversation.editNote(note)
            typed = emptyMap()
            saved = true
        }) { Text(stringResource(R.string.memory_save)) }
        if (saved) Text(stringResource(R.string.memory_saved), Modifier.semantics { liveRegion = LiveRegionMode.Polite })
    }
}
