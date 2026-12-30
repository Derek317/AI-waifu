package dev.aichan.companion.chat

import android.content.Context
import androidx.core.content.edit

class AppSettings(context: Context) {
    private val prefs = context.getSharedPreferences("app", Context.MODE_PRIVATE)

    var muted: Boolean
        get() = prefs.getBoolean("muted", false)
        set(value) = prefs.edit { putBoolean("muted", value) }

    var replyLanguage: ReplyLanguage
        get() = ReplyLanguage.entries.find { it.name == prefs.getString("replyLanguage", null) } ?: ReplyLanguage.AUTO
        set(value) = prefs.edit { putString("replyLanguage", value.name) }

    var chatGptSeen: Boolean
        get() = prefs.getBoolean("chatGptSeen", false)
        set(value) = prefs.edit { putBoolean("chatGptSeen", value) }

    // In a file of its own, left out of backups by res/xml: on a new phone the notice must show again.
    private val notice = context.getSharedPreferences("notice", Context.MODE_PRIVATE)

    var noticeSeen: Boolean
        get() = notice.getBoolean("seen", false)
        set(value) = notice.edit { putBoolean("seen", value) }
}
