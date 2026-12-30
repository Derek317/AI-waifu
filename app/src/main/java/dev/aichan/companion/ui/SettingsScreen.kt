package dev.aichan.companion.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.aichan.companion.R
import dev.aichan.companion.chat.ReplyLanguage
import dev.aichan.companion.core.state.CompanionBus
import dev.aichan.companion.pet.PetController
import dev.aichan.companion.stage.CharacterStore

@Composable
fun SettingsScreen(navigate: (Screen) -> Unit) {
    val model = chatViewModel()
    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PetSetting()

        var language by remember { mutableStateOf(model.settings.replyLanguage) }
        Heading(R.string.settings_language)
        Column(Modifier.selectableGroup()) {
            ReplyLanguage.entries.forEach { option ->
                Row(
                    Modifier.fillMaxWidth().selectable(option == language, role = Role.RadioButton) {
                        model.settings.replyLanguage = option
                        language = option
                    }.padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(option == language, onClick = null)
                    Text(stringResource(languageName(option)))
                }
            }
        }

        ClearConversation(model)
        listOf(Screen.MEMORY, Screen.MODELS, Screen.VOICE, Screen.CREDITS).forEach { screen ->
            TextButton(onClick = { navigate(screen) }) { Text(stringResource(screen.title)) }
        }
    }
}

@Composable
private fun PetSetting() {
    val context = LocalContext.current
    var enabled by remember { mutableStateOf(PetController.isEnabled(context)) }
    var allowed by remember { mutableStateOf(PetController.hasPermission(context)) }
    var explaining by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) { // back from the system's permission screen
        allowed = PetController.hasPermission(context)
        onPauseOrDispose {}
    }
    fun turnOn() {
        PetController.setEnabled(context, true)
        enabled = true
        explaining = !allowed
    }
    // She appears either way; if this is refused, only her notification is hidden.
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { turnOn() }

    Heading(R.string.settings_pet)
    Row(
        Modifier.fillMaxWidth().toggleable(enabled && allowed, role = Role.Switch) { on ->
            when {
                !on -> {
                    PetController.setEnabled(context, false)
                    enabled = false
                }
                Build.VERSION.SDK_INT >= 33 &&
                    context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED ->
                    notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                else -> turnOn()
            }
        },
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(R.string.settings_pet_about), Modifier.weight(1f))
        Switch(enabled && allowed, onCheckedChange = null)
    }
    if (enabled && !allowed) {
        Text(stringResource(R.string.settings_pet_no_permission), color = MaterialTheme.colorScheme.error)
        TextButton(onClick = { explaining = true }) { Text(stringResource(R.string.settings_pet_permission_button)) }
    }

    if (explaining) {
        AlertDialog(
            onDismissRequest = { explaining = false },
            title = { Text(stringResource(R.string.settings_pet_permission_title)) },
            text = { Text(stringResource(R.string.settings_pet_permission_text)) },
            confirmButton = {
                TextButton(onClick = {
                    explaining = false
                    // Some low-memory phones have no such screen.
                    runCatching { context.startActivity(PetController.permissionIntent(context)) }
                }) { Text(stringResource(R.string.settings_pet_permission_button)) }
            },
            dismissButton = { TextButton(onClick = { explaining = false }) { Text(stringResource(R.string.character_cancel)) } },
        )
    }
}

@Composable
private fun ClearConversation(model: ChatViewModel) {
    var asking by remember { mutableStateOf(false) }
    TextButton(onClick = { asking = true }) { Text(stringResource(R.string.settings_clear)) }
    if (!asking) return

    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    val snapshot by CompanionBus.snapshot.collectAsStateWithLifecycle()
    val id = snapshot.characterId
    val name = CharacterStore.get(context).catalog.find { it.id == id }?.text(locale)?.name ?: id
    AlertDialog(
        onDismissRequest = { asking = false },
        title = { Text(stringResource(R.string.settings_clear_title)) },
        text = { Text(stringResource(R.string.settings_clear_text, name)) },
        confirmButton = {
            TextButton(onClick = {
                asking = false
                model.conversation.clear()
            }) { Text(stringResource(R.string.settings_clear_button)) }
        },
        dismissButton = { TextButton(onClick = { asking = false }) { Text(stringResource(R.string.character_cancel)) } },
    )
}

@Composable
private fun Heading(@StringRes text: Int) =
    Text(stringResource(text), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)

private fun languageName(language: ReplyLanguage) = when (language) {
    ReplyLanguage.AUTO -> R.string.settings_language_auto
    ReplyLanguage.ENGLISH -> R.string.settings_language_en
    ReplyLanguage.TRADITIONAL_CHINESE -> R.string.settings_language_hant
    ReplyLanguage.SIMPLIFIED_CHINESE -> R.string.settings_language_hans
}
