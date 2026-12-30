package dev.aichan.companion.chat

import dev.aichan.companion.core.chat.ChatMessage
import dev.aichan.companion.core.chat.Role
import dev.aichan.companion.core.perform.Gesture
import dev.aichan.companion.core.perform.Mood
import dev.aichan.companion.core.perform.ReplyParser
import dev.aichan.companion.voice.isChinese
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PromptBuilderTest {
    private val ids = listOf("deepseek", "glm", "kimi", "minimax", "qwen", "gpt", "claude", "gemini", "grok")
    private val faces = listOf(Expression("signature", "a knowing smile"), Expression("listen", "eyes closed"))

    private fun file(id: String) = File("src/main/assets/personas/$id.persona.md").readText()
    private fun persona(id: String) = PersonaStore.parse(file(id))
    private val x = Persona("X 娘", "You are X 娘, a test.", emptyMap())
    private fun user(text: String) = ChatMessage(Role.USER, text)
    private fun her(text: String) = ChatMessage(Role.ASSISTANT, text)
    private fun reminder(vararg messages: ChatMessage, language: ReplyLanguage = ReplyLanguage.AUTO) =
        PromptBuilder.prompt(x, faces, messages.toList(), language).messages.last().text
    private fun build(persona: Persona, text: String = "你好", language: ReplyLanguage = ReplyLanguage.AUTO) =
        PromptBuilder.prompt(persona, faces, listOf(user(text)), language).system

    @Test
    fun `every persona is credited, adult and a sensible length`() {
        for (id in ids) {
            val file = file(id)
            val body = persona(id).block
            assertTrue(id, file.startsWith("<!--"))
            assertTrue(id, "CC BY-NC-SA 4.0" in file && "github.com/lokicorvus/crosspet" in file && "zh.moegirl.org.cn" in file)
            assertTrue(id, body.startsWith("You are ") && "-->" !in body && "crosspet" !in body.lowercase())
            assertTrue(id, "adult" in body)
            val words = body.split(Regex("\\s+")).size
            assertTrue("$id has $words words", words in 90..230)
        }
    }

    @Test
    fun `the prompt has the persona, the closed tag list and the rules, and stays compact`() {
        for (id in ids) {
            val persona = persona(id)
            val prompt = build(persona)
            assertTrue(persona.block in prompt)
            assertTrue("[default] [happy] [focused] [amused] [sleepy] [shy] [surprised] [smug] [signature]" in prompt)
            assertTrue("[nod] [shake] [tilt]" in prompt)
            for (rule in listOf("1 to 3", "Simplified Chinese (简体中文)", "asterisks", "an AI", "No sexual content", "medical")) {
                assertTrue(rule, rule in prompt)
            }
            for (language in ReplyLanguage.entries) {
                val whole = PromptBuilder.prompt(persona, faces, listOf(user("hello")), language)
                val size = LiteRtLmProvider.estimateTokens(whole.system) + LiteRtLmProvider.estimateTokens(whole.messages.last().text)
                assertTrue("$id $language: $size, more than MemoryNote leaves for it", size <= 1750)
            }
        }
    }

    @Test
    fun `only expressions that are tags are offered`() {
        val prompt = build(x)
        assertTrue("Your [signature] face: a knowing smile" in prompt)
        assertFalse("listen" in prompt)
        assertFalse("she would read it aloud", "眯" in PromptBuilder.prompt(x, listOf(Expression("signature", "眯起眼睛")), listOf(user("你好")), ReplyLanguage.AUTO).system)
    }

    @Test
    fun `a chosen reply language replaces the default rule`() {
        val prompt = build(x, language = ReplyLanguage.TRADITIONAL_CHINESE)
        assertTrue("Always reply in Traditional Chinese" in prompt)
        assertFalse("language of the user's newest message" in prompt)
    }

    @Test
    fun `each prompt opens with her own name and forbids talk of the model behind her`() {
        val names = ids.map { id ->
            val name = persona(id).name
            val prompt = build(persona(id))
            assertTrue(prompt, prompt.startsWith("Your name is $name."))
            assertTrue("you are $name, an AI character" in prompt && "Never mention or discuss what AI model, company, developers, training or data is behind you" in prompt)
            assertTrue(name.endsWith(" 娘"))
            name
        }
        // Naming a model in the prompt makes a small one say it.
        val models = Regex("gemma|google|qwen|alibaba|minicpm|openai", RegexOption.IGNORE_CASE)
        listOf("hello", "講", "讲").forEach { assertFalse(models.containsMatchIn(build(x, it))) }
        assertEquals(9, names.toSet().size)
    }

    @Test
    fun `every persona answers in character, in three languages, with real tags only`() {
        val known = (Mood.entries + Gesture.entries).map { it.name.lowercase() }
        val said = mapOf(ReplyLanguage.ENGLISH to "hello", ReplyLanguage.TRADITIONAL_CHINESE to "講", ReplyLanguage.SIMPLIFIED_CHINESE to "讲")
        for (id in ids) {
            val persona = persona(id)
            for ((language, message) in said) {
                val examples = persona.examples.getValue(language)
                assertTrue("$id $language", examples.size >= 2)
                for ((asked, reply) in examples) {
                    assertTrue("$id: $reply", Regex("\\[(\\w+)]").findAll(reply).all { it.groupValues[1] in known })
                    val segments = ReplyParser().run { feed(reply) + finish() }
                    assertTrue("$id: $reply", segments.all { it.mood != null && '[' !in it.text })
                    assertEquals("$id: $reply", language == ReplyLanguage.ENGLISH, !isChinese(asked + reply))
                    said.values.forEach { assertEquals("only the language spoken", it == message, reply in build(persona, it)) }
                }
            }
            assertFalse("娘" in build(persona, "hello").lines().first())
        }
    }

    @Test
    fun `a persona file needs no examples`() {
        val bare = PersonaStore.parse("<!-- credit -->\nYou are Y, a test.\n")
        assertEquals("Y", bare.name)
        assertEquals("You are Y, a test.", bare.block)
        assertEquals("Z", Persona("Z 娘", "", emptyMap()).englishName)
        assertTrue(bare.examples.values.all { it.isEmpty() })
    }

    @Test
    fun `the reminder goes under the newest message only and names her and the language`() {
        val history = listOf(user("one"), her("[happy]Two."), user("three"))
        val sent = PromptBuilder.prompt(x, faces, history, ReplyLanguage.AUTO).messages
        assertEquals(history.dropLast(1), sent.dropLast(1))
        assertTrue(sent.last().text.startsWith("three\n\n(You are X:"))
        assertTrue("looks like English" in sent.last().text)
        assertTrue("只用繁體中文" in reminder(user("three"), language = ReplyLanguage.TRADITIONAL_CHINESE))
        assertTrue("Reply only in English." in reminder(user("你好"), language = ReplyLanguage.ENGLISH))
        assertEquals(emptyList<ChatMessage>(), PromptBuilder.prompt(x, faces, emptyList(), ReplyLanguage.AUTO).messages)
    }

    @Test
    fun `the language is read from the user's own words`() {
        fun detect(vararg texts: String) = PromptBuilder.detect(texts.map(::user))
        assertEquals(ReplyLanguage.ENGLISH, detect("你好", "Hi! Who are you?"))
        assertEquals(ReplyLanguage.SIMPLIFIED_CHINESE, detect("你是谁？"))
        assertEquals(ReplyLanguage.TRADITIONAL_CHINESE, detect("講個笑話"))
        assertEquals(ReplyLanguage.TRADITIONAL_CHINESE, detect("用Python寫"))
        assertEquals(ReplyLanguage.ENGLISH, detect("translate 你好 to English"))
        assertEquals("the same in both scripts, so the earlier message decides", ReplyLanguage.TRADITIONAL_CHINESE, detect("講個笑話", "你好"))
        assertEquals(ReplyLanguage.SIMPLIFIED_CHINESE, detect("你好"))
        assertEquals("nothing to read", ReplyLanguage.ENGLISH, detect("thanks", "😀 1"))
        assertEquals(ReplyLanguage.AUTO, detect("こんにちは"))
        assertEquals(ReplyLanguage.AUTO, detect("¿Qué tal?"))
    }

    @Test
    fun `her memory note is in the prompt only, in their language`() {
        val plain = PromptBuilder.prompt(x, faces, listOf(user("你好")), ReplyLanguage.SIMPLIFIED_CHINESE)
        val noted = PromptBuilder.prompt(x, faces, listOf(user("你好")), ReplyLanguage.SIMPLIFIED_CHINESE, "- 名字: 小林")
        assertEquals(plain.system + "\n\n# 你记得的关于用户的事（来自以前的聊天；如果两条矛盾，以后面的为准）\n- 名字: 小林", noted.system)
        assertEquals(plain.messages, noted.messages)
    }

    @Test
    fun `her memory note is also beside a question about the user`() {
        val asks = listOf(
            "What's my name?", "what is my cat called", "Which food do I hate?", "Do you remember my birthday?", "Who is my best friend?",
            "我叫什么名字？", "我的猫叫什么", "你还记得我的生日吗？", "我姐姐叫什麼？", "我在哪里长大的？", "你知道我讨厌吃什么吗？",
            "Do you still remember my name?", "Which day is my job interview?", "Where did I grow up?", "What am I allergic to?", "What animal scares me?", "Where do I want to travel?",
            "你还记得我叫什么名字吗？", "我对什么过敏？", "我的面试是星期几？", "你忘了我叫什么吗？", "你還記得我的貓嗎？",
        )
        val other = listOf(
            "What should I cook tonight?", "Do you like me?", "Can I tell you a secret?", "Why am I like this?", "How do I fall asleep faster?", "My cat is sleeping.", "What are you up to?",
            "我今晚该做什么菜？", "你喜欢我吗？", "我可以告诉你一个秘密吗？", "我回来啦！", "你在干嘛呢？", "我为什么总是这样？",
        )
        val hurt = listOf(
            "Does anyone even care about me?", "Am I a burden?", "Who would miss me?", "What's wrong with me?", "What am I even good for?", "Will everyone forget me?",
            "Would you remember me if I was gone?", "Who cares about me anyway?", "What is the point of my life?", "Why does nobody remember my birthday?",
            "有人在乎我吗？", "我是不是很没用？", "谁会在意我？", "我活着有什么意义？", "大家是不是都忘了我？", "我消失了谁会发现？", "有誰需要我嗎？", "我有什么用？",
        )
        for (text in hurt) assertFalse(text, PromptBuilder.asksAboutThemselves(text))
        for (text in asks) assertTrue(text, PromptBuilder.asksAboutThemselves(text))
        for (text in other) assertFalse(text, PromptBuilder.asksAboutThemselves(text))
        val sent = PromptBuilder.prompt(x, faces, listOf(user("What's my name?")), ReplyLanguage.ENGLISH, "- Name: Sam").messages.last().text
        assertTrue(sent, sent.startsWith("What's my name?\n\n(The user asks about something they told you before.") && "- Name: Sam)\n\n(You are X:" in sent)
    }

    @Test
    fun `history keeps the last 40 messages`() {
        val all = List(45) { ChatMessage(if (it % 2 == 0) Role.USER else Role.ASSISTANT, "$it") }
        assertEquals(all.drop(5), PromptBuilder.historyWindow(all))
        assertEquals(all.take(3), PromptBuilder.historyWindow(all.take(3)))
    }

    @Test
    fun `on-device history drops the oldest turns to fit and starts with the user`() {
        val all = List(39) { ChatMessage(if (it % 2 == 0) Role.USER else Role.ASSISTANT, "字".repeat(115)) } // 100 tokens each
        fun fit(tokens: Int) = LiteRtLmProvider.fitHistory("", all, tokens + 8)
        assertEquals(all, fit(3900))
        assertEquals(5, fit(599).size)
        assertEquals(5, fit(600).size) // the sixth would be her reply without its question
        assertEquals(Role.USER, fit(600).first().role)
        assertEquals(emptyList<ChatMessage>(), fit(99))
    }
}
