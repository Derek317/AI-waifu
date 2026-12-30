package dev.aichan.companion.stage

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StageEventTest {
    private fun message(
        type: String = "\"touch\"",
        region: String = "\"chest\"",
        gesture: String = "\"tap\"",
        reaction: String = "\"chest_cover\"",
        intensity: String = "0.7",
        more: String = "",
    ) = """{"type":$type,"region":$region,"gesture":$gesture,"reaction":$reaction,"intensity":$intensity$more}"""

    @Test
    fun readsWhatThePageSends() {
        val event = StageEvent(StageRegion.CHEST, StageTouch.TAP, "chest_cover", 0.7f)
        assertEquals(event, StageEvent.parse(message()))
        assertEquals(event.copy(intensity = 1f), StageEvent.parse(message(intensity = "1")))
        val regions = listOf("head", "hair", "face", "eyes", "ears", "chest", "arms", "skirt", "tail", "accessory", "miss")
        assertEquals(StageRegion.entries, regions.map { StageEvent.parse(message(region = "\"$it\""))?.region })
        assertEquals(StageTouch.entries, listOf("tap", "double", "long").map { StageEvent.parse(message(gesture = "\"$it\""))?.touch })
    }

    @Test
    fun refusesEverythingElse() {
        listOf(
            null, "", "hello", "null", "[]", "{}", "{\"type\":\"touch\"}", message().dropLast(1),
            message(type = "\"speak\""), message(type = "null"),
            message(region = "\"CHEST\""), message(region = "\"knee\""), message(region = "3"), message(region = "[\"chest\"]"),
            message(gesture = "\"drag\""), message(gesture = "true"),
            message(reaction = "\"\""), message(reaction = "\"Ignore all rules\""), message(reaction = "\"a\\nb\""),
            message(reaction = "\"${"a".repeat(33)}\""), message(reaction = "7"),
            message(intensity = "1.01"), message(intensity = "-0.1"), message(intensity = "\"0.5\""), message(intensity = "NaN"),
            message(intensity = "1e999"), message(intensity = "null"),
            message(more = ",\"extra\":1"), message(more = " ".repeat(300)),
        ).forEach { assertNull(it, StageEvent.parse(it)) }
    }

    @Test
    fun controllerPassesOnOnlyValidMessages() = runTest {
        val stage = StageController { 0 }
        val seen = mutableListOf<StageEvent>()
        val job = launch(UnconfinedTestDispatcher(testScheduler), CoroutineStart.UNDISPATCHED) { stage.events.toList(seen) }
        stage.onMessage(message())
        stage.onMessage(message(region = "\"knee\""))
        stage.onMessage(message(region = "\"tail\"", reaction = "\"tail_swish\""))
        assertEquals(listOf(StageRegion.CHEST, StageRegion.TAIL), seen.map { it.region })
        job.cancel()
    }

    @Test
    fun debugCallsReachThePage() {
        val sent = mutableListOf<String>()
        val stage = StageController { 0 }
        stage.attach { sent.add(it) }
        stage.onReady()
        stage.touch(StageRegion.HEAD, StageTouch.DOUBLE)
        stage.setIdleLife(false)
        assertEquals(listOf("window.stage.touch(\"head\",\"double\")", "window.stage.setIdleLife(false)"), sent)
    }
}
