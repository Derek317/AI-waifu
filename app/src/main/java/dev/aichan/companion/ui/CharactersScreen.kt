package dev.aichan.companion.ui

import android.graphics.Bitmap
import android.text.format.Formatter
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.graphics.toColorInt
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.aichan.companion.R
import dev.aichan.companion.core.state.CompanionBus
import dev.aichan.companion.stage.CharacterEntry
import dev.aichan.companion.stage.CharacterStore
import dev.aichan.companion.stage.PackDownload

@Composable
fun CharactersScreen(navigate: (Screen) -> Unit) {
    val context = LocalContext.current
    val store = remember { CharacterStore.get(context) }
    val installed by store.installed.collectAsStateWithLifecycle()
    val downloads by store.downloads.collectAsStateWithLifecycle()
    val snapshot by CompanionBus.snapshot.collectAsStateWithLifecycle()
    var asking by remember { mutableStateOf<CharacterEntry?>(null) }
    var deleting by remember { mutableStateOf<CharacterEntry?>(null) }
    val locale = LocalConfiguration.current.locales[0]

    LazyVerticalGrid(
        GridCells.Adaptive(150.dp),
        Modifier.padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(store.catalog, key = { it.id }) { entry ->
            val here = entry.id in installed
            val avatar by produceState<Bitmap?>(null, here) { value = if (here) store.avatar(entry.id) else null }
            CharacterCard(
                entry,
                avatar,
                installed = here,
                current = entry.id == snapshot.characterId,
                download = downloads[entry.id],
                onClick = {
                    if (here) {
                        store.select(entry.id)
                        navigate(Screen.CHAT)
                    } else if (downloads[entry.id]?.error != null || entry.id !in downloads) {
                        asking = entry
                    }
                },
                onCancel = { store.cancel(entry.id) },
                onDelete = { deleting = entry },
            )
        }
    }

    asking?.let { entry ->
        DownloadDialog(entry, entry.text(locale).name, onDismiss = { asking = null }) {
            asking = null
            store.download(entry)
        }
    }
    deleting?.let { entry ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.character_delete_title, entry.text(locale).name)) },
            text = { Text(stringResource(R.string.character_delete_text)) },
            confirmButton = {
                TextButton(onClick = {
                    deleting = null
                    store.delete(entry.id)
                }) { Text(stringResource(R.string.character_delete)) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.character_cancel)) } },
        )
    }
}

@Composable
private fun CharacterCard(
    entry: CharacterEntry,
    avatar: Bitmap?,
    installed: Boolean,
    current: Boolean,
    download: PackDownload?,
    onClick: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
) {
    val context = LocalContext.current
    val words = entry.text(LocalConfiguration.current.locales[0])
    fun size(bytes: Long) = Formatter.formatShortFileSize(context, bytes)

    Card(onClick = onClick) {
        Column(
            Modifier.fillMaxWidth().padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            val picture = Modifier.size(96.dp).clip(CircleShape)
            if (avatar != null) {
                Image(avatar.asImageBitmap(), contentDescription = null, picture, contentScale = ContentScale.Crop)
            } else {
                // Her art may not be shown before it is downloaded, so this is only her colour and initial.
                Box(picture.background(Color(entry.accent.toColorInt())), contentAlignment = Alignment.Center) {
                    Text(words.name.take(1), color = Color.White, style = MaterialTheme.typography.headlineLarge)
                }
            }
            Text(words.name, style = MaterialTheme.typography.titleMedium)
            Text(words.tagline, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)

            val downloading = download != null && download.error == null
            Text(
                when {
                    downloading -> stringResource(R.string.character_progress, size(download.bytes), size(entry.sizeBytes))
                    current -> stringResource(R.string.character_current)
                    entry.bundled -> stringResource(R.string.character_bundled)
                    installed -> stringResource(R.string.character_downloaded)
                    else -> stringResource(R.string.character_missing, size(entry.sizeBytes))
                },
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.labelMedium,
            )
            if (downloading) {
                LinearProgressIndicator(progress = { download.bytes.toFloat() / entry.sizeBytes }, Modifier.fillMaxWidth())
                TextButton(onClick = onCancel) { Text(stringResource(R.string.character_cancel)) }
            }
            download?.error?.let {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            if (installed && !entry.bundled) {
                TextButton(onClick = onDelete) { Text(stringResource(R.string.character_delete)) }
            }
        }
    }
}

@Composable
private fun DownloadDialog(entry: CharacterEntry, name: String, onDismiss: () -> Unit, onDownload: () -> Unit) {
    val links = LocalUriHandler.current
    val size = Formatter.formatShortFileSize(LocalContext.current, entry.sizeBytes)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.character_download_title, name)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.character_terms, size))
                Text(stringResource(R.string.character_licence, entry.license))
                Text(entry.credits)
                entry.licenseUrls.forEachIndexed { i, url ->
                    TextButton(onClick = { runCatching { links.openUri(url) } }) { // fails when the phone has no browser
                        Text(stringResource(R.string.character_licence_link, i + 1))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDownload) { Text(stringResource(R.string.character_download)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.character_cancel)) } },
    )
}
