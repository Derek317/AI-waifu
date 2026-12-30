package dev.aichan.companion.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import dev.aichan.companion.BuildConfig
import dev.aichan.companion.R
import kotlinx.coroutines.flow.Flow

enum class Screen(@param:StringRes val title: Int, val content: @Composable (navigate: (Screen) -> Unit) -> Unit) {
    CHAT(R.string.screen_chat, { ChatScreen(it) }),
    CHARACTERS(R.string.screen_characters, { CharactersScreen(it) }),
    MODELS(R.string.screen_models, { ModelsScreen(it) }),
    VOICE(R.string.screen_voice, { VoiceScreen(it) }),
    MEMORY(R.string.screen_memory, { MemoryScreen() }),
    SETTINGS(R.string.screen_settings, { SettingsScreen(it) }),
    CREDITS(R.string.screen_credits, { CreditsScreen(it) }),
    DEBUG(R.string.screen_debug, { DebugScreen(it) }),
    DEBUG_STAGE(R.string.screen_debug_stage, { StageDebugScreen(it) }),
    DEBUG_PET(R.string.screen_debug_pet, { PetDebugScreen(it) }),
}

@Composable
fun AppNav(openChat: Flow<Unit>) {
    val nav = rememberNavController()
    fun toChat() {
        nav.popBackStack(Screen.CHAT.name, inclusive = false)
    }
    // Chat is always at the bottom of the stack, so going there must not add a second one.
    val navigate: (Screen) -> Unit = {
        if (it == Screen.CHAT) toChat() else nav.navigate(it.name) { launchSingleTop = true }
    }

    LaunchedEffect(nav) { openChat.collect { toChat() } }

    NavHost(navController = nav, startDestination = Screen.CHAT.name) {
        Screen.entries.forEach { screen ->
            composable(screen.name) {
                // The stage reaches the top of the display, so the chat brings its own bar.
                if (screen == Screen.CHAT) screen.content(navigate) else Titled(screen, { nav.popBackStack() }) { screen.content(navigate) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Titled(screen: Screen, onBack: () -> Unit, content: @Composable () -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(screen.title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back)) }
                },
            )
        },
    ) { padding ->
        Box(Modifier.padding(padding).consumeWindowInsets(padding).imePadding()) { content() }
    }
}

@Composable
internal fun Menu(navigate: (Screen) -> Unit) {
    var open by remember { mutableStateOf(false) }
    IconButton(onClick = { open = true }) {
        Icon(painterResource(R.drawable.ic_menu), stringResource(R.string.menu))
    }
    DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
        val shown = Screen.entries.filter {
            it != Screen.CHAT && it != Screen.DEBUG_STAGE && it != Screen.DEBUG_PET &&
                (it != Screen.DEBUG || BuildConfig.DEBUG)
        }
        shown.forEach {
            DropdownMenuItem(
                text = { Text(stringResource(it.title)) },
                onClick = {
                    open = false
                    navigate(it)
                },
            )
        }
    }
}
