package dev.aichan.companion.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp

@Composable
fun DebugScreen(navigate: (Screen) -> Unit) {
    Column(Modifier.padding(16.dp)) {
        listOf(Screen.DEBUG_STAGE, Screen.DEBUG_PET).forEach {
            Button(onClick = { navigate(it) }) { Text(stringResource(it.title)) }
        }
        val settings = chatViewModel().settings
        Button(onClick = { settings.noticeSeen = false }) { Text("Show the first-run notice again") }
    }
}
