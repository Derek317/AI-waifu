package dev.aichan.companion.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RingTest {
    @Test
    fun `the ring has no seam`() {
        assertEquals(0f, ringOffset(0, 9f, 9), 0f)
        assertEquals(1f, ringOffset(0, 8f, 9), 0f) // the first comes after the last
        assertEquals(-1f, ringOffset(8, 0f, 9), 0f)
        assertEquals(-1f, ringOffset(8, -9f, 9), 0f)
        for (step in -200..200) {
            val offsets = (0 until 9).map { ringOffset(it, step / 7f, 9) }
            assertTrue(offsets.all { it >= -4.5f && it < 4.5f })
            assertEquals(centred(step / 7f, 9), offsets.indices.minBy { kotlin.math.abs(offsets[it]) })
        }
    }

    @Test
    fun `turning forward moves everyone to the left`() {
        assertTrue(ringOffset(3, 2.2f, 9) < ringOffset(3, 2.1f, 9))
    }

    @Test
    fun `the way to an item is the short one`() {
        assertEquals(9f, positionOf(0, 8f, 9), 0f)
        assertEquals(-1f, positionOf(8, 0f, 9), 0f)
        assertEquals(21f, positionOf(3, 20f, 9), 0f)
    }

    @Test
    fun `only the one in the middle is large`() {
        assertEquals(1f, emphasis(0f), 0.001f)
        for (offset in listOf(1f, -1f, 3f)) assertEquals(0f, emphasis(offset), 0.001f)
        assertTrue(emphasis(0.3f) > emphasis(0.6f))
    }

    @Test
    fun `the drift is even, sets off gently and never jumps`() {
        assertEquals(1f, (1..375).sumOf { driftStep(8f, 5_000f).toDouble() }.toFloat(), 0.01f) // 3 s to the next one
        assertTrue(driftStep(8f, 100f) < driftStep(8f, 5_000f))
        assertTrue(driftStep(3_600_000f, 3_600_000f) < 0.02f) // an hour in the background
    }

    @Test
    fun `she rises, stays 1,5 seconds in the aura and leaves before her stage comes`() {
        assertEquals(CallFrame(0f, 0f, 0f, 0f, 0f), callFrame(0f))
        for (ms in listOf(CALL_RISE_MS, CALL_RISE_MS + 750, CALL_RISE_MS + 1500)) {
            assertEquals(CallFrame(1f, 0f, 1f, 1f, 0f), callFrame(ms.toFloat()))
        }
        assertEquals(CallFrame(1f, 1f, 0f, 1f, 0f), callFrame(CALL_GONE_MS.toFloat()))
        assertEquals(CallFrame(1f, 1f, 0f, 1f, 1f), callFrame(CALL_MS.toFloat()))
    }

    @Test
    fun `someone on the phone comes at once, anyone else after the licence and the download`() {
        assertEquals(Call.Coming("deepseek"), Call.None.next(CallEvent.Called("deepseek", installed = true)))
        val asking = Call.None.next(CallEvent.Called("kimi", installed = false))
        assertEquals(Call.Asking("kimi"), asking)
        assertEquals(Call.None, asking.next(CallEvent.Refused))
        val awaiting = asking.next(CallEvent.Accepted)
        assertEquals(awaiting, awaiting.next(CallEvent.Installed(setOf("deepseek"))))
        assertEquals(Call.Coming("kimi"), awaiting.next(CallEvent.Installed(setOf("deepseek", "kimi"))))
    }

    @Test
    fun `a call given up or failed leaves the page usable`() {
        val awaiting = Call.Awaiting("kimi")
        for (event in listOf(CallEvent.MovedAway, CallEvent.DownloadEnded)) assertEquals(Call.None, awaiting.next(event))
        assertEquals(Call.None, Call.Coming("kimi").next(CallEvent.Returned))
        assertEquals(awaiting, awaiting.next(CallEvent.Returned)) // back from another screen, still downloading
    }

    @Test
    fun `nothing stops her once she is coming`() {
        val coming = Call.Coming("kimi")
        for (event in listOf(CallEvent.Called("grok", true), CallEvent.MovedAway, CallEvent.Refused, CallEvent.DownloadEnded)) {
            assertEquals(coming, coming.next(event))
        }
    }
}
