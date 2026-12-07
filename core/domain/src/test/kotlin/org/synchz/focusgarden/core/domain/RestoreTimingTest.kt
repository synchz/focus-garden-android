package org.synchz.focusgarden.core.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The reboot policy: the monotonic clock is used only when the same boot is confirmed. Anything
 * else interrupts the session. There is no wall clock input at all, so no test here can show the
 * wall clock contributing to focus time.
 */
class RestoreTimingTest {

    private val minute = 60_000L
    private val stored = ResumeAnchor(elapsedRealtimeMillis = 1_000_000L, bootId = 7L)
    private val running = ActiveSession(
        id = 1,
        preset = FocusPreset.MINUTES_25,
        status = SessionStatus.RUNNING,
        accumulatedElapsedMillis = 2 * minute,
        lastResumeMillis = stored.elapsedRealtimeMillis,
        startedAtEpochMillis = 123L,
    )
    private val paused = running.copy(status = SessionStatus.PAUSED)

    private fun restore(session: ActiveSession, now: Long, bootId: Long?, anchor: ResumeAnchor = stored) =
        RestoreTiming.restore(session, anchor, now, bootId)

    private fun interrupted(result: RestoreResult): InterruptionReason =
        (result as RestoreResult.Interrupted).reason

    @Test
    fun confirmedSameBootBanksTheMonotonicDeltaAndRestartsCounting() {
        val now = 1_000_000L + 3 * minute
        val restored = (restore(running, now, bootId = 7L) as RestoreResult.Restored).session
        assertEquals(5 * minute, restored.accumulatedElapsedMillis)
        assertEquals(now, restored.lastResumeMillis)
        assertEquals(20 * minute, FocusRules.remainingMillis(restored, now))
        assertEquals(123L, restored.startedAtEpochMillis)
    }

    @Test
    fun rebootWithARunningSessionInterruptsEvenWhenUptimeIsHigher() {
        val result = restore(running, now = 9_000_000L, bootId = 8L)
        assertEquals(InterruptionReason.BOOT_CHANGED, interrupted(result))
    }

    @Test
    fun rebootWithARunningSessionInterruptsWhenUptimeIsLower() {
        val result = restore(running, now = 30_000L, bootId = 8L)
        assertEquals(InterruptionReason.BOOT_CHANGED, interrupted(result))
    }

    @Test
    fun rebootWithAPausedSessionInterruptsToo() {
        assertEquals(
            InterruptionReason.BOOT_CHANGED,
            interrupted(restore(paused, now = 9_000_000L, bootId = 8L)),
        )
    }

    @Test
    fun unknownCurrentBootIdWithHigherUptimeIsNotConfirmedSoItInterrupts() {
        val result = restore(running, now = 1_000_000L + 60 * minute, bootId = null)
        assertEquals(InterruptionReason.BOOT_UNCONFIRMED, interrupted(result))
    }

    @Test
    fun unknownCurrentBootIdWithLowerUptimeInterrupts() {
        val result = restore(running, now = 500L, bootId = null)
        assertEquals(InterruptionReason.BOOT_UNCONFIRMED, interrupted(result))
    }

    @Test
    fun unknownStoredBootIdInterruptsWhateverTheUptime() {
        val noId = stored.copy(bootId = null)
        assertEquals(
            InterruptionReason.BOOT_UNCONFIRMED,
            interrupted(restore(running, now = 1_000_000L + minute, bootId = 7L, anchor = noId)),
        )
        assertEquals(
            InterruptionReason.BOOT_UNCONFIRMED,
            interrupted(restore(running, now = 5L, bootId = null, anchor = noId)),
        )
    }

    @Test
    fun aLowerMonotonicReadingInTheSameBootCountInterrupts() {
        val result = restore(running, now = 999_999L, bootId = 7L)
        assertEquals(InterruptionReason.CLOCK_BEHIND_STORED, interrupted(result))
    }

    @Test
    fun anUnknownBootNeverGivesCredit() {
        // No input can make an unconfirmed boot produce a session with banked time.
        for (now in listOf(0L, 999_999L, 1_000_000L, 1_000_001L, 1_000_000L + 99 * minute)) {
            for (id in listOf<Long?>(null, 8L)) {
                assertTrue(restore(running, now, id) is RestoreResult.Interrupted)
                assertTrue(restore(paused, now, id) is RestoreResult.Interrupted)
            }
        }
    }

    @Test
    fun pausedSessionAccumulatesNothingWhileDeadInTheSameBoot() {
        val restored = restore(paused, now = 1_000_000L + 60 * minute, bootId = 7L)
        assertEquals(RestoreResult.Restored(paused), restored)
        assertEquals(23 * minute, FocusRules.remainingMillis(paused, 5_000_000L))
    }

    @Test
    fun expiredSessionIsCappedAtItsPlannedLengthAndIsComplete() {
        val now = 1_000_000L + 90 * minute
        val restored = (restore(running, now, bootId = 7L) as RestoreResult.Restored).session
        assertEquals(running.plannedMillis, restored.accumulatedElapsedMillis)
        assertTrue(FocusRules.isExpired(restored, restored.lastResumeMillis))
    }

    @Test
    fun sameBootCheckMatchesTheDecision() {
        assertTrue(RestoreTiming.isConfirmedSameBoot(stored, 1_000_000L, 7L))
        assertFalse(RestoreTiming.isConfirmedSameBoot(stored, 999_999L, 7L))
        assertFalse(RestoreTiming.isConfirmedSameBoot(stored, 2_000_000L, 8L))
        assertFalse(RestoreTiming.isConfirmedSameBoot(stored, 2_000_000L, null))
        assertFalse(RestoreTiming.isConfirmedSameBoot(stored.copy(bootId = null), 2_000_000L, 7L))
    }

    @Test
    fun restoringTwiceDoesNotCountTheSameTimeTwice() {
        val first = (restore(running, 1_000_000L + 3 * minute, 7L) as RestoreResult.Restored).session
        val secondAnchor = ResumeAnchor(first.lastResumeMillis, 7L)
        val second = RestoreTiming.restore(first, secondAnchor, first.lastResumeMillis + 2 * minute, 7L)
        val session = (second as RestoreResult.Restored).session
        assertEquals(7 * minute, session.accumulatedElapsedMillis)
    }
}
