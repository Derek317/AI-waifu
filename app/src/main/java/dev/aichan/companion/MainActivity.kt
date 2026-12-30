package dev.aichan.companion

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Base64
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.Modifier
import androidx.lifecycle.ViewModelProvider
import dev.aichan.companion.ui.AppNav
import dev.aichan.companion.ui.ChatViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow

class MainActivity : ComponentActivity() {
    private val openChat = Channel<Unit>(Channel.CONFLATED)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
                // Gives every screen a background and the text and icon colour that goes with it.
                Surface(Modifier.fillMaxSize()) { AppNav(openChat = openChat.receiveAsFlow()) }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == ACTION_OPEN_CHAT) openChat.trySend(Unit)
        // For tests over adb, whose "input text" knows no Chinese: am start -n <this> --es say <base64>
        if (BuildConfig.DEBUG) intent.getStringExtra("say")?.let {
            ViewModelProvider(this)[ChatViewModel::class.java].conversation.send(String(Base64.decode(it, Base64.DEFAULT)))
        }
    }

    companion object {
        private const val ACTION_OPEN_CHAT = "dev.aichan.companion.OPEN_CHAT"

        /** For the overlay and the widget: brings the app up on the chat screen. */
        fun openChatIntent(context: Context): Intent =
            Intent(context, MainActivity::class.java)
                .setAction(ACTION_OPEN_CHAT)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
