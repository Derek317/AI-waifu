package dev.aichan.companion.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.toColorInt
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.withResumed
import dev.aichan.companion.R
import dev.aichan.companion.chat.ChatGptAccount
import dev.aichan.companion.chat.ChatLine
import dev.aichan.companion.chat.ChatProviders
import dev.aichan.companion.chat.ModelStore
import dev.aichan.companion.chat.ProviderKind
import dev.aichan.companion.core.chat.Role
import dev.aichan.companion.core.state.CompanionBus
import dev.aichan.companion.pet.label
import dev.aichan.companion.stage.CharacterStore
import dev.aichan.companion.stage.StageView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val SHEET_CORNER = 28.dp

/** With [calling] she comes from the home page: the conversation is simply there, and only her stage slides in. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChatScreen(navigate: (Screen) -> Unit, calling: Calling?) {
    val context = LocalContext.current
    val model = chatViewModel()
    val state by model.conversation.state.collectAsStateWithLifecycle()
    val snapshot by CompanionBus.snapshot.collectAsStateWithLifecycle()
    val character = remember(snapshot.characterId) {
        CharacterStore.get(context).catalog.let { all -> all.find { it.id == snapshot.characterId } ?: all.first() }
    }
    val name = character.text(LocalConfiguration.current.locales[0]).name
    // What stands in the box on the home page stands in it here, from the first moment.
    var draft by rememberSaveable { mutableStateOf(model.firstWords?.text.orEmpty()) }

    val models = remember { ModelStore.get(context) }
    val choice by models.choice.collectAsStateWithLifecycle()
    val complete by models.complete.collectAsStateWithLifecycle()
    // Null until known. Asked again whenever this screen comes back, since a key may have been added.
    val chatGpt by remember { ChatProviders.chatGpt(context) }.state.collectAsStateWithLifecycle()
    val usable by produceState<Boolean?>(null, choice, complete, chatGpt.signedIn, chatGpt.planAllowed) {
        value = withContext(Dispatchers.IO) { ChatProviders.isUsable(context, choice) }
    }

    // The message from the home page. Without a usable model it stays a draft: the next choice may be a cloud service,
    // and what was written before that choice must not go there by itself.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(model.firstWords, usable, state.characterId, state.ready) {
        val first = model.firstWords ?: return@LaunchedEffect
        val able = usable ?: return@LaunchedEffect
        if (state.characterId != first.characterId || !state.ready) return@LaunchedEffect
        // Resumed only when she has arrived: until then Back still takes the message home, unsent.
        lifecycle.withResumed {
            model.firstWords = null
            if (first.send && able && model.conversation.send(draft)) draft = ""
        }
    }

    val backdrop = lerp(MaterialTheme.colorScheme.surface, Color(character.accent.toColorInt()), 0.25f)
    val sheet = MaterialTheme.colorScheme.surface
    LaunchedEffect(calling) { calling?.clock?.animateTo(CALL_MS.toFloat(), tween(CALL_MS, easing = LinearEasing)) }
    fun ms() = calling?.clock?.value ?: CALL_MS.toFloat() // read only while drawing
    var stageBottom by remember { mutableFloatStateOf(0f) } // without the part behind the sheet's round corners
    fun GraphicsLayerScope.slideIn() {
        translationY = -(stageBottom + SHEET_CORNER.toPx()) * (1 - callFrame(ms()).slide)
    }

    // Takes the touches that nothing in it wants, or they would reach the home page behind.
    Box(Modifier.fillMaxSize().pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } }) {
        Column(
            Modifier.fillMaxSize()
                .drawBehind {
                    drawRect(sheet, alpha = callFrame(ms()).dim)
                    if (ms() < CALL_MS) callingSky(ms(), stageBottom + SHEET_CORNER.toPx())
                }
                .navigationBarsPadding().imePadding(),
        ) {
            TopAppBar(
                modifier = Modifier.graphicsLayer { slideIn() },
                title = {
                    Column {
                        Text(name, style = MaterialTheme.typography.titleMedium)
                        Text(
                            stringResource(snapshot.state.label),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = { navigate(Screen.HOME) }) { Icon(painterResource(R.drawable.ic_back), stringResource(R.string.chat_home)) }
                },
                actions = {
                    IconButton(onClick = { model.setMuted(!state.muted) }) {
                        Icon(
                            painterResource(if (state.muted) R.drawable.ic_sound_off else R.drawable.ic_sound_on),
                            stringResource(if (state.muted) R.string.chat_unmute else R.string.chat_mute),
                        )
                    }
                    IconButton(onClick = { navigate(Screen.SETTINGS) }) {
                        Icon(painterResource(R.drawable.ic_settings), stringResource(R.string.screen_settings))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = backdrop),
            )
            Box(
                Modifier.weight(1.1f).fillMaxWidth()
                    .onGloballyPositioned { stageBottom = it.positionInRoot().y + it.size.height }
                    .graphicsLayer { slideIn() }
                    // The sheet's round corners lie on her colour.
                    .drawBehind { drawRect(backdrop, size = Size(size.width, size.height + SHEET_CORNER.toPx())) },
                contentAlignment = Alignment.BottomCenter,
            ) {
                StageView(
                    model.stage,
                    // Down behind the sheet's round corners, so no gap shows under her while she slides in.
                    Modifier.fillMaxSize().layout { measurable, size ->
                        val behind = SHEET_CORNER.roundToPx()
                        val stage = measurable.measure(size.copy(minHeight = size.minHeight + behind, maxHeight = size.maxHeight + behind))
                        layout(size.maxWidth, size.maxHeight) { stage.place(0, 0) }
                    },
                    background = backdrop,
                )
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
            Messages(
                state.lines.filter { it.text.isNotEmpty() },
                name,
                Modifier.weight(1f).fillMaxWidth()
                    .graphicsLayer { alpha = callFrame(ms()).dim }
                    .background(sheet, RoundedCornerShape(topStart = SHEET_CORNER, topEnd = SHEET_CORNER))
                    .padding(top = 12.dp),
            )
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
                    text = draft,
                    onText = { draft = it },
                    placeholder = stringResource(R.string.home_input, name),
                    enabled = state.ready || calling != null, // no blink while her history loads; send() waits for it anyway
                    replying = state.replying,
                    onTyping = model.conversation::typing,
                    onSend = { if (model.conversation.send(draft)) draft = "" },
                    onStop = model.conversation::stop,
                )
                false -> Setup { navigate(Screen.MODELS) }
                null -> Unit
            }
        }
        calling?.let { CallingScene(it) }
    }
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
    val round = 20.dp
    val tail = 6.dp
    val colors = MaterialTheme.colorScheme
    Box(Modifier.fillMaxWidth(), contentAlignment = if (mine) Alignment.CenterEnd else Alignment.CenterStart) {
        Surface(
            shape = RoundedCornerShape(round, round, bottomEnd = if (mine) tail else round, bottomStart = if (mine) round else tail),
            color = when {
                line.message == null -> colors.errorContainer
                mine -> Brand
                else -> colors.surfaceContainerHigh
            },
            modifier = Modifier.widthIn(max = 320.dp),
        ) {
            SelectionContainer { Text(line.text, color = if (mine) Color.White else Color.Unspecified, modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) }
        }
    }
}

@Composable
internal fun Input(
    text: String,
    onText: (String) -> Unit,
    placeholder: String,
    enabled: Boolean,
    onSend: () -> Unit,
    replying: Boolean = false,
    onTyping: (Boolean) -> Unit = {},
    onStop: () -> Unit = {},
) {
    // A draft left behind must not keep her listening for ever, on the widget and as the pet.
    LifecycleStartEffect(Unit) {
        if (text.isNotBlank()) onTyping(true)
        onStopOrDispose { onTyping(false) }
    }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextField(
            text,
            onValueChange = {
                if (it.isBlank() != text.isBlank()) onTyping(it.isNotBlank())
                onText(it)
            },
            Modifier.weight(1f),
            placeholder = { Text(placeholder, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            maxLines = 4,
            shape = RoundedCornerShape(28.dp),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
            ),
        )
        // While she replies, writing a new message turns the button back into Send, which interrupts her.
        if (replying && text.isBlank()) {
            FilledIconButton(onClick = onStop, Modifier.size(48.dp), colors = IconButtonDefaults.filledIconButtonColors(Brand, Color.White)) { Icon(painterResource(R.drawable.ic_stop), stringResource(R.string.chat_stop)) }
        } else {
            FilledIconButton(
                modifier = Modifier.size(48.dp),
                enabled = enabled && text.isNotBlank(),
                onClick = onSend,
                // Still plain to see while there is nothing to send.
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = Brand,
                    contentColor = Color.White,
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
        BrandButton(onClick = onChoose) { Text(stringResource(R.string.chat_setup_button)) }
    }
}

@Composable
internal fun FirstRunNotice() {
    val model = chatViewModel()
    var seen by remember { mutableStateOf(model.settings.noticeSeen) }
    if (seen) return
    AlertDialog(
        onDismissRequest = {}, // only the button counts as having read it
        title = { Text(stringResource(R.string.notice_title)) },
        text = { Text(stringResource(R.string.notice_text), Modifier.verticalScroll(rememberScrollState())) },
        confirmButton = {
            BrandButton(onClick = {
                model.settings.noticeSeen = true
                seen = true
            }) { Text(stringResource(R.string.notice_ok)) }
        },
    )
}
