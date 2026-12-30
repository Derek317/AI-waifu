package dev.aichan.companion.ui

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.aichan.companion.R
import dev.aichan.companion.stage.CharacterEntry
import dev.aichan.companion.stage.CharacterStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The public address of this app's source code. The AGPL obliges you to offer it. */
const val SOURCE_URL = "https://github.com/Derek317/AI-waifu"

private class Legal(val notice: List<String>, val licences: List<Pair<String, String>>, val downloaded: List<Pair<String, String>>)

@Composable
fun CreditsScreen(navigate: (Screen) -> Unit) {
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    val legal by produceState<Legal?>(null) {
        value = withContext(Dispatchers.IO) { read(context) { it.text(locale).name } }
    }
    var open by remember { mutableStateOf<Pair<String, String>?>(null) }

    LazyColumn(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item { Text(stringResource(R.string.credits_app)) }
        item {
            SelectionContainer {
                Text(if (SOURCE_URL.isEmpty()) stringResource(R.string.credits_no_source) else stringResource(R.string.credits_source, SOURCE_URL))
            }
        }
        val all = legal ?: return@LazyColumn
        if (all.downloaded.isNotEmpty()) {
            item { Text(stringResource(R.string.credits_downloaded), style = MaterialTheme.typography.titleLarge) }
            items(all.downloaded) { Text("${it.first}\n${it.second}") }
        }
        item { Text(stringResource(R.string.credits_licences), style = MaterialTheme.typography.titleLarge) }
        items(all.licences) { TextButton(onClick = { open = it }) { Text(it.first) } }
        items(all.notice) { line ->
            val level = line.takeWhile { it == '#' }.length
            Text(
                line.drop(level).trim(),
                style = when (level) {
                    0 -> MaterialTheme.typography.bodyMedium
                    1, 2 -> MaterialTheme.typography.titleLarge
                    else -> MaterialTheme.typography.titleMedium
                },
            )
        }
    }

    open?.let { (name, text) ->
        AlertDialog(
            onDismissRequest = { open = null },
            title = { Text(name) },
            text = { LazyColumn { items(text.split("\n\n")) { Text(it, Modifier.padding(bottom = 8.dp), style = MaterialTheme.typography.bodySmall) } } },
            confirmButton = { TextButton(onClick = { open = null }) { Text(stringResource(R.string.credits_close)) } },
        )
    }
}

private suspend fun read(context: Context, name: (CharacterEntry) -> String): Legal {
    fun asset(path: String) = context.assets.open(path).bufferedReader().use { it.readText() }
    val store = CharacterStore.get(context)
    val here = store.catalog.filter { !it.bundled && it.id in store.installed.value }
    val bundled = listOf("legal/LICENSE", "licenses/Apache-2.0.txt", "licenses/MIT-onnxruntime.txt", "licenses/irodori-engine.txt", "web/LICENSE-banana-live2d-player.md", "web/LICENSE-pinyin-pro.txt") +
        listOf("live2d/LICENSE.md", "live2d/LICENSE-REPOSITORY.md", "chibi/LICENSE.md").map { "characters/deepseek/$it" }
    return Legal(
        notice = plainLines(asset("legal/NOTICE.md")),
        licences = bundled.map { (if (it == "legal/LICENSE") "AGPL-3.0" else it.removePrefix("licenses/")) to asset(it) } +
            here.flatMap { entry -> store.licences(entry.id).map { (file, text) -> "${name(entry)}: $file" to text } },
        downloaded = here.map { name(it) to "${it.credits}\n${it.license}" },
    )
}

/** Just enough Markdown for NOTICE.md: headings keep their #, table rows become lines, marks are dropped. */
internal fun plainLines(markdown: String): List<String> = markdown.lines()
    .filter { it.isNotBlank() && !it.startsWith("| ---") }
    .map { line ->
        val row = if (line.startsWith("|")) line.trim('|', ' ').split(" | ").joinToString(" · ") { it.trim() } else line
        row.replace("**", "").replace("`", "").replace(Regex("""\[([^\]]+)]\(([^)]+)\)"""), "$1 ($2)")
    }
