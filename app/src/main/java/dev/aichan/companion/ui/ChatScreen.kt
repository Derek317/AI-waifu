package dev.aichan.companion.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.graphics.toColorInt
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.aichan.companion.R
import dev.aichan.companion.chat.ChatGptAccount
import dev.aichan.companion.chat.ChatLine
import dev.aichan.companion.chat.ChatProviders
import dev.aichan.companion.chat.ModelStore
import dev.aichan.companion.chat.ProviderKind
import dev.aichan.companion.core.chat.Role
import dev.aichan.companion.core.state.CompanionBus
import dev.aichan.companion.stage.CharacterStore
import dev.aichan.companion.stage.StageView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(navigate: (Screen) -> Unit) {
    val context = LocalContext.current
    val model = chatViewModel()
    val state by model.conversation.state.collectAsStateWithLifecycle()
    val snapshot by CompanionBus.snapshot.collectAsStateWithLifecycle()
    val character = remember(snapshot.characterId) {
        CharacterStore.get(context).catalog.let { all -> all.find { it.id == snapshot.characterId } ?: all.first() }
    }
    val name = character.text(LocalConfiguration.current.locales[0]).name

    val models = remember { ModelStore.get(context) }
    val choice by models.choice.collectAsStateWithLifecycle()
    val complete by models.complete.collectAsStateWithLifecycle()
    // Null until known. Asked again whenever this screen comes back, since a key may have been added.
    val chatGpt by remember { ChatProviders.chatGpt(context) }.state.collectAsStateWithLifecycle()
    val usable by produceState<Boolean?>(null, choice, complete, chatGpt.signedIn, chatGpt.planAllowed) {
        value = withContext(Dispatchers.IO) { ChatProviders.isUsable(context, choice) }
    }

    val backdrop = lerp(MaterialTheme.colorScheme.surface, Color(character.accent.toColorInt()), 0.25f)
    Column(Modifier.fillMaxSize().navigationBarsPadding().imePadding()) {
        TopAppBar(
            title = { Text(name) },
            actions = {
                IconButton(onClick = { model.setMuted(!state.muted) }) {
                    Icon(
                        painterResource(if (state.muted) R.drawable.ic_sound_off else R.drawable.ic_sound_on),
                        stringResource(if (state.muted) R.string.chat_unmute else R.string.chat_mute),
                    )
                }
                Menu(navigate)
            },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = backdrop),
        )
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
            StageView(model.stage, Modifier.fillMaxSize(), background = backdrop)
            // Over the stage, so she is not resized; not a Surface, which would keep touches from her.
            state.touchLine?.let {
                Text(
                    it,
                    Modifier
                        .padding(12.dp)
                        .widthIn(max = 320.dp)
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(16.dp))
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
        Messages(state.lines.filter { it.text.isNotEmpty() }, name, Modifier.weight(1f).fillMaxWidth())
        state.voiceError?.let {
            Text(
                stringResource(R.string.chat_voice_problem, it),
                Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        if (usable == true && choice.provider == ProviderKind.CHATGPT) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.chatgpt_using), style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = { openInBrowser(context, ChatGptAccount.USAGE_URL) }) { Text(stringResource(R.string.chatgpt_usage)) }
            }
        }
        when (usable) {
            true -> Input(
                enabled = state.ready,
                replying = state.replying,
                onTyping = model.conversation::typing,
                onSend = model.conversation::send,
                onStop = model.conversation::stop,
            )
            false -> Setup { navigate(Screen.MODELS) }
            null -> Unit
        }
    }

    FirstRunNotice(model)
}

@Composable
private fun Messages(lines: List<ChatLine>, name: String, modifier: Modifier) {
    if (lines.isEmpty()) {
        Box(modifier, contentAlignment = Alignment.Center) {
            Text(stringResource(R.string.chat_empty, name), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }
    // Upside down, so the list stays at the newest words while they grow.
    val list = rememberLazyListState()
    LaunchedEffect(lines.size) { list.scrollToItem(0) }
    LazyColumn(
        modifier.padding(horizontal = 12.dp),
        state = list,
        reverseLayout = true,
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.Bottom),
    ) {
        items(lines.asReversed()) { Bubble(it) }
    }
}

@Composable
private fun Bubble(line: ChatLine) {
    val mine = line.role == Role.USER
    val colors = MaterialTheme.colorScheme
    Box(Modifier.fillMaxWidth(), contentAlignment = if (mine) Alignment.CenterEnd else Alignment.CenterStart) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = when {
                line.message == null -> colors.errorContainer
                mine -> colors.primaryContainer
                else -> colors.surfaceContainerHigh
            },
            modifier = Modifier.widthIn(max = 320.dp),
        ) {
            SelectionContainer { Text(line.text, Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) }
        }
    }
}

@Composable
private fun Input(
    enabled: Boolean,
    replying: Boolean,
    onTyping: (Boolean) -> Unit,
    onSend: (String) -> Boolean,
    onStop: () -> Unit,
) {
    var text by rememberSaveable { mutableStateOf("") }
    // A draft left behind must not keep her listening for ever, on the widget and as the pet.
    LifecycleStartEffect(Unit) {
        if (text.isNotBlank()) onTyping(true)
        onStopOrDispose { onTyping(false) }
    }
    Row(
        Modifier.fillMaxWidth().padding(8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OutlinedTextField(
            text,
            onValueChange = {
                if (it.isBlank() != text.isBlank()) onTyping(it.isNotBlank())
                text = it
            },
            Modifier.weight(1f),
            placeholder = { Text(stringResource(R.string.chat_input)) },
            maxLines = 4,
        )
        // While she replies, writing a new message turns the button back into Send, which interrupts her.
        if (replying && text.isBlank()) {
            FilledIconButton(onClick = onStop) { Icon(painterResource(R.drawable.ic_stop), stringResource(R.string.chat_stop)) }
        } else {
            FilledIconButton(
                enabled = enabled && text.isNotBlank(),
                onClick = { if (onSend(text)) text = "" },
                // Still plain to see while there is nothing to send.
                colors = IconButtonDefaults.filledIconButtonColors(
                    disabledContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                    disabledContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                ),
            ) {
                Icon(painterResource(R.drawable.ic_send), stringResource(R.string.chat_send))
            }
        }
    }
}

@Composable
private fun Setup(onChoose: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(stringResource(R.string.chat_setup_title), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.chat_setup_text), textAlign = TextAlign.Center)
        Button(onClick = onChoose) { Text(stringResource(R.string.chat_setup_button)) }
    }
}

@Composable
private fun FirstRunNotice(model: ChatViewModel) {
    var seen by remember { mutableStateOf(model.settings.noticeSeen) }
    if (seen) return
    AlertDialog(
        onDismissRequest = {}, // only the button counts as having read it
        title = { Text(stringResource(R.string.notice_title)) },
        text = { Text(stringResource(R.string.notice_text), Modifier.verticalScroll(rememberScrollState())) },
        confirmButton = {
            TextButton(onClick = {
                model.settings.noticeSeen = true
                seen = true
            }) { Text(stringResource(R.string.notice_ok)) }
        },
    )
}
