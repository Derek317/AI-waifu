package dev.aichan.companion.pet

import org.junit.Assert.assertEquals
import org.junit.Test

class PetGeometryTest {
    private val area = Area(left = 10, top = 50, right = 1010, bottom = 2050)

    @Test
    fun clampsInside() {
        assertEquals(10, area.clampX(-500, 100))
        assertEquals(910, area.clampX(5000, 100))
        assertEquals(50, area.clampY(0, 100))
        assertEquals(1950, area.clampY(5000, 100))
        assertEquals(10, area.clampX(300, 4000)) // bigger than the screen
    }

    @Test
    fun snapsToTheNearerEdge() {
        assertEquals(Edge.LEFT, area.nearestEdge(459, 100))
        assertEquals(Edge.RIGHT, area.nearestEdge(460, 100))
        assertEquals(10, area.dockedX(Edge.LEFT, 100))
        assertEquals(910, area.dockedX(Edge.RIGHT, 100))
    }

    @Test
    fun heightSurvivesRotation() {
        val fraction = area.yFraction(1000, 100)
        assertEquals(1000, area.yAt(fraction, 100))
        assertEquals(450, Area(0, 0, 2000, 1000).yAt(0.5f, 100))
        assertEquals(0f, Area(0, 0, 100, 50).yFraction(10, 100), 0f)
    }

    @Test
    fun bubbleTakesTheSideWithRoom() {
        assertEquals(110, area.bubbleX(10, 100, 300))
        assertEquals(610, area.bubbleX(910, 100, 300))
        assertEquals(10, Area(10, 0, 400, 100).bubbleX(300, 100, 350))
    }
}
