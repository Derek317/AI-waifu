package dev.aichan.companion.pet

import dev.aichan.companion.core.state.CompanionState
import dev.aichan.companion.core.state.CompanionState.HAPPY
import dev.aichan.companion.core.state.CompanionState.IDLE
import dev.aichan.companion.core.state.CompanionState.LISTENING
import dev.aichan.companion.core.state.CompanionState.OOPS
import dev.aichan.companion.core.state.CompanionState.SLEEPING
import dev.aichan.companion.core.state.CompanionState.SPEAKING
import dev.aichan.companion.core.state.CompanionState.THINKING
import dev.aichan.companion.stage.CharacterCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PoseMapTest {
    private val all = setOf(
        "idle", "idle-2", "idle-3", "idle-blink", "listening", "thinking", "deepthink", "happy", "proud",
        "oops", "sleeping", "greet_morning", "edge_left", "edge_right", "edge_left_peek", "edge_right_peek",
    )

    private fun pick(
        state: CompanionState,
        tick: Int = 0,
        edge: Edge? = null,
        poses: Set<String> = all,
        greet: Boolean = false,
        hour: Int = 9,
    ) = PoseMap.pick(state, hour, tick, edge, poses, greet)

    @Test
    fun everyState() {
        assertEquals(
            listOf("idle", "listening", "thinking", "happy", "happy", "oops", "sleeping"),
            CompanionState.entries.map { pick(it) },
        )
        assertEquals("deepthink", pick(THINKING, tick = 20))
        assertEquals("proud", pick(HAPPY, tick = 3))
        assertEquals("happy", pick(SPEAKING, tick = 100))
    }

    @Test
    fun idleCyclesAndBlinks() {
        assertEquals(listOf("idle", "idle-2", "idle-3", "idle"), listOf(0, 8, 16, 24).map { pick(IDLE, it) })
        assertEquals("idle-blink", pick(IDLE, 5))
        assertEquals("idle-2", pick(IDLE, 13)) // no blink on another picture
    }

    @Test
    fun fallbacks() {
        val idleOnly = setOf("idle")
        CompanionState.entries.forEach { assertEquals("idle", pick(it, tick = 99, edge = Edge.LEFT, poses = idleOnly)) }
        assertEquals("happy", pick(HAPPY, tick = 3, poses = setOf("happy")))
        assertEquals("thinking", pick(THINKING, tick = 30, poses = setOf("idle", "thinking")))
        assertEquals("a", pick(OOPS, poses = setOf("b", "a")))
    }

    @Test
    fun everyRealPackHasAPictureForEveryState() {
        val packs = CharacterCatalog.parse(File("src/main/assets/catalog/character-packs.json").readText())
        assertEquals(9, packs.size)
        for (pack in packs) {
            val poses = pack.sources.flatMap { it.files }.map { it.to }
                .filter { it.startsWith("chibi/") && it.endsWith(".webp") }
                .map { it.removePrefix("chibi/").removeSuffix(".webp") }.toSet()
            for (state in CompanionState.entries - IDLE) {
                val pose = pick(state, poses = poses)
                assertTrue("${pack.id} $state: $pose", pose in poses && !pose.startsWith("idle"))
            }
            if (pack.id == "claude") {
                assertEquals(listOf("happy-2", "happy-2", "sleeping-2"), listOf(SPEAKING, HAPPY, SLEEPING).map { pick(it, poses = poses) })
            }
        }
    }

    @Test
    fun edgePosesOnlyWhenIdleForAWhile() {
        assertEquals("idle", pick(IDLE, 0, Edge.LEFT))
        assertEquals("edge_left", pick(IDLE, 60, Edge.LEFT))
        assertEquals("edge_right", pick(IDLE, 60, Edge.RIGHT))
        assertEquals("edge_left_peek", pick(IDLE, 77, Edge.LEFT))
        assertEquals("edge_right_peek", pick(IDLE, 77, Edge.RIGHT))
        listOf(LISTENING, THINKING, SPEAKING, HAPPY, OOPS, SLEEPING).forEach {
            assertEquals(pick(it, 99), pick(it, 99, Edge.LEFT))
        }
    }

    @Test
    fun greetsByTimeOfDay() {
        assertEquals("greet_morning", pick(IDLE, greet = true))
        assertEquals("idle", pick(IDLE, tick = PoseMap.GREET_FOR + 1, greet = true))
        assertEquals("idle", pick(IDLE, greet = true, hour = 20)) // no evening picture here
        assertEquals("listening", pick(LISTENING, greet = true))
        assertEquals(
            listOf("night", "dawn", "morning", "noon", "afternoon", "evening", "night"),
            listOf(0, 2, 5, 11, 14, 18, 23).map { PoseMap.slot(it) },
        )
    }
}
