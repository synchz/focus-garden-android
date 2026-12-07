package org.synchz.focusgarden.core.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RestoreTimingTest {

    private val minute = 60_000L
    private val stored = ResumeAnchor(
        elapsedRealtimeMillis = 1_000_000L,
        wallClockMillis = 1_700_000_000_000L,
        bootId = 7L,
    )
    private val running = ActiveSession(
        id = 1,
        preset = FocusPreset.MINUTES_25,
        status = SessionStatus.RUNNING,
        accumulatedElapsedMillis = 2 * minute,
        lastResumeMillis = stored.elapsedRealtimeMillis,
    )

    @Test
    fun sameBootUsesTheMonotonicDelta() {
        val delta = RestoreTiming.runningMillisSince(
            stored, nowElapsedMillis = 1_000_000L + 5 * minute,
            nowWallMillis = stored.wallClockMillis + 99 * minute, nowBootId = 7L,
        )
        assertEquals(5 * minute, delta)
    }

    @Test
    fun rebootUsesTheWallClockDelta() {
        val delta = RestoreTiming.runningMillisSince(
            stored, nowElapsedMillis = 30_000L,
            nowWallMillis = stored.wallClockMillis + 4 * minute, nowBootId = 8L,
        )
        assertEquals(4 * minute, delta)
    }

    @Test
    fun rebootIsDetectedByBootIdEvenWhenTheMonotonicReadingIsHigher() {
        val sameBoot = RestoreTiming.isSameBoot(stored, nowElapsedMillis = 9_000_000L, nowBootId = 8L)
        assertFalse(sameBoot)
    }

    @Test
    fun rebootFallsBackToLowerMonotonicReadingWhenBootIdIsUnknown() {
        val noId = stored.copy(bootId = null)
        assertFalse(RestoreTiming.isSameBoot(noId, nowElapsedMillis = 10L, nowBootId = null))
        assertTrue(RestoreTiming.isSameBoot(noId, nowElapsedMillis = 1_000_000L, nowBootId = null))
        assertTrue(RestoreTiming.isSameBoot(stored, nowElapsedMillis = 1_000_001L, nowBootId = null))
        assertFalse(RestoreTiming.isSameBoot(stored, nowElapsedMillis = 5L, nowBootId = null))
    }

    @Test
    fun wallClockSetBackwardsAfterRebootGivesZeroNotNegative() {
        val delta = RestoreTiming.runningMillisSince(
            stored, nowElapsedMillis = 100L,
            nowWallMillis = stored.wallClockMillis - 10 * minute, nowBootId = 8L,
        )
        assertEquals(0L, delta)
    }

    @Test
    fun runningSessionBanksTheDeltaAndRestartsCounting() {
        val restored = RestoreTiming.restore(
            running, stored, nowElapsedMillis = 1_000_000L + 3 * minute,
            nowWallMillis = stored.wallClockMillis + 3 * minute, nowBootId = 7L,
        )
        assertEquals(5 * minute, restored.accumulatedElapsedMillis)
        assertEquals(1_000_000L + 3 * minute, restored.lastResumeMillis)
        assertEquals(
            20 * minute,
            FocusRules.remainingMillis(restored, restored.lastResumeMillis),
        )
    }

    @Test
    fun runningSessionAfterRebootBanksTheWallClockDelta() {
        val restored = RestoreTiming.restore(
            running, stored, nowElapsedMillis = 2_000L,
            nowWallMillis = stored.wallClockMillis + 10 * minute, nowBootId = 8L,
        )
        assertEquals(12 * minute, restored.accumulatedElapsedMillis)
        assertEquals(13 * minute, FocusRules.remainingMillis(restored, 2_000L))
    }

    @Test
    fun pausedSessionAccumulatesNothingWhileDead() {
        val paused = running.copy(status = SessionStatus.PAUSED)
        val restored = RestoreTiming.restore(
            paused, stored, nowElapsedMillis = 1_000_000L + 60 * minute,
            nowWallMillis = stored.wallClockMillis + 60 * minute, nowBootId = 7L,
        )
        assertEquals(paused, restored)
        assertEquals(23 * minute, FocusRules.remainingMillis(restored, 5_000_000L))
    }

    @Test
    fun expiredSessionIsCappedAtItsPlannedLengthAndIsComplete() {
        val restored = RestoreTiming.restore(
            running, stored, nowElapsedMillis = 1_000_000L + 90 * minute,
            nowWallMillis = stored.wallClockMillis + 90 * minute, nowBootId = 7L,
        )
        assertEquals(running.plannedMillis, restored.accumulatedElapsedMillis)
        assertTrue(FocusRules.isExpired(restored, restored.lastResumeMillis))
    }
}
