package dev.aichan.companion.stage

import org.junit.Assert.assertEquals
import org.junit.Test

class CrashLimitTest {
    private fun givesUp(vararg times: Long) =
        tooManyCrashes(times.fold(emptyList()) { earlier, now -> recentCrashes(earlier, now) })

    @Test
    fun `the fourth crash within a minute is one too many`() {
        assertEquals(false, givesUp(0, 1_000, 2_000))
        assertEquals(true, givesUp(0, 1_000, 2_000, 59_999))
        assertEquals(false, givesUp(0, 1_000, 2_000, 60_000))
    }
}
