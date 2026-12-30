package dev.aichan.companion.ui

import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.aichan.companion.R
import dev.aichan.companion.core.perform.Mood
import dev.aichan.companion.core.perform.Segment
import dev.aichan.companion.core.state.CompanionBus
import dev.aichan.companion.voice.EngineId
import dev.aichan.companion.voice.ModelState
import dev.aichan.companion.voice.SpeechQueue
import dev.aichan.companion.voice.Voices
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.IOException

@Composable
fun VoiceScreen(navigate: (Screen) -> Unit) {
    val voices = Voices.get(LocalContext.current)
    var engine by remember { mutableStateOf(voices.settings.engine) }
    var character by rememberSaveable { mutableStateOf(CompanionBus.snapshot.value.characterId) }

    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Heading(R.string.voice_engine)
        Column(Modifier.selectableGroup()) {
            listOf(EngineId.CLOUD, EngineId.IRODORI, EngineId.KOKORO, EngineId.SYSTEM).forEach { option ->
                EngineRow(option, selected = option == engine) {
                    voices.selectEngine(option)
                    engine = option
                }
            }
        }

        if (engine == EngineId.KOKORO) key(engine) { DownloadedModel(voices, engine) }
        if (engine == EngineId.IRODORI) key(engine) {
            if (!voices.irodoriFits) ErrorText(stringResource(R.string.voice_irodori_too_small))
            DownloadedModel(voices, engine)
        }
        if (engine == EngineId.CLOUD) CloudAccount(voices)

        Heading(R.string.voice_character)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            voices.catalog.characters.keys.forEach { id ->
                FilterChip(selected = id == character, onClick = { character = id }, label = { Text(characterName(id)) })
            }
        }
        key(character) {
            if (engine == EngineId.CLOUD) CloudCharacter(voices, character)
            Audition(voices, engine, character)
        }
    }
}

// The character picker's own names come with their art packs, which may not be downloaded yet.
private fun characterName(id: String) = when (id) {
    "deepseek" -> "DeepSeek"
    "minimax" -> "MiniMax"
    "glm", "gpt" -> id.uppercase()
    else -> id.replaceFirstChar(Char::uppercase)
}

@Composable
private fun Heading(@StringRes text: Int) = Text(
    stringResource(text),
    Modifier.padding(top = 8.dp).semantics { heading() },
    style = MaterialTheme.typography.titleMedium,
)

@Composable
private fun ErrorText(message: String) =
    Text(message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)

@Composable
private fun EngineRow(engine: EngineId, selected: Boolean, onSelect: () -> Unit) {
    val (name, about) = when (engine) {
        EngineId.CLOUD -> R.string.voice_engine_cloud to R.string.voice_engine_cloud_about
        EngineId.IRODORI -> R.string.voice_engine_irodori to R.string.voice_engine_irodori_about
        EngineId.KOKORO -> R.string.voice_engine_kokoro to R.string.voice_engine_kokoro_about
        EngineId.SYSTEM -> R.string.voice_engine_system to R.string.voice_engine_system_about
    }
    Row(
        Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton, onClick = onSelect).padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected, onClick = null)
        Column {
            Text(stringResource(name))
            Text(stringResource(about), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun DownloadedModel(voices: Voices, engine: EngineId) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val irodori = engine == EngineId.IRODORI
    val states = if (irodori) voices.irodoriStore.state else voices.model.state
    val state by states.collectAsStateWithLifecycle()
    var error by remember { mutableStateOf<String?>(null) }
    fun size(bytes: Long) = Formatter.formatShortFileSize(context, bytes)
    // Out here, not under Failed, where every new failure would start the next try at once.
    LifecycleResumeEffect(voices) {
        if ((states.value as? ModelState.Failed)?.resumable == true) voices.downloadModel(engine)
        onPauseOrDispose {}
    }

    Heading(R.string.voice_model)
    when (val now = state) {
        ModelState.Missing, is ModelState.Failed -> {
            Text(
                if (irodori) stringResource(R.string.voice_irodori_missing, size(voices.irodoriStore.sizeBytes))
                else stringResource(R.string.voice_model_missing, size(voices.model.model.sizeBytes)),
            )
            if (now is ModelState.Failed) {
                ErrorText(now.message)
            }
            Button(onClick = { voices.downloadModel(engine) }) { Text(stringResource(R.string.voice_download)) }
        }
        is ModelState.Downloading -> {
            KeepScreenOn()
            Text(stringResource(R.string.voice_model_downloading, size(now.bytes), size(now.totalBytes)))
            LinearProgressIndicator(progress = { now.bytes.toFloat() / now.totalBytes }, Modifier.fillMaxWidth())
            TextButton(onClick = { voices.cancelDownload(engine) }) { Text(stringResource(R.string.voice_cancel)) }
        }
        ModelState.Unpacking -> {
            Text(stringResource(R.string.voice_model_unpacking))
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        ModelState.Ready -> {
            Text(stringResource(R.string.voice_model_ready))
            TextButton(onClick = {
                scope.launch {
                    error = try {
                        voices.deleteModel(engine)
                        null
                    } catch (e: IOException) {
                        e.message
                    }
                }
            }) { Text(stringResource(R.string.voice_delete)) }
        }
    }
    error?.let { ErrorText(it) }
}

@Composable
private fun CloudAccount(voices: Voices) {
    val settings = voices.settings
    var typed by remember { mutableStateOf("") } // never saved with the screen's state
    val scope = rememberCoroutineScope()
    var saved by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(settings) { saved = withContext(Dispatchers.IO) { settings.cloudKey != null } }

    Heading(R.string.voice_cloud)
    if (saved) {
        Text(stringResource(R.string.voice_key_saved))
        TextButton(onClick = {
            settings.cloudKey = null
            saved = false
        }) { Text(stringResource(R.string.voice_key_clear)) }
    } else {
        OutlinedTextField(
            typed,
            onValueChange = { typed = it },
            Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.voice_key)) },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        )
        Button(enabled = typed.isNotBlank(), onClick = {
            scope.launch {
                error = try {
                    withContext(Dispatchers.IO) { settings.cloudKey = typed }
                    typed = ""
                    saved = true
                    null
                } catch (e: IOException) {
                    e.message
                }
            }
        }) { Text(stringResource(R.string.voice_key_save)) }
    }
    error?.let { ErrorText(it) }

    // Saved only by the button: a half-typed address could belong to someone else, and the key is sent there.
    var savedUrl by remember { mutableStateOf(settings.cloudBaseUrl) }
    var savedModel by remember { mutableStateOf(settings.cloudModel) }
    var url by remember { mutableStateOf(savedUrl) }
    var model by remember { mutableStateOf(savedModel) }
    val urlOk = url.isBlank() || url.trim().toHttpUrlOrNull()?.isHttps == true // empty means the default
    OutlinedTextField(
        url,
        onValueChange = { url = it },
        Modifier.fillMaxWidth(),
        label = { Text(stringResource(R.string.voice_base_url)) },
        singleLine = true,
        isError = !urlOk,
        supportingText = if (urlOk) null else ({ Text(stringResource(R.string.chat_url_error)) }),
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Uri),
    )
    OutlinedTextField(
        model,
        onValueChange = { model = it },
        Modifier.fillMaxWidth(),
        label = { Text(stringResource(R.string.voice_model_name)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
    )
    Button(enabled = urlOk && (url.trim() != savedUrl || model.trim() != savedModel), onClick = {
        settings.cloudBaseUrl = url
        settings.cloudModel = model
        savedUrl = settings.cloudBaseUrl
        savedModel = settings.cloudModel
        url = savedUrl
        model = savedModel
    }) { Text(stringResource(R.string.chat_save)) }
}

@Composable
private fun CloudCharacter(voices: Voices, character: String) {
    val settings = voices.settings
    val scope = rememberCoroutineScope()
    var voice by remember { mutableStateOf(settings.cloudVoice(character)) }
    var hasClip by remember { mutableStateOf(settings.clip(character) != null) }
    var words by remember { mutableStateOf(settings.clipText(character)) }
    var error by remember { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                error = try {
                    settings.importClip(character, uri)
                    words = ""
                    null
                } catch (e: IOException) {
                    e.message
                } catch (e: SecurityException) {
                    e.message
                }
                hasClip = settings.clip(character) != null
            }
        }
    }

    OutlinedTextField(
        voice,
        onValueChange = {
            voice = it
            settings.setCloudVoice(character, it)
        },
        Modifier.fillMaxWidth(),
        label = { Text(stringResource(R.string.voice_cloud_voice, characterName(character))) },
        supportingText = { Text(stringResource(R.string.voice_cloud_voice_help)) },
        singleLine = true,
    )
    Text(stringResource(R.string.voice_clip, characterName(character)), style = MaterialTheme.typography.titleSmall)
    Text(stringResource(R.string.voice_clip_rights), style = MaterialTheme.typography.bodySmall)
    if (character == "deepseek") {
        Text(stringResource(R.string.voice_clip_dataset), style = MaterialTheme.typography.bodySmall)
    }
    Row {
        TextButton(onClick = { picker.launch(arrayOf("audio/*", "application/ogg")) }) {
            Text(stringResource(R.string.voice_clip_import))
        }
        if (hasClip) {
            TextButton(onClick = {
                settings.deleteClip(character)
                hasClip = false
                words = ""
            }) { Text(stringResource(R.string.voice_delete)) }
        }
    }
    if (hasClip) {
        OutlinedTextField(
            words,
            onValueChange = {
                words = it
                settings.setClipText(character, it)
            },
            Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.voice_clip_text)) },
            supportingText = {
                Text(stringResource(if (words.isBlank()) R.string.voice_clip_needs_text else R.string.voice_clip_used))
            },
        )
    }
    error?.let { ErrorText(it) }
}

@Composable
private fun Audition(voices: Voices, engine: EngineId, character: String) {
    val lines = listOf(stringResource(R.string.voice_line_zh), stringResource(R.string.voice_line_en))
    val japanese = stringResource(R.string.voice_line_ja)
    var error by remember { mutableStateOf<String?>(null) }
    val queue = remember {
        voices.newQueue(
            object : SpeechQueue.Listener {
                override fun onStart(segment: Segment, durationMs: Long, envelope: FloatArray, stepMs: Int) = Unit
                override fun onEnd(segment: Segment) = Unit
                override fun onIdle() = Unit
                override fun onError(message: String) {
                    error = message
                }
            },
        ) { character }
    }
    DisposableEffect(queue) { onDispose(queue::stop) }
    val conversation = chatViewModel().conversation

    Heading(R.string.voice_audition)
    Text(stringResource(R.string.voice_audition_about), style = MaterialTheme.typography.bodySmall)

    if (engine != EngineId.IRODORI) { // its voices carry their own pace
        var speed by remember(engine) { mutableFloatStateOf(voices.baseSpeed(character, engine)) }
        val label = stringResource(R.string.voice_speed, speed)
        Text(label)
        Slider(
            speed,
            onValueChange = { speed = it },
            Modifier.semantics { contentDescription = label },
            valueRange = 0.5f..1.5f,
            onValueChangeFinished = { voices.settings.setSpeed(character, engine, speed) },
        )
        TextButton(onClick = {
            voices.settings.setSpeed(character, engine, null)
            speed = voices.baseSpeed(character, engine)
        }) { Text(stringResource(R.string.voice_speed_reset)) }
    }

    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Mood.entries.forEach { mood ->
            Button(onClick = {
                error = null
                queue.stop()
                conversation.stop() // or two voices speak at once
                (if (voices.speaksJapanese) listOf(japanese) else lines).forEach { queue.enqueue(Segment(it, mood, emptyList())) }
            }) { Text(stringResource(moodName(mood))) }
        }
        TextButton(onClick = queue::stop) { Text(stringResource(R.string.voice_stop)) }
    }
    error?.let { ErrorText(it) }
}

private fun moodName(mood: Mood) = when (mood) {
    Mood.DEFAULT -> R.string.voice_mood_default
    Mood.HAPPY -> R.string.voice_mood_happy
    Mood.FOCUSED -> R.string.voice_mood_focused
    Mood.AMUSED -> R.string.voice_mood_amused
    Mood.SLEEPY -> R.string.voice_mood_sleepy
    Mood.SHY -> R.string.voice_mood_shy
    Mood.SURPRISED -> R.string.voice_mood_surprised
    Mood.SMUG -> R.string.voice_mood_smug
    Mood.SIGNATURE -> R.string.voice_mood_signature
}
