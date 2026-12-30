package dev.aichan.companion.stage

import java.io.File
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StageTest {
    private var now = 0L
    private val stage = StageController { now }
    private val sent = mutableListOf<String>()

    private val page: (String) -> Unit = { sent.add(it) }

    private fun open() {
        stage.attach(page)
        stage.onReady()
    }

    @Test
    fun argumentsAreEncodedAsJson() {
        open()
        stage.speak("a\"b\\c\n');alert(1)//", 100, floatArrayOf(0.5f, Float.NaN), 50)
        stage.setExpression("'x'")
        assertEquals(
            listOf(
                """window.stage.speak("a\"b\\c\n');alert(1)//",100,[0.5,0.0],50)""",
                """window.stage.setExpression("'x'")""",
            ),
            sent,
        )
    }

    @Test
    fun callsWaitForThePageAndOnlyTheLatestOfEachKindSurvives() {
        stage.setState("idle")
        stage.setState("thinking")
        stage.load("u")
        stage.speak("old", 1000, floatArrayOf(), 50)
        now = 2000 // the speech is over before the page is ready
        stage.gesture("nod")
        stage.attach { sent.add(it) }
        assertEquals(emptyList<String>(), sent)
        stage.onReady()
        assertEquals(
            listOf("""window.stage.load("u")""", """window.stage.setState("thinking")""", """window.stage.gesture("nod")"""),
            sent,
        )
    }

    @Test
    fun aNewPageGetsTheCharacterStateAndExpressionAgain() {
        open()
        stage.load("u")
        stage.setExpression("shy")
        stage.setState("happy") // a state change drops the expression
        stage.setExpression("smug")
        stage.setState("happy")
        stage.detach(page)
        sent.clear()
        stage.speak("a", 100, floatArrayOf(), 50)
        stage.stopSpeaking()
        open()
        assertEquals(
            listOf(
                """window.stage.load("u")""",
                """window.stage.setState("happy")""",
                """window.stage.setExpression("smug")""",
                "window.stage.stopSpeaking()",
            ),
            sent,
        )
    }

    @Test
    fun aStateChangeBeforeThePageIsReadyDropsTheOlderExpression() {
        stage.setExpression("shy")
        stage.setState("happy")
        open()
        assertEquals(listOf("""window.stage.setState("happy")"""), sent)
    }

    @Test
    fun releasingAnOldViewLeavesTheNewOneAttached() {
        open()
        stage.detach { }
        stage.gesture("nod")
        assertEquals(listOf("""window.stage.gesture("nod")"""), sent)
    }

    @Test
    fun readsTheBundledPack() {
        val pack = CharacterPacks.parse(File("src/main/assets/characters/deepseek/live2d/pack.json").readText())!!
        assertEquals("deepseek", pack.id)
        assertEquals("#356CAE", pack.accent)
        assertEquals(listOf("signature", "listen"), pack.expressions.map { it.id })
        assertEquals("会心", pack.expressions[0].nameZh)
        assertEquals("蓝鲸女仆", pack.text(Locale.SIMPLIFIED_CHINESE).tagline)
        assertEquals("藍鯨女僕", pack.text(Locale.forLanguageTag("zh-HK")).tagline)
        assertEquals("Whale maid", pack.text(Locale.FRANCE).tagline)
    }

    @Test
    fun aPackWithoutASignatureFaceUsesItsFirst() {
        val pack = CharacterPacks.parse("""{"id":"astra","expressions":[{"id":"poise","description":"calm"},{"id":"listen"}]}""")!!
        assertEquals(listOf("signature" to "calm", "listen" to ""), pack.expressions.map { it.id to it.description })
    }

    @Test
    fun aBrokenPackIsNull() {
        assertNull(CharacterPacks.parse("{\"accent\":"))
        assertNull(CharacterPacks.parse("{}"))
    }
}
