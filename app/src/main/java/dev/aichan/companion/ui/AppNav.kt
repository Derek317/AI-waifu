package dev.aichan.companion.ui

import androidx.annotation.StringRes
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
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
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import dev.aichan.companion.R
import kotlinx.coroutines.flow.Flow

enum class Screen(@param:StringRes val title: Int, val content: @Composable (navigate: (Screen) -> Unit) -> Unit) {
    HOME(R.string.app_name, {}), // AppNav gives it a way to call her
    CHAT(R.string.screen_chat, {}), // and her to the chat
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
    // Called from the home page: the chat takes over at once, in the same place, and brings her in by itself.
    var calling by remember { mutableStateOf<Calling?>(null) }
    fun toChat(called: Calling?) {
        calling = called
        if (!nav.popBackStack(Screen.CHAT.name, inclusive = false)) nav.navigate(Screen.CHAT.name) { launchSingleTop = true }
    }
    val navigate: (Screen) -> Unit = {
        when (it) {
            Screen.HOME -> nav.popBackStack(Screen.HOME.name, inclusive = false)
            Screen.CHAT -> toChat(null)
            else -> {
                calling = null
                nav.navigate(it.name) { launchSingleTop = true }
            }
        }
    }

    LaunchedEffect(nav) { openChat.collect { toChat(null) } }

    NavHost(
        navController = nav,
        startDestination = Screen.HOME.name,
        enterTransition = { fadeIn() },
        exitTransition = { fadeOut() },
    ) {
        composable(
            Screen.HOME.name,
            // The chat fades in over it. Until she has arrived the chat is not resumed, so a message waits for her.
            exitTransition = { if (calling != null) fadeOut(snap(CALL_MS)) else fadeOut() },
            popEnterTransition = { EnterTransition.None },
        ) {
            val top by nav.currentBackStackEntryAsState()
            HomeScreen(front = top?.destination?.route == Screen.HOME.name, navigate, onCall = ::toChat)
        }
        composable(
            Screen.CHAT.name,
            enterTransition = { if (calling != null) EnterTransition.None else fadeIn() },
            popEnterTransition = { fadeIn() },
            popExitTransition = { fadeOut(tween(300)) }, // the message box is in the same place on both pages
        ) { ChatScreen(navigate, calling) }
        // The other two reach the top of the display and bring their own bars.
        Screen.entries.filter { it != Screen.HOME && it != Screen.CHAT }.forEach { screen ->
            composable(screen.name) { Titled(screen, { nav.popBackStack() }) { screen.content(navigate) } }
        }
    }

    FirstRunNotice()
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
