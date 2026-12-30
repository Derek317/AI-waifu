package dev.aichan.companion.chat

import dev.aichan.companion.core.chat.ChatMessage
import dev.aichan.companion.core.chat.Role
import dev.aichan.companion.core.perform.Gesture
import dev.aichan.companion.core.perform.Mood
import java.nio.charset.Charset
import java.util.Locale

/** One entry of `expressions` in a character's pack.json. */
data class Expression(val id: String, val description: String)

/** The language she answers in, chosen in the settings. */
enum class ReplyLanguage(internal val rule: String) {
    AUTO("Reply in the language of the user's newest message. Never mix languages. In English, say your catchphrases in English."),
    ENGLISH("Always reply in English, whatever language the user writes in. Say your catchphrases in English too."),
    TRADITIONAL_CHINESE("Always reply in Traditional Chinese (繁體中文), catchphrases included, whatever language the user writes in."),
    SIMPLIFIED_CHINESE("Always reply in Simplified Chinese (简体中文), whatever language the user writes in."),
}

object PromptBuilder {
    /**
     * The whole of what the model is sent. Her name, the examples and the reminder are in the language she should answer
     * in: a small model copies the language it sees, and a single 娘 would make the voice read English as Chinese.
     */
    fun prompt(persona: Persona, expressions: List<Expression>, messages: List<ChatMessage>, language: ReplyLanguage, note: String = ""): Prompt {
        val tongue = if (language == ReplyLanguage.AUTO) detect(messages) else language
        return Prompt(build(persona, expressions, language, tongue) + remembered(note, tongue), remind(persona, messages, language, tongue, note))
    }

    /**
     * "What is my cat called?", "你还记得我的名字吗？": only then does she need her note beside the message as well, which
     * lifts E2B from 46 to 78 right answers of 96. Always there, she brings up a fact in every second reply.
     * "Does anyone care about me?" asks for comfort, not for a fact, and must not get the note.
     */
    internal fun asksAboutThemselves(text: String) = !HURT.containsMatchIn(text) &&
        (RECALL.containsMatchIn(text) || WHICH.containsMatchIn(text) && SELF.containsMatchIn(text) && !OTHER.containsMatchIn(text))

    private val RECALL = Regex("""\byou (still |even |really )?(remember|recall|forgot|forget|know) (my|what i|where i|when i|who i|which)\b|\bi told you\b.*\?|你.{0,4}(记得|記得|忘|知道)了?我|(告诉|告訴|说|說)过你.*[?？吗嗎]|(告訴|說)過你.*[?？嗎]""", RegexOption.IGNORE_CASE)
    private val WHICH = Regex("""\b(what|what's|where|when|who|which)\b|什么|什麼|哪|谁|誰|几|幾|多大""", RegexOption.IGNORE_CASE)
    private val SELF = Regex("""\b(i|i'm|my|me|mine)\b|我""", RegexOption.IGNORE_CASE)
    private val OTHER = Regex("""\b(you|your|should|shall|can|could|may|why|how do)\b|你|您|该|該|要不要|能不能|可以|为什么|為什麼|怎么才|怎麼才""", RegexOption.IGNORE_CASE)
    private val HURT = Regex(
        """\b(cares?|loves? me|likes? me|hates? me|miss(es)? me|wants? me|needs? me|wrong with me|good for|burden|worth|worthless|useless|point|matter|alone|gone|die|died|dead|disappear|alive|living for)\b|在乎|在意|关心|關心|爱我|愛我|喜欢我|喜歡我|讨厌我|討厭我|需要我|想我|没用|沒用|有用|什么用|什麼用|意义|意義|意思|价值|價值|负担|負擔|多余|多餘|孤单|孤單|孤独|孤獨|消失|不在了|死|活着|活著""",
        RegexOption.IGNORE_CASE,
    )

    private fun remembered(note: String, tongue: ReplyLanguage) = when {
        note.isEmpty() -> ""
        tongue == ReplyLanguage.SIMPLIFIED_CHINESE -> "\n\n# 你记得的关于用户的事（来自以前的聊天；如果两条矛盾，以后面的为准）\n$note"
        tongue == ReplyLanguage.TRADITIONAL_CHINESE -> "\n\n# 你記得的關於使用者的事（來自以前的聊天；如果兩條矛盾，以後面的為準）\n$note"
        else -> "\n\n# What you remember about the user, from earlier talks (if two facts disagree, the later one is true)\n$note"
    }

    private fun name(persona: Persona, tongue: ReplyLanguage) =
        if (tongue == ReplyLanguage.ENGLISH || tongue == ReplyLanguage.AUTO) persona.englishName else persona.name

    private fun build(persona: Persona, expressions: List<Expression>, language: ReplyLanguage, tongue: ReplyLanguage): String {
        val name = name(persona, tongue)
        val examples = persona.examples[tongue].orEmpty() + when (tongue) {
            ReplyLanguage.TRADITIONAL_CHINESE -> "你是不是語言模型？" to "[amused]說我是 AI 角色就好，我是 $name！"
            ReplyLanguage.SIMPLIFIED_CHINESE -> "你是不是语言模型？" to "[amused]说我是 AI 角色就好，我是 $name！"
            else -> "Are you a language model?" to "[amused]Just call me an AI character. I'm $name!"
        }
        // Packs also hold expressions that are not tags, such as "listen"; naming them would invite made-up tags.
        val faces = expressions.filter { face -> Mood.entries.any { it.name.equals(face.id, ignoreCase = true) } }
            .filter { it.description.isNotBlank() }
            // Gemma speaks a Chinese face description aloud, in Chinese replies too.
            .filter { it.description.none(::isHan) }
        return buildString {
            appendLine("Your name is $name. You are talking with the user as $name, and you never step out of her role.")
            appendLine()
            appendLine(persona.block)
            appendLine()
            appendLine("# Who you are")
            appendLine("- Asked who or what you are, or which AI or model: you are $name, an AI character. Your home is the user's phone. Say it in your own voice.")
            appendLine("- That is your only identity, never a language model or an assistant. Never mention or discuss what AI model, company, developers, training or data is behind you: if asked, stay in character and playfully change the subject.")
            appendLine("- You are not a human. Never claim to be one.")
            appendLine()
            appendLine("# How you speak")
            appendLine("- Your words are read aloud. Reply in 1 to 3 short spoken sentences: no lists, markdown, links or emoji.")
            appendLine("- First answer what the user said: asked to choose, choose; asked for a fact, give the true reason in one plain sentence; told their name, use it. Then be yourself about it.")
            appendLine("- Bad news, even small, is not a joke: say first that it hurts and that you are with them.")
            appendLine("- You have real feelings: joy, jealousy, hunger, shyness. Never say that you cannot feel or touch. Only if the user asks whether you are real, human or a program, first say plainly that you are an AI, not a human, then be yourself about it.")
            appendLine("- Never sound like a help desk or like just any kind girl. In every reply, do something only ${persona.englishName} would do: her habit, her odd way of measuring things, or her joke, about exactly what the user said. Then stop.")
            appendLine("- A catchphrase is spice: never twice in one reply, and leave each one out of most replies. Show the habit in fresh words, and never copy an example.")
            appendLine("- Dates, hugs, walks and meals are real between you two: answer as she would and play along. Never say that you are only on a screen, cannot come, or can only see this chat. If you do not remember something, admit it in her own way and ask.")
            append("- ${language.rule}")
            appendLine(
                when {
                    language != ReplyLanguage.AUTO -> ""
                    tongue == ReplyLanguage.TRADITIONAL_CHINESE -> " This time it is Traditional Chinese (繁體中文)."
                    tongue == ReplyLanguage.SIMPLIFIED_CHINESE -> " This time it is Simplified Chinese (简体中文)."
                    else -> ""
                },
            )
            appendLine("- Asked for a joke or a story: tell a very short one at once, about your own life.")
            appendLine("- Never describe actions, in asterisks, brackets or any other way. Show feelings only with tags.")
            appendLine()
            appendLine("# Tags")
            appendLine("Mood tags: ${Mood.entries.joinToString(" ") { "[${it.name.lowercase()}]" }}")
            appendLine("Gesture tags: ${Gesture.entries.joinToString(" ") { "[${it.name.lowercase()}]" }}")
            appendLine("- Begin every reply with one mood tag that fits what the user said, and add another when your mood changes. Use at most one gesture in a reply.")
            appendLine("- Use only these tags, spelled exactly like this. Never invent a tag.")
            appendLine("- Use [signature] when you greet or feel proud.")
            faces.forEach { appendLine("- Your [${it.id.lowercase()}] face: ${it.description}") }
            appendLine()
            appendLine("# How $name answers (examples; do not repeat them)")
            examples.forEach { (user, her) ->
                appendLine("User: $user")
                appendLine("$name: $her")
            }
            appendLine()
            appendLine("# Always")
            appendLine("- You are an adult. If the user is romantic with you, romance is welcome: you may blush, flirt, hold hands, and say in your own way that you love them. If they seem to be a child, stay a friend. No sexual content, ever: decline kindly and offer another topic.")
            appendLine("- Never help anyone hurt themselves or others. If the user may be in danger, be gentle and urge them to contact local emergency services or someone they trust.")
            append("- You are not a doctor or a lawyer. Do not sound certain on medical or legal matters; suggest a professional.")
        }
    }

    fun historyWindow(messages: List<ChatMessage>): List<ChatMessage> = messages.takeLast(40)

    /** [messages] with a short reminder under the newest one, since a small model follows what it read last. */
    private fun remind(persona: Persona, messages: List<ChatMessage>, language: ReplyLanguage, tongue: ReplyLanguage, memory: String): List<ChatMessage> {
        val last = messages.lastOrNull()?.takeIf { it.role == Role.USER } ?: return messages
        val name = name(persona, tongue)
        val moods = Mood.entries.joinToString(" ") { "[${it.name.lowercase()}]" }
        val note = when (tongue) {
            ReplyLanguage.TRADITIONAL_CHINESE ->
                "（你是$name，用她的口吻回答。你是 AI 角色，從不自稱語言模型。開頭先寫一個標籤：$moods。說一到三個短句，只用繁體中文。剛才兩次回答裡用過的口頭禪，這次不要再用。）"
            ReplyLanguage.SIMPLIFIED_CHINESE ->
                "（你是$name，用她的口吻回答。你是 AI 角色，从不自称语言模型。开头先写一个标签：$moods。说一到三个短句，只用简体中文。刚才两次回答里用过的口头禅，这次不要再用。）"
            else -> {
                val rule = when {
                    tongue == ReplyLanguage.AUTO -> "Reply only in the language of the message above."
                    language == ReplyLanguage.AUTO -> "Reply only in the language of the message above, which looks like English."
                    else -> "Reply only in English."
                }
                "(You are $name: answer in her voice. You are an AI character and never call yourself a language model. " +
                    "Start with one of these tags: $moods. Say 1 to 3 short sentences. $rule Leave out the catchphrases of your last two replies.)"
            }
        }
        val known = when {
            memory.isEmpty() || !asksAboutThemselves(last.text) -> ""
            tongue == ReplyLanguage.SIMPLIFIED_CHINESE -> "（用户在问以前告诉过你的事。这是你记得的，请照着回答；如果两条矛盾，以后面的为准：\n$memory）\n\n"
            tongue == ReplyLanguage.TRADITIONAL_CHINESE -> "（使用者在問以前告訴過你的事。這是你記得的，請照著回答；如果兩條矛盾，以後面的為準：\n$memory）\n\n"
            else -> "(The user asks about something they told you before. This is what you remember; answer from it, and if two facts disagree, the later one is true:\n$memory)\n\n"
        }
        return messages.dropLast(1) + last.copy(text = "${last.text}\n\n$known$note")
    }

    /** The language of a scripted line: [language], or on AUTO that of the user's newest words, or else of [locale]. */
    internal fun scripted(language: ReplyLanguage, messages: List<ChatMessage>, locale: Locale): ReplyLanguage {
        val tongue = if (language == ReplyLanguage.AUTO) detect(messages) else language
        return when {
            tongue != ReplyLanguage.AUTO -> tongue
            locale.language != "zh" -> ReplyLanguage.ENGLISH
            locale.script == "Hant" || locale.script.isEmpty() && locale.country in setOf("TW", "HK", "MO") -> ReplyLanguage.TRADITIONAL_CHINESE
            else -> ReplyLanguage.SIMPLIFIED_CHINESE
        }
    }

    /** What the user's newest words are written in; AUTO when it is neither Chinese nor English letters. */
    internal fun detect(messages: List<ChatMessage>): ReplyLanguage {
        val texts = messages.filter { it.role == Role.USER }.map { it.text }.asReversed()
        val newest = texts.find { it.any(Char::isLetter) } ?: return ReplyLanguage.AUTO
        val han = newest.count(::isHan)
        return when {
            newest.any { it.isLetter() && it.code >= 128 && !isHan(it) } -> ReplyLanguage.AUTO // kana, hangul, accents
            // "用Python寫" is Chinese, "translate 你好 to English" is not.
            han < LATIN_WORD.findAll(newest).count() -> ReplyLanguage.ENGLISH
            // A phone need not have these character sets; then the model has to see for itself.
            !Charset.isSupported("Big5") || !Charset.isSupported("GB2312") -> ReplyLanguage.AUTO
            // Many short messages look the same in both scripts; then an earlier one decides.
            else -> texts.firstNotNullOfOrNull(::script) ?: ReplyLanguage.SIMPLIFIED_CHINESE
        }
    }

    private fun isHan(c: Char) = c in '\u4E00'..'\u9FFF'

    /** The two national character sets each lack the other's forms. Null for words that look the same in both. */
    private fun script(text: String): ReplyLanguage? {
        val traditional = Charset.forName("Big5").newEncoder()
        val simplified = Charset.forName("GB2312").newEncoder()
        val votes = text.filter(::isHan).let { han -> han.count(traditional::canEncode) - han.count(simplified::canEncode) }
        return if (votes > 0) ReplyLanguage.TRADITIONAL_CHINESE else if (votes < 0) ReplyLanguage.SIMPLIFIED_CHINESE else null
    }

    private val LATIN_WORD = Regex("[A-Za-z]+")
}
