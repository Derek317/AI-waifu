package dev.aichan.companion.ui

import android.animation.ValueAnimator
import android.content.Context
import android.text.format.Formatter
import android.view.accessibility.AccessibilityManager
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.InfiniteRepeatableSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.zIndex
import androidx.core.graphics.toColorInt
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.aichan.companion.R
import dev.aichan.companion.core.state.CompanionBus
import dev.aichan.companion.pet.PoseStore
import dev.aichan.companion.stage.CharacterEntry
import dev.aichan.companion.stage.CharacterStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

private const val REST_MS = 10_000L // after a touch
private const val SMALL = 0.5f

/** The side of the one in the middle, in a ring of this size. */
private fun middleSize(width: Dp, height: Dp) = min(min(220.dp, width * 0.55f), height * 0.8f)

/** Her cute picture, which the app carries for every character. */
@Composable
internal fun cutePicture(id: String, maxPixels: Int): ImageBitmap? {
    val context = LocalContext.current
    val picture by produceState<ImageBitmap?>(null, id, maxPixels) {
        value = withContext(Dispatchers.IO) { PoseStore.load(context, id, "idle", maxPixels, maxPixels) }?.asImageBitmap()
    }
    return picture
}

/**
 * An empty conversation with all the characters in it. [onCall] opens the chat, which takes her over;
 * [front] is false from then until the chat is closed again.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HomeScreen(front: Boolean, navigate: (Screen) -> Unit, onCall: (Calling) -> Unit) {
    val context = LocalContext.current
    val model = chatViewModel()
    val store = remember { CharacterStore.get(context) }
    val all = store.catalog
    val locale = LocalConfiguration.current.locales[0]
    val installed by store.installed.collectAsStateWithLifecycle()
    val downloads by store.downloads.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val haptics = LocalHapticFeedback.current

    // Whose companion page this was, and who was in the middle: back from the settings the ring is where it was,
    // back from another character's chat it starts with her.
    val companion = remember { CompanionBus.snapshot.value.characterId }
    var place by rememberSaveable { mutableStateOf(companion to companion) }
    val position = remember {
        val id = if (place.first == companion) place.second else companion
        Animatable(all.indexOfFirst { it.id == id }.coerceAtLeast(0).toFloat())
    }
    val middle by remember { derivedStateOf { all[centred(position.value, all.size)] } }

    var text by rememberSaveable { mutableStateOf("") }
    var call by remember { mutableStateOf<Call>(Call.None) }
    var calling by remember { mutableStateOf<Calling?>(null) }
    var touches by remember { mutableIntStateOf(0) }
    var sending by remember { mutableStateOf(false) }
    var ringCenter by remember { mutableFloatStateOf(0f) }
    var ringHeight by remember { mutableIntStateOf(0) }

    fun ask(send: Boolean) {
        if (call is Call.Coming) return
        val entry = all[centred(position.targetValue, all.size)]
        sending = send
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        // A download that is already running needs no second look at the licence.
        val running = downloads[entry.id]?.let { it.error == null } == true
        call = call.next(CallEvent.Called(entry.id, entry.id in installed)).let { if (running) it.next(CallEvent.Accepted) else it }
    }

    LaunchedEffect(middle) {
        place = companion to middle.id
        if ((call as? Call.Awaiting)?.id != middle.id) call = call.next(CallEvent.MovedAway)
    }
    LaunchedEffect(call, installed, downloads) {
        val id = (call as? Call.Awaiting)?.id ?: return@LaunchedEffect
        call = when {
            id in installed -> call.next(CallEvent.Installed(installed))
            downloads[id].let { it == null || it.error != null } -> call.next(CallEvent.DownloadEnded)
            else -> call
        }
    }
    val coming = (call as? Call.Coming)?.id
    // Also after Back in the middle of the animation, when this page was never gone. Its lifecycle would tell too late:
    // it resumes only when the whole transition is over.
    LaunchedEffect(front) {
        if (!front) return@LaunchedEffect
        call = call.next(CallEvent.Returned)
        calling = null
        model.conversation.stop() // there is nothing here to silence her with
        model.firstWords?.let { text = it.text } // she was sent back before she could read it
        model.firstWords = null
    }

    val hover = rememberInfiniteTransition(label = "hover")
        .animateFloat(0f, 2 * PI.toFloat(), InfiniteRepeatableSpec(tween(3600, easing = LinearEasing)), label = "hover")
    val lift = with(LocalDensity.current) { 6.dp.toPx() }
    fun bob(index: Int) = sin(hover.value + index * 0.9f) * lift

    BoxWithConstraints(
        // Any touch on the page stops the ring, also one that a button takes.
        Modifier.fillMaxSize().pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false, PointerEventPass.Initial)
                touches++
            }
        },
    ) {
        val big = middleSize(maxWidth, maxHeight)
        val pixels = with(LocalDensity.current) { big.roundToPx() }
        val pictures = all.map { cutePicture(it.id, pixels) }

        val surface = MaterialTheme.colorScheme.surface
        val tint = Brush.verticalGradient(0f to lerp(surface, Brand, 0.35f), 0.75f to surface)
        Column(Modifier.fillMaxSize().background(tint).navigationBarsPadding().imePadding()) {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                title = { Text(stringResource(R.string.app_name), fontWeight = FontWeight.Bold) },
                actions = {
                    IconButton(onClick = { navigate(Screen.SETTINGS) }) {
                        Icon(painterResource(R.drawable.ic_settings), stringResource(R.string.screen_settings))
                    }
                },
            )
            Text(
                stringResource(R.string.home_title),
                Modifier.fillMaxWidth().padding(horizontal = 24.dp),
                style = MaterialTheme.typography.headlineSmall,
                textAlign = TextAlign.Center,
            )
            Ring(
                all = all,
                pictures = pictures,
                position = position,
                middle = middle,
                drifting = call == Call.None && text.isBlank(),
                touches = touches,
                hidden = { (calling?.clock?.value ?: 0f) > 0f }, // from the moment the chat moves her
                progress = downloads[middle.id]?.takeIf { it.error == null }?.let { it.bytes.toFloat() / middle.sizeBytes },
                bob = ::bob,
                onCall = { ask(send = false) },
                modifier = Modifier.weight(1f).fillMaxWidth().onGloballyPositioned {
                    ringCenter = it.positionInRoot().y + it.size.height / 2f
                    ringHeight = it.size.height
                },
            )
            Caption(
                entry = middle,
                installed = middle.id in installed,
                bytes = downloads[middle.id]?.takeIf { it.error == null }?.bytes,
                error = downloads[middle.id]?.error,
                onCancel = { store.cancel(middle.id) },
            )
            Dots(all.size, all.indexOf(middle))
            Input(
                text = text,
                onText = { text = it },
                placeholder = stringResource(R.string.home_input, middle.text(locale).name),
                enabled = true, // it stays as it is while the chat takes over
                onSend = { ask(send = true) },
            )
        }

        if (coming != null) {
            val density = LocalDensity.current
            LaunchedEffect(coming) {
                // As she stands now: the keyboard may close, which moves the ring.
                val index = all.indexOfFirst { it.id == coming }
                val her = Calling(pictures[index], middleSize(maxWidth, with(density) { ringHeight.toDp() }), ringCenter + bob(index))
                calling = her
                focus.clearFocus()
                if (text.isNotBlank()) model.firstWords = FirstWords(coming, text, sending)
                if (coming != CompanionBus.snapshot.value.characterId) store.select(coming)
                onCall(her)
                delay(CALL_RISE_MS.toLong()) // the chat shows the same words in the same place by now
                text = ""
            }
        }
    }

    (call as? Call.Asking)?.let { asking ->
        val entry = all.first { it.id == asking.id }
        DownloadDialog(entry, entry.text(locale).name, onDismiss = { call = call.next(CallEvent.Refused) }) {
            store.download(entry)
            // The ring may have settled on a neighbour while the licence was read.
            scope.launch { position.snapTo(positionOf(all.indexOf(entry), position.value, all.size)) }
            call = call.next(CallEvent.Accepted)
        }
    }
}

@Composable
private fun Ring(
    all: List<CharacterEntry>,
    pictures: List<ImageBitmap?>,
    position: Animatable<Float, *>,
    middle: CharacterEntry,
    drifting: Boolean,
    touches: Int,
    hidden: () -> Boolean,
    progress: Float?,
    bob: (Int) -> Float,
    onCall: () -> Unit,
    modifier: Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val call by rememberUpdatedState(onCall)
    var pressed by remember { mutableStateOf(false) }
    var dragged by remember { mutableStateOf(false) }
    // A ring that moves by itself is in the way of a screen reader, and unwanted where animations are turned off.
    val still = remember {
        !ValueAnimator.areAnimatorsEnabled() ||
            (context.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager).isTouchExplorationEnabled
    }

    fun settle(at: Float) = scope.launch {
        position.animateTo(at, spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow))
    }
    LaunchedEffect(drifting, pressed, dragged, touches) {
        if (still || !drifting || pressed || dragged) return@LaunchedEffect
        if (touches > 0) delay(REST_MS)
        // Frame by frame at one speed, without an end. Snapping keeps the target where she is, for a tap in between.
        val start = withFrameNanos { it }
        var last = start
        while (true) {
            val now = withFrameNanos { it }
            position.snapTo(position.value + driftStep((now - last) / 1e6f, (now - start) / 1e6f))
            last = now
        }
    }
    // Held from the first touch on, or a neighbour could slip into the middle between the two taps.
    LaunchedEffect(touches) { if (touches > 0) settle(position.value.roundToInt().toFloat()) }
    // The first letter of a message stops the drift as well, without a touch on the page.
    LaunchedEffect(drifting) { if (!drifting) settle(position.targetValue.roundToInt().toFloat()) }

    val locale = LocalConfiguration.current.locales[0]
    val words = middle.text(locale)
    val callLabel = stringResource(R.string.home_call, words.name)
    val next = stringResource(R.string.home_next)
    val previous = stringResource(R.string.home_previous)
    val glow by animateColorAsState(Color(middle.accent.toColorInt()), tween(500), label = "glow")

    BoxWithConstraints(
        modifier.semantics(mergeDescendants = true) {
            contentDescription = "${words.name}, ${words.tagline}"
            onClick(callLabel) { call(); true }
            customActions = listOf(
                CustomAccessibilityAction(next) { settle(position.targetValue.roundToInt() + 1f); true },
                CustomAccessibilityAction(previous) { settle(position.targetValue.roundToInt() - 1f); true },
            )
        },
        contentAlignment = Alignment.Center,
    ) {
        val big = middleSize(maxWidth, maxHeight)
        val apart = with(LocalDensity.current) { (maxWidth * 0.37f).toPx() }
        val width = with(LocalDensity.current) { maxWidth.toPx() }

        Box(
            Modifier.fillMaxSize()
                .draggable(
                    rememberDraggableState { delta -> scope.launch { position.snapTo(position.value - delta / apart) } },
                    Orientation.Horizontal,
                    onDragStarted = { dragged = true },
                    onDragStopped = { velocity ->
                        val thrown = (-velocity * 0.12f / apart).coerceIn(-3f, 3f)
                        settle((position.value + thrown).roundToInt().toFloat())
                        dragged = false
                    },
                )
                .pointerInput(apart) {
                    detectTapGestures(
                        onPress = {
                            pressed = true
                            tryAwaitRelease()
                            pressed = false
                        },
                        onTap = { at -> settle(position.targetValue.roundToInt() + ((at.x - width / 2) / apart).roundToInt().toFloat()) },
                        onDoubleTap = { call() },
                    )
                },
        )

        Canvas(Modifier.size(big * 1.5f)) {
            drawCircle(Brush.radialGradient(listOf(glow.copy(alpha = 0.35f), Color.Transparent)))
        }
        if (progress != null) {
            CircularProgressIndicator(progress = { progress }, Modifier.size(big * 1.15f), strokeWidth = 5.dp)
        }
        all.forEachIndexed { index, entry ->
            Box(
                Modifier.size(big).zIndex(if (entry === middle) 1f else 0f).graphicsLayer {
                    val offset = ringOffset(index, position.value, all.size)
                    val size = SMALL + (1 - SMALL) * emphasis(offset)
                    scaleX = size
                    scaleY = size
                    translationX = offset * apart
                    translationY = bob(index)
                    alpha = if (hidden() && abs(offset) < 0.5f) 0f else (2.6f - abs(offset)).coerceIn(0f, 1f)
                },
            ) {
                // Her shadow shrinks as she rises.
                Canvas(Modifier.fillMaxSize()) {
                    val high = 1 - bob(index) / 60.dp.toPx()
                    val half = size.width * 0.3f / high
                    val center = Offset(size.width / 2, size.height + 10.dp.toPx() - bob(index))
                    drawOval(
                        Brush.radialGradient(listOf(Color.Black.copy(alpha = 0.22f), Color.Transparent), center, half),
                        Offset(center.x - half, center.y - 7.dp.toPx()),
                        Size(half * 2, 14.dp.toPx()),
                    )
                }
                pictures[index]?.let { Image(it, contentDescription = null, Modifier.fillMaxSize()) }
            }
        }
    }
}

/** Her name, and what a double tap will do. */
@Composable
private fun Caption(entry: CharacterEntry, installed: Boolean, bytes: Long?, error: String?, onCancel: () -> Unit) {
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    fun size(of: Long) = Formatter.formatShortFileSize(context, of)
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Crossfade(entry, label = "name") {
            val words = it.text(locale)
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(words.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(words.tagline, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            }
        }
        // As high as the Cancel button, so nothing moves when a download starts.
        Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                when {
                    bytes != null -> stringResource(R.string.character_progress, size(bytes), size(entry.sizeBytes))
                    error != null -> error
                    installed -> stringResource(R.string.home_hint)
                    else -> stringResource(R.string.home_hint_download, size(entry.sizeBytes))
                },
                color = if (error != null && bytes == null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.labelLarge,
                textAlign = TextAlign.Center,
            )
            if (bytes != null) TextButton(onClick = onCancel) { Text(stringResource(R.string.character_cancel)) }
        }
    }
}

/** How many there are, and which one this is. */
@Composable
private fun Dots(count: Int, current: Int) = Row(
    Modifier.fillMaxWidth().padding(bottom = 12.dp),
    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
) {
    repeat(count) {
        Box(Modifier.size(6.dp).background(if (it == current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, CircleShape))
    }
}
