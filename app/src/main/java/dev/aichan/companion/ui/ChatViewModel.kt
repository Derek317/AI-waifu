package dev.aichan.companion.ui

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.aichan.companion.R
import dev.aichan.companion.chat.AppSettings
import dev.aichan.companion.chat.ChatHistory
import dev.aichan.companion.chat.ChatProviders
import dev.aichan.companion.chat.Conversation
import dev.aichan.companion.chat.DeflectLinePicker
import dev.aichan.companion.chat.Expression
import dev.aichan.companion.chat.Japanese
import dev.aichan.companion.chat.MemoryNote
import dev.aichan.companion.chat.PersonaStore
import dev.aichan.companion.chat.Prompt
import dev.aichan.companion.chat.PromptBuilder
import dev.aichan.companion.chat.SafetyLinePicker
import dev.aichan.companion.chat.TouchLinePicker
import dev.aichan.companion.chat.VoiceOutput
import dev.aichan.companion.core.chat.ChatMessage
import dev.aichan.companion.core.perform.Mood
import dev.aichan.companion.core.perform.Segment
import dev.aichan.companion.core.state.CompanionBus
import dev.aichan.companion.stage.CharacterPacks
import dev.aichan.companion.stage.CharacterStore
import dev.aichan.companion.stage.StageController
import dev.aichan.companion.voice.Voices
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Words for [characterId]. Without [send] they only become the draft: she was called by a double tap. */
data class FirstWords(val characterId: String, val text: String, val send: Boolean)

/** Connects a [Conversation] to the app. It follows the character on the [CompanionBus]. */
class ChatViewModel(app: Application) : AndroidViewModel(app) {
    val settings = AppSettings(app)
    val stage = StageController()
    private val touchLines = TouchLinePicker { id ->
        app.assets.open("touch/$id.json").bufferedReader().use { it.readText() }
    }
    private val deflectLines = DeflectLinePicker { id ->
        app.assets.open("deflect/$id.json").bufferedReader().use { it.readText() }
    }

    private val japanese = Japanese { path -> app.assets.open(path).bufferedReader().use { it.readText() } }

    private val safetyLines = SafetyLinePicker { id ->
        app.assets.open("safety/$id.json").bufferedReader().use { it.readText() }
    }

    val conversation = Conversation(
        scope = viewModelScope,
        provider = { withContext(Dispatchers.IO) { ChatProviders.selected(app) } },
        prompt = { id, note, asked -> withContext(Dispatchers.IO) { prompt(id, note, asked) } },
        notePrompt = { old -> MemoryNote.request(old, PromptBuilder.scripted(settings.replyLanguage, old, app.resources.configuration.locales[0])) },
        touchLine = { id, event, messages -> touchLines.pick(id, event, messages, settings.replyLanguage, app.resources.configuration.locales[0]) },
        deflectLine = { id, messages -> deflectLines.pick(id, messages, settings.replyLanguage, app.resources.configuration.locales[0]) },
        safetyLine = { id, messages -> safetyLines.pick(id, messages, settings.replyLanguage, app.resources.configuration.locales[0]) },
        history = history(app),
        stage = stage,
        voice = { listener ->
            val queue = Voices.get(app).newQueue(listener)
            object : VoiceOutput {
                override fun enqueue(segment: Segment) = queue.enqueue(segment)
                override fun prepare(mood: Mood) = queue.prepare(mood)
                override fun stop() = queue.stop()
            }
        },
        publish = { state, line -> CompanionBus.update(state = state, lastLine = line) },
        replyFailed = app.getString(R.string.chat_reply_failed),
        muted = settings.muted,
        japanese = { japanese.takeIf { Voices.get(app).speaksJapanese } },
    )

    /** What was written on the home page. The chat takes it once it is in front and she is there. */
    var firstWords: FirstWords? by mutableStateOf(null)

    init {
        viewModelScope.launch {
            CompanionBus.snapshot.map { it.characterId }.distinctUntilChanged().collect(::select)
        }
        viewModelScope.launch { stage.events.collect(conversation::onTouch) }
    }

    private fun select(id: String) {
        val url = CharacterPacks.baseUrl(getApplication(), id)
        // The choice is in the backup, the downloaded characters are not.
        if (url == null) return CharacterStore.get(getApplication()).select(CharacterStore.DEFAULT)
        conversation.select(id)
        stage.load(url)
    }

    private fun prompt(id: String, note: String, asked: List<ChatMessage>): Prompt {
        val persona = PersonaStore.load(getApplication(), id)
        val faces = CharacterPacks.read(getApplication(), id)?.expressions.orEmpty().map { Expression(it.id, it.description) }
        return PromptBuilder.prompt(persona, faces, asked, settings.replyLanguage, note)
    }

    fun setMuted(muted: Boolean) {
        settings.muted = muted
        conversation.setMuted(muted)
    }

    override fun onCleared() = conversation.stop()

    private companion object {
        private var shared: ChatHistory? = null

        /** One for the process: a new screen must not read the file before the old one's last write. */
        fun history(app: Application) = shared ?: ChatHistory(File(app.filesDir, "chats")).also { shared = it }
    }
}

/** The same one on every screen, since the activity owns it. */
@Composable
fun chatViewModel(): ChatViewModel = viewModel(viewModelStoreOwner = LocalActivity.current as ComponentActivity)
