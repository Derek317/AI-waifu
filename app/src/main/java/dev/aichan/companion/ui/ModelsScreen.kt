package dev.aichan.companion.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.aichan.companion.BuildConfig
import dev.aichan.companion.R
import dev.aichan.companion.chat.AppSettings
import dev.aichan.companion.chat.ChatChoice
import dev.aichan.companion.chat.ChatGptAccount
import dev.aichan.companion.chat.ChatGptModel
import dev.aichan.companion.chat.ChatGptProvider
import dev.aichan.companion.chat.ChatModel
import dev.aichan.companion.chat.ChatProviders
import dev.aichan.companion.chat.ClaudeProvider
import dev.aichan.companion.chat.Explained
import dev.aichan.companion.chat.ModelDownload
import dev.aichan.companion.chat.ModelStore
import dev.aichan.companion.chat.ProviderKind
import dev.aichan.companion.chat.unreachable
import dev.aichan.companion.core.secret.KeyStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.IOException

@Composable
fun ModelsScreen(navigate: (Screen) -> Unit) {
    val context = LocalContext.current
    val store = remember { ModelStore.get(context) }
    val choice by store.choice.collectAsStateWithLifecycle()

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Group {
            ProviderKind.entries.filter { it != ProviderKind.FAKE || BuildConfig.DEBUG }.forEach { kind ->
                Choice(stringResource(providerName(kind)), providerNote(kind)?.let { stringResource(it) }, choice.provider == kind) {
                    store.choose(choice.copy(provider = kind))
                }
            }
        }

        if (choice.provider in setOf(ProviderKind.DEEPSEEK, ProviderKind.CHATGPT, ProviderKind.CLAUDE)) {
            Text(stringResource(R.string.chat_cloud_safety), style = MaterialTheme.typography.bodySmall)
        }
        if (choice.provider == ProviderKind.DEEPSEEK) DeepSeekSettings(store, choice)
        if (choice.provider == ProviderKind.CHATGPT) ChatGptSettings(store, choice)
        if (choice.provider == ProviderKind.CLAUDE) ClaudeSettings(store, choice)
        OnDeviceModels(store, choice)
    }
}

@StringRes
internal fun providerName(kind: ProviderKind) = when (kind) {
    ProviderKind.ON_DEVICE -> R.string.chat_provider_on_device
    ProviderKind.DEEPSEEK -> R.string.chat_provider_deepseek
    ProviderKind.CHATGPT -> R.string.chat_provider_chatgpt
    ProviderKind.CLAUDE -> R.string.chat_provider_claude
    ProviderKind.FAKE -> R.string.chat_provider_fake
}

@StringRes
private fun providerNote(kind: ProviderKind) = when (kind) {
    ProviderKind.ON_DEVICE -> R.string.chat_provider_on_device_note
    ProviderKind.DEEPSEEK -> R.string.chat_provider_deepseek_note
    ProviderKind.CHATGPT -> R.string.chat_provider_chatgpt_note
    ProviderKind.CLAUDE -> R.string.chat_provider_claude_note
    ProviderKind.FAKE -> null
}

@Composable
private fun Choice(title: String, note: String?, selected: Boolean, onSelect: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth()
            .selectable(selected = selected, role = Role.RadioButton, onClick = onSelect)
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Column {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (note != null) Text(note, style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** For downloads of gigabytes: Android may cut the network or stop the app once the screen is off. */
@Composable
internal fun KeepScreenOn() {
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    Text(stringResource(R.string.download_keep_open), style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun OnDeviceModels(store: ModelStore, choice: ChatChoice) {
    val downloads by store.downloads.collectAsStateWithLifecycle()
    val complete by store.complete.collectAsStateWithLifecycle()
    val deleting by store.deleting.collectAsStateWithLifecycle()
    if (downloads.values.any { it.running }) KeepScreenOn()
    LifecycleResumeEffect(store) {
        store.resumeFailed()
        onPauseOrDispose {}
    }
    val onDevice = choice.provider == ProviderKind.ON_DEVICE
    // A download stays in sight whatever is selected.
    store.catalog.filter { onDevice || it.id in downloads }.forEach { model ->
        ModelCard(
            store = store,
            model = model,
            selected = onDevice && choice.modelId == model.id,
            complete = model.id in complete,
            download = downloads[model.id],
            deleting = model.id in deleting,
            onSelect = { store.choose(choice.copy(provider = ProviderKind.ON_DEVICE, modelId = model.id)) },
        )
    }
}

@Composable
private fun ModelCard(
    store: ModelStore,
    model: ChatModel,
    selected: Boolean,
    complete: Boolean,
    download: ModelDownload?,
    deleting: Boolean,
    onSelect: () -> Unit,
) {
    var confirmDelete by remember { mutableStateOf(false) }
    val size = ModelStore.gigabytes(model.sizeBytes)

    Group {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Choice(
                title = model.name,
                note = stringResource(R.string.chat_model_details, size, model.license, model.minRamGb),
                selected = selected,
                onSelect = onSelect,
            )
            if (store.isTooBig(model)) Warning(stringResource(R.string.chat_model_too_big))
            if (download != null && !complete) {
                LinearProgressIndicator(
                    progress = { download.bytes.toFloat() / model.sizeBytes },
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    if (download.running && download.bytes >= model.sizeBytes) {
                        stringResource(R.string.chat_model_checking)
                    } else {
                        stringResource(R.string.chat_model_progress, ModelStore.gigabytes(download.bytes), size)
                    },
                    style = MaterialTheme.typography.bodySmall,
                )
                download.error?.let { Warning(it) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    complete -> Unit
                    download?.running == true ->
                        BrandButton(enabled = !deleting, onClick = { store.pause(model) }) { Text(stringResource(R.string.chat_model_pause)) }
                    else -> BrandButton(enabled = !deleting, onClick = { store.download(model) }) {
                        val resume = download != null && download.bytes > 0
                        Text(stringResource(if (resume) R.string.chat_model_resume else R.string.chat_model_download))
                    }
                }
                if (complete || download != null) {
                    TextButton(enabled = !deleting, onClick = { confirmDelete = true }) { Text(stringResource(R.string.chat_model_delete)) }
                }
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.chat_model_delete_title, model.name)) },
            text = { Text(stringResource(R.string.chat_model_delete_text)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    store.delete(model)
                }) { Text(stringResource(R.string.chat_model_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.chat_cancel)) }
            },
        )
    }
}

@Composable
private fun DeepSeekSettings(store: ModelStore, choice: ChatChoice) {
    var url by remember { mutableStateOf(choice.deepSeekUrl) }
    var model by remember { mutableStateOf(choice.deepSeekModel) }
    val urlOk = url.trim().toHttpUrlOrNull()?.isHttps == true // the key is sent there

    KeySettings(
        name = ChatProviders.DEEPSEEK_KEY,
        page = "https://platform.deepseek.com/api_keys",
        pageLabel = R.string.chat_deepseek_get_key,
        label = R.string.chat_key_label,
        valid = urlOk && model.isNotBlank(),
        changed = url.trim() != choice.deepSeekUrl || model.trim() != choice.deepSeekModel,
        onSave = { store.choose(choice.copy(deepSeekUrl = url.trim(), deepSeekModel = model.trim())) },
    ) {
        OutlinedTextField(
            value = url,
            onValueChange = { url = it },
            label = { Text(stringResource(R.string.chat_url_label)) },
            singleLine = true,
            isError = !urlOk,
            supportingText = if (urlOk) null else ({ Text(stringResource(R.string.chat_url_error)) }),
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Uri),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = model,
            onValueChange = { model = it },
            label = { Text(stringResource(R.string.chat_model_label)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun ClaudeSettings(store: ModelStore, choice: ChatChoice) {
    KeySettings(
        name = ChatProviders.CLAUDE_KEY,
        page = "https://platform.claude.com/keys/api-keys",
        pageLabel = R.string.chat_claude_get_key,
        label = R.string.chat_claude_key_label,
    )
    Text(stringResource(R.string.chatgpt_models), style = MaterialTheme.typography.titleSmall)
    ClaudeProvider.MODELS.forEach { (id, name) ->
        Choice(name, null, choice.claudeModel == id) { store.choose(choice.copy(claudeModel = id)) }
    }
}

/** Shows, clears and stores the API key called [name]; [others] are fields that the same button saves. */
@Composable
private fun KeySettings(
    name: String,
    page: String,
    @StringRes pageLabel: Int,
    @StringRes label: Int,
    valid: Boolean = true,
    changed: Boolean = false,
    onSave: () -> Unit = {},
    others: @Composable () -> Unit = {},
) {
    val context = LocalContext.current
    val keys = remember { KeyStore(context.applicationContext) }
    val scope = rememberCoroutineScope()
    var saved by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(keys) { saved = withContext(Dispatchers.IO) { keys.get(name) } }
    var key by remember { mutableStateOf("") } // not rememberSaveable: that would write the key to disk unencrypted

    saved?.let {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.chat_key_saved, "••••••••" + it.takeLast(4)), Modifier.weight(1f))
            TextButton(onClick = {
                keys.remove(name)
                saved = null
            }) { Text(stringResource(R.string.chat_key_clear)) }
        }
    }
    TextButton(onClick = { openInBrowser(context, page) }) { Text(stringResource(pageLabel)) }
    OutlinedTextField(
        value = key,
        onValueChange = { key = it },
        label = { Text(stringResource(label)) },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password),
        modifier = Modifier.fillMaxWidth(),
    )
    others()
    BrandButton(
        enabled = valid && (key.isNotBlank() || changed),
        onClick = {
            onSave()
            val typed = key.trim()
            if (typed.isNotEmpty()) scope.launch {
                error = try {
                    withContext(Dispatchers.IO) { keys.put(name, typed) }
                    saved = typed
                    key = ""
                    null
                } catch (e: IOException) {
                    e.message
                }
            }
        },
    ) { Text(stringResource(R.string.chat_save)) }
    error?.let { Warning(it) }
}

@Composable
private fun ChatGptSettings(store: ModelStore, choice: ChatChoice) {
    val context = LocalContext.current
    val account = remember { ChatProviders.chatGpt(context) }
    val state by account.state.collectAsStateWithLifecycle()
    LaunchedEffect(account) { account.load() }
    if (!state.ready) return

    val usable = state.signedIn && state.planAllowed
    if (state.signedIn) {
        Text(state.email?.let { stringResource(R.string.chatgpt_account, it) } ?: stringResource(R.string.chatgpt_account_unknown))
    }
    if (usable) {
        Text(stringResource(R.string.chatgpt_using), style = MaterialTheme.typography.bodyMedium)
        ChatGptModels(store, choice, account)
        ChatGptFirstUse(context)
    } else {
        if (state.signedIn) Warning(stringResource(R.string.chatgpt_no_plan))
        Text(stringResource(R.string.chatgpt_about), style = MaterialTheme.typography.bodyMedium)
        TextButton(onClick = { openInBrowser(context, "https://openai.com/policies/privacy-policy/") }) { Text(stringResource(R.string.chatgpt_privacy)) }
    }
    state.message?.let { Warning(it) }

    if (state.busy) {
        Text(stringResource(if (usable) R.string.chatgpt_working else R.string.chatgpt_waiting), style = MaterialTheme.typography.bodyMedium)
        if (!usable) TextButton(onClick = account::cancelSignIn) { Text(stringResource(R.string.chat_cancel)) }
        return
    }
    val noBrowser = stringResource(R.string.chatgpt_no_browser)
    fun signIn(another: Boolean) = account.signIn(another) { if (!openInBrowser(context, it)) throw Explained(noBrowser) }
    if (!usable) BrandButton(onClick = { signIn(false) }) { Text(stringResource(R.string.chatgpt_continue)) }
    if (!state.signedIn && state.known) TextButton(onClick = { signIn(true) }) { Text(stringResource(R.string.chatgpt_another)) }
    if (state.signedIn) Row {
        if (usable) TextButton(onClick = { openInBrowser(context, ChatGptAccount.USAGE_URL) }) { Text(stringResource(R.string.chatgpt_usage)) }
        TextButton(onClick = account::signOut) { Text(stringResource(R.string.chatgpt_sign_out)) }
    }
}

@Composable
private fun ChatGptModels(store: ModelStore, choice: ChatChoice, account: ChatGptAccount) {
    var models by remember { mutableStateOf<List<ChatGptModel>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(attempt) {
        try {
            val all = account.models()
            models = all
            val now = store.choice.value
            if (all.none { it.id == now.chatGptModel }) {
                (all.find { it.id == ChatGptProvider.DEFAULT_MODEL } ?: all.firstOrNull())?.let { store.choose(now.copy(chatGptModel = it.id)) }
            }
        } catch (e: IOException) {
            error = if (e is Explained) e.message else unreachable("ChatGPT")
        }
    }
    Text(stringResource(R.string.chatgpt_models), style = MaterialTheme.typography.titleSmall)
    models?.forEach { model ->
        Choice(model.name, null, choice.chatGptModel == model.id) { store.choose(choice.copy(chatGptModel = model.id)) }
    }
    error?.let {
        Warning(it)
        TextButton(onClick = {
            error = null
            attempt++
        }) { Text(stringResource(R.string.chatgpt_models_retry)) }
    }
}

@Composable
private fun ChatGptFirstUse(context: Context) {
    val settings = remember { AppSettings(context) }
    var seen by remember { mutableStateOf(settings.chatGptSeen) }
    if (seen) return
    fun close() {
        settings.chatGptSeen = true
        seen = true
    }
    AlertDialog(
        onDismissRequest = ::close,
        title = { Text(stringResource(R.string.chatgpt_first_title)) },
        text = { Text(stringResource(R.string.chatgpt_first_text)) },
        confirmButton = { TextButton(onClick = ::close) { Text(stringResource(R.string.chatgpt_first_ok)) } },
        dismissButton = {
            TextButton(onClick = { openInBrowser(context, ChatGptAccount.USAGE_URL) }) { Text(stringResource(R.string.chatgpt_usage)) }
        },
    )
}

/** Opens a browser tab over the app where the browser can do that, or else the browser itself. False when there is none. */
internal fun openInBrowser(context: Context, url: String): Boolean = try {
    // What androidx.browser's CustomTabsIntent sends; the library is not needed for one tab.
    val tab = Bundle().apply { putBinder("android.support.customtabs.extra.SESSION", null) }
    context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()).putExtras(tab))
    true
} catch (_: ActivityNotFoundException) {
    false
}

@Composable
private fun Warning(text: String) =
    Text(text, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
