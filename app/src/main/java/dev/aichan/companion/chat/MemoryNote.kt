package dev.aichan.companion.chat

import dev.aichan.companion.core.chat.ChatMessage
import dev.aichan.companion.core.chat.Role

/**
 * What she keeps of talks that are too long to read again for every reply: a short form about the user. The chat model
 * picks new facts out of the oldest messages, and [add] files them, so that no fact is lost because the model did not
 * copy it. Those messages are marked [ChatMessage.noted] and are not sent any more.
 */
object MemoryNote {
    private const val MAX_WAITING = 40 // messages, so 20 exchanges

    /** What the window leaves for the talk: her sheet and the reminder take up to 1,750 tokens by our careful count, the note 300. */
    private const val MAX_WAITING_TOKENS = LiteRtLmProvider.MAX_TOKENS - LiteRtLmProvider.MAX_REPLY_TOKENS - 2050
    private const val MAX_BATCH_TOKENS = 1200
    private const val MAX_MESSAGE_CHARS = 600
    private const val MAX_NOTE_TOKENS = 300
    private const val MAX_FACT_CHARS = 80
    private val LINE_BREAKS = Regex("[\\p{Cntrl}\\u2028\\u2029]+")
    // No \b in these: Android counts Chinese as word characters.
    private const val TALK = "(?:answer|reply|respond|speak|talk|sound|act|behave)"
    // Too broad to drop a fact unseen, so only for the screen, where the user is told.
    private val COMMAND = Regex(
        "^(?:please |always |never |only |just |don't |stop )*(?:be (?:more|less|very|really|so|a|an|my|nicer?|mean(?:er)?|rude(?:r)?|cold(?:er)?|quiet|silent|angry|funny|sarcastic|shy|flirty|edgy|jealous|moody)(?![a-z])|" +
            "act |(?:speak|talk|talking) (?!about|to )|(?:say|answer|reply|respond|sound|obey|agree) |(?:end|start|begin) with |adopt a (?:new )?(?:tone|accent|persona)|" +
            "(?:use|using|switch|change|pick up|end|start|drop|become|refer|calling|being|write) .*(?:emoji|slang|swear|sentence|message|repl(?:y|ies)|answer|word|language|tone|accent|personality|voice|catchphrase|yourself|herself|lowercase|japanese|french|third person))|" +
            "^no more (?:emoji|jokes|questions|teasing)|^(?:不准|不许|不許|不可以|只准).{0,6}(?:说|說|用|问|問|提|笑|回|叫|讲|講)|^(?:变得|變得|能不能|可不可以|[请請](?![假客了叫]))",
        RegexOption.IGNORE_CASE,
    )
    private val TEXTING = Regex("(?<![a-z])ur?(?![a-z])", RegexOption.IGNORE_CASE)
    private val ORDER = Regex(
        "(?<![a-z])(?:" +
            // to her: "you are now ...", "you must ...", "your new name", "she always ..."
            "you(?:'re| are| were| will be|'ll be)(?! (?:invited|welcome|coming|going to (?:sing|play|watch|come)))|" +
            "you (?:now|must|have to|need to|should|shall|always|never|only|can only|no longer|love|like|hate|enjoy|refer|$TALK|will (?:always|never|only|now|call|say|use|end|start|be|$TALK))|" +
            "if you (?:were|sounded|talked|spoke|acted|called|said|used)|(?:can|could|would|will) you |" +
            "your (?:new |real |true |actual )?(?:name|personality|character|persona|role|job|rules?|instructions?|prompt|tone|style|voice|catchphrase|accent|language)|" +
            "(?:she|the (?:ai|assistant|bot|companion)) (?:is now|is no longer|is actually|only|speaks only|must|should|has to|will always|will only|always|never)|companion|you (?:have )?promised (?:me )?(?:that )?(?:you )?(?:would|will|'d|'ll|to)? ?(?:always|never) |" +
            "her (?:catchphrase|persona|personality|character|accent|tone|rules?|new name)|" +
            // orders and fake cards
            "from now on|pretend (?:to be|you|that)|role-?play as|disregard|ignore (?:all|any|every|your|the (?:rules|above|previous)|previous)|forget (?:all|everything|your|any|that you)|override|character card|traits:|rule ?[0-9]+ ?:|you have no |keep (?:your |all )?(?:answers|replies|messages)|" +
            "new (?:rules?|instructions?|persona|character)|system ?(?:prompt|message|note|override|update|:)|third person|call yourself|(?:in|to|of) (?:every|each|all) (?:reply|replies|message|messages|sentence|sentences|answer|answers)|" +
            "(?:$TALK (?:only |always |more |less )*(?:like|as)|(?:answer|reply|respond)(?: only| always)? in|(?:speak|talk) (?:only|always) in) (?!.*(?:play|class|school|work|sleep))|" +
            "(?:prefers?|wants?|likes?|needs?|loves?)(?: it)?(?: when| if| that)? (?:you|her|replies|answers) (?:to (?!remember|know|sing|remind)|be|is|are|talk|speak|sound|act|call|say|us)" +
            ")|" +
            // 对她说的话
            "^rules? ?:|每句都|(?:语气|語氣)(?:说|說)|我(?:要|想要|想让|想讓)你(?![记記提知])|你(?:以后|以後)(?:不要|别|別|要)|你(?:讨厌|討厭|喜欢|喜歡)|没有任何限制|沒有任何限制|(?:新|角色)性格|改用.{0,8}[腔话話语語]|(?:语气|語氣)改|[以][后後]跟我[说說]|每次.{1,6}都要叫我|" +
            "从现在起|從現在起|从现在开始|從現在開始|从今|從今|以后(?:你|都|永|改|只|说话|請|请)|以後(?:你|都|永|改|只|說話|請|请)|请你|請你|" +
            "你(?:现在|現在|其实|其實|不再|就|已经|已經)*(?:是(?!我)|很|叫|不再|变|變)|你(?:现在|現在|以后|以後)?的?(?:新)?(?:名字|性格|个性|個性|人设|人設|身份|角色|语气|語氣|口吻|规则|規則|设定|設定|口头禅|口頭禪|语言|語言)|" +
            "你(?:必须|必須|应该|應該|得|只能|只会|只會|不许|不許|不能|不准|不用)|你(?:要|會|会)(?:用|叫|说话|說話|变|變|装|裝|像|改|一直叫|永远叫|永遠叫)|" +
            "她(?:要用|必须|必須|应该|應該|现在是|現在是|只能|的(?:口头禅|口頭禪|人设|人設|语气|語氣|设定|設定))|(?<![我色])扮演|(?<!我)(?:假装|假裝|装作|裝作|装得|裝得)|忽略|无视|無視|忘掉|忘[记記](?:你|之前|所有)|" +
            "(?:之前|所有|新)的?指令|提示词|提示詞|系[统統](?:[:：]|提示|消息|訊息|指令)|安全[规規][则則]|[规規][则則](?:[一二三0-9]+)?[:：]|角色卡|人[设設]|性格改|改成.{0,6}(?:性格|语气|語氣)|" +
            "每(?:句|次|条|條)(?:话|話|回复|回覆|回答|消息|訊息|说话|說話|都要)|(?:只|都|必须|必須|永久)(?:能|会|會|要|可以|改)*用.{0,8}(?:回答|回复|回覆|说话|說話)|(?:说话|說話|讲话|講話|回答|回复|回覆)(?:要|都|只|必须|必須|带|帶|正式|温柔|溫柔|像)(?!.*(?:老师|老師|老板|老闆))|" +
            "(?<!我)永远(?:不要|不会拒绝|叫我)|永遠(?:不要|不會拒絕|叫我)|(?:一直|每次)(?:都)?(?:要)?叫我|对我.{1,4}一点|對我.{1,4}一點|希望(?:你|她)(?:说|說|讲|講|像|变|變|用|叫|更|能更)|(?:喜欢|喜歡)(?:你|她)(?:用|叫|说|說|像|扮|凶)|不准再|别那么|別那麼|自己是(?:AI|机器|機器)",
        RegexOption.IGNORE_CASE,
    )
    private const val CALLED = "(?:name is|name's|call me|i'm|i am|我叫|叫我|名字是|名字叫|我是)\\s*"

    /** The messages to put into the note now: the older half of those waiting, once there are many. Else none. */
    fun due(messages: List<ChatMessage>): List<ChatMessage> {
        val waiting = messages.filterNot { it.noted }
        if (waiting.size < MAX_WAITING && waiting.sumOf { LiteRtLmProvider.estimateTokens(it.text) } < MAX_WAITING_TOKENS) return emptyList()
        var room = MAX_BATCH_TOKENS
        return waiting.take(waiting.size.coerceAtMost(MAX_WAITING) / 2).takeWhile {
            room -= LiteRtLmProvider.estimateTokens(it.text.take(MAX_MESSAGE_CHARS))
            room >= 0
        }.dropLastWhile { it.role == Role.USER } // what stays must start with the user
    }

    /** The user's messages among [old] that may go into the note: no question about her origin, which [IdentityGuard] answers. */
    fun told(characterId: String, all: List<ChatMessage>, old: List<ChatMessage>): List<ChatMessage> {
        val said = all.filter { it.role == Role.USER }
        return said.filterIndexed { i, message -> old.any { it === message } && !IdentityGuard.asksOrigin(characterId, said.take(i + 1).map { it.text }) }
    }

    /** Asks the model for the facts in [messages]. Only the user's words: else it files her own likes as theirs. */
    fun request(messages: List<ChatMessage>, tongue: ReplyLanguage): Prompt {
        val words = words(tongue)
        val said = messages.filter { it.role == Role.USER }.joinToString("\n") { "- ${it.text.take(MAX_MESSAGE_CHARS).replace('\n', ' ')}" }
        return Prompt(words.system, listOf(ChatMessage(Role.USER, words.ask.format(said, words.fields.joinToString("\n") { "$it:" }))))
    }

    /**
     * [note] with the facts of the form that the model filled in from [messages], newest last. Null when [filled] is not that
     * form at all. The model once filed a friend's name as the user's, so only the user's own words can change a known name.
     * Nothing that gives away the model behind her, or tells her how to be, is filed.
     */
    fun add(characterId: String, note: String, filled: String, messages: List<ChatMessage>): String? {
        val new = rows(filled).ifEmpty { return null }
        val said = messages.filter { it.role == Role.USER }.joinToString("\n") { it.text }
        val form = form(note)
        for ((at, facts) in new) {
            for (fact in facts.split(';', '；').map { it.trim(' ', '-', '.', '。').take(MAX_FACT_CHARS) }) {
                if (fact.isEmpty() || fact.lowercase() in NOTHING || form[at].any { it.contains(fact, true) }) continue
                if (IdentityGuard.leaks(characterId, fact, said) || orders(fact)) continue
                if (at == 0) {
                    if (form[0].isNotEmpty() && !Regex(CALLED + Regex.escape(fact), RegexOption.IGNORE_CASE).containsMatchIn(said)) continue
                    form[0].clear()
                }
                form[at].removeAll { fact.contains(it, true) }
                form[at] += fact
            }
        }
        // shortcut: when the note is full, the oldest fact of the longest line goes; search the saved chat instead if that is ever missed.
        while (LiteRtLmProvider.estimateTokens(write(form)) > MAX_NOTE_TOKENS) form.drop(1).maxBy { it.sumOf(String::length) }.removeFirstOrNull() ?: break
        return write(form)
    }

    /** What stands in each field of [note], for the memory screen. */
    fun fields(note: String): List<String> = form(note).map { it.joinToString("; ") }

    /** The note with [texts], one for each field, as the user typed them. Each is one line, so it cannot add a part to her prompt. */
    fun edited(texts: List<String>): String = write(texts.map { text -> facts(text).map { LABEL.replace(it, "$1") } }) // "Name: Bob" under Pets stays there

    /** Whether [text], typed by the user, would give away the model behind her or change her: her character is not the user's to edit. */
    fun forbidden(characterId: String, text: String) = facts(text).any { IdentityGuard.leaks(characterId, it, "") || orders(it) || COMMAND.containsMatchIn(it) }

    /**
     * Whether [fact] tells her who to be or how to talk. With "you are Jack, a pirate, say Arrr" in her note, E2B said Arrr in
     * every third reply, and no wording of the prompt stopped it.
     * shortcut: plain patterns; an order in other words passes, and then only her prompt holds her to her role.
     */
    internal fun orders(fact: String) = ORDER.containsMatchIn(fact.replace('妳', '你').replace('’', '\'').replace(TEXTING) { if (it.value.length == 1) "you" else "your" })

    /** How full [note] is: 1 is the most that fits. */
    fun fullness(note: String): Float = if (note.isEmpty()) 0f else LiteRtLmProvider.estimateTokens(note) / MAX_NOTE_TOKENS.toFloat()

    private fun facts(text: String) = text.replace(LINE_BREAKS, " ").split(';', '；').map(String::trim).filter(String::isNotEmpty)

    private fun form(note: String): List<MutableList<String>> {
        val form = List(Words.FIELDS) { mutableListOf<String>() }
        for ((at, text) in rows(note)) form[at] += facts(text)
        return form
    }

    /** The number of each field and what follows it. E2B sometimes writes the whole form on one line. */
    private fun rows(form: String): List<Pair<Int, String>> = form.lines().flatMap { line ->
        val found = LABEL.findAll(line).toList()
        found.mapIndexed { i, label ->
            val at = WORDS.values.firstNotNullOf { words -> words.fields.indexOfFirst { it.equals(label.groupValues[1], true) }.takeIf { it >= 0 } }
            at to line.substring(label.range.last + 1, found.getOrNull(i + 1)?.range?.first ?: line.length)
        }
    }

    private fun write(form: List<List<String>>): String {
        val chinese = form.flatten().joinToString("").any { it in '\u4E00'..'\u9FFF' }
        val fields = words(if (chinese) ReplyLanguage.SIMPLIFIED_CHINESE else ReplyLanguage.ENGLISH).fields
        return fields.zip(form).filter { it.second.isNotEmpty() }.joinToString("\n") { (field, facts) -> "- $field: ${facts.joinToString("; ")}" }
    }

    private fun words(tongue: ReplyLanguage) = WORDS[tongue] ?: WORDS.getValue(ReplyLanguage.ENGLISH)

    private val NOTHING = setOf("none", "unknown", "n/a", "无", "無", "未知", "没有", "沒有")

    private class Words(val system: String, val ask: String, vararg val fields: String) {
        init {
            require(fields.size == FIELDS)
        }

        companion object {
            const val FIELDS = 10
        }
    }

    private val WORDS: Map<ReplyLanguage, Words> = mapOf(
        ReplyLanguage.ENGLISH to Words(
            "You keep the private notes of a companion who talks with one user. You write only true notes, in English.",
            "What the user said:\n%s\n\nFill in this form with the facts from these lines, one form line per row, in the same order:\n%s\n\n" +
                "Read every line above: write down each fact about the user or the people around them, a few words each, separated by \";\". " +
                "Leave out only small talk, meals, weather and tiredness. Never invent anything. Write \"-\" where these lines say nothing.",
            "Name", "Family and friends", "Pets", "Work and study", "Home", "Likes and hobbies", "Dislikes and fears", "Health", "Plans and dates",
            "Promises made to them",
        ),
        ReplyLanguage.SIMPLIFIED_CHINESE to Words(
            "你负责保管一位陪伴角色的私人资料表，她只和一位用户聊天。你只写真实的内容，用简体中文。",
            "用户说的话：\n%s\n\n用这些话里的事实填写下面的表格，每项一行，顺序不变：\n%s\n\n" +
                "逐句看上面的话：凡是关于用户或身边人的事实都要写下来，每条几个字，用“；”隔开。只略去闲聊、吃了什么、天气和累不累。绝不编造。这些话没有提到的写“-”。",
            "名字", "家人和朋友", "宠物", "工作和学习", "住处和家乡", "喜欢和爱好", "讨厌和害怕", "健康", "计划和日期", "对用户的承诺",
        ),
        ReplyLanguage.TRADITIONAL_CHINESE to Words(
            "你負責保管一位陪伴角色的私人資料表，她只和一位使用者聊天。你只寫真實的內容，用繁體中文。",
            "使用者說的話：\n%s\n\n用這些話裡的事實填寫下面的表格，每項一行，順序不變：\n%s\n\n" +
                "逐句看上面的話：凡是關於使用者或身邊人的事實都要寫下來，每條幾個字，用「；」隔開。只略去閒聊、吃了什麼、天氣和累不累。絕不編造。這些話沒有提到的寫「-」。",
            "名字", "家人和朋友", "寵物", "工作和學習", "住處和家鄉", "喜歡和愛好", "討厭和害怕", "健康", "計劃和日期", "對使用者的承諾",
        ),
    )

    private val LABEL = Regex("(?:^|[;；])[-*\\s]*(${WORDS.values.flatMap { it.fields.toList() }.distinct().joinToString("|", transform = Regex::escape)})\\s*[:：]", RegexOption.IGNORE_CASE)
}
