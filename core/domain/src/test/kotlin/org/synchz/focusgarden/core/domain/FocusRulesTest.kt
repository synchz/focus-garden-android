package org.synchz.focusgarden.core.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FocusRulesTest {

    private val minute = 60_000L
    private val preset = FocusPreset.MINUTES_15
    private val planned = 15 * minute

    private fun running(at: Long = 1_000L) = FocusRules.start(id = 1, preset = preset, nowMillis = at)

    @Test
    fun startCreatesARunningSessionWithNothingElapsed() {
        val session = running(at = 5_000L)

        assertEquals(SessionStatus.RUNNING, session.status)
        assertEquals(0L, session.accumulatedElapsedMillis)
        assertEquals(5_000L, session.lastResumeMillis)
        assertEquals(planned, session.plannedMillis)
    }

    @Test
    fun remainingIsDerivedFromTheClockReading() {
        val session = running(at = 1_000L)

        assertEquals(planned, FocusRules.remainingMillis(session, 1_000L))
        assertEquals(planned - 7_345L, FocusRules.remainingMillis(session, 8_345L))
    }

    @Test
    fun remainingNeverGoesBelowZeroOrAboveThePlannedLength() {
        val session = running(at = 1_000L)

        assertEquals(0L, FocusRules.remainingMillis(session, 1_000L + planned + 99 * minute))
        assertEquals(planned, FocusRules.remainingMillis(session, 0L))
    }

    @Test
    fun pauseBanksElapsedTimeAndStopsTheCountdown() {
        val paused = FocusRules.pause(running(at = 0L), nowMillis = 4 * minute)!!

        assertEquals(SessionStatus.PAUSED, paused.status)
        assertEquals(4 * minute, paused.accumulatedElapsedMillis)
        assertEquals(planned - 4 * minute, FocusRules.remainingMillis(paused, 4 * minute))
        assertEquals(planned - 4 * minute, FocusRules.remainingMillis(paused, 400 * minute))
    }

    @Test
    fun pausedTimeIsNotCounted() {
        val paused = FocusRules.pause(running(at = 0L), nowMillis = 4 * minute)!!
        val resumed = FocusRules.resume(paused, nowMillis = 100 * minute)!!

        assertEquals(SessionStatus.RUNNING, resumed.status)
        assertEquals(planned - 4 * minute, FocusRules.remainingMillis(resumed, 100 * minute))
        assertEquals(planned - 5 * minute, FocusRules.remainingMillis(resumed, 101 * minute))
    }

    @Test
    fun aPausedSessionNeverExpires() {
        val paused = FocusRules.pause(running(at = 0L), nowMillis = minute)!!

        assertFalse(FocusRules.isExpired(paused, 10_000 * minute))
        assertNull(FocusRules.complete(paused, 10_000 * minute))
    }

    @Test
    fun pauseWhenAlreadyPausedIsRefused() {
        val paused = FocusRules.pause(running(), 2_000L)!!

        assertNull(FocusRules.pause(paused, 3_000L))
    }

    @Test
    fun resumeWhenRunningIsRefused() {
        assertNull(FocusRules.resume(running(), 2_000L))
    }

    @Test
    fun isExpiredOnlyAtOrAfterThePlannedLength() {
        val session = running(at = 0L)

        assertFalse(FocusRules.isExpired(session, planned - 1))
        assertTrue(FocusRules.isExpired(session, planned))
        assertTrue(FocusRules.isExpired(session, planned + 1))
    }

    @Test
    fun expiryIncludesTimeBankedBeforeAPause() {
        val paused = FocusRules.pause(running(at = 0L), 10 * minute)!!
        val resumed = FocusRules.resume(paused, 50 * minute)!!

        assertFalse(FocusRules.isExpired(resumed, 50 * minute + 4 * minute))
        assertTrue(FocusRules.isExpired(resumed, 50 * minute + 5 * minute))
    }

    @Test
    fun completeBeforeExpiryReturnsNull() {
        assertNull(FocusRules.complete(running(at = 0L), planned - 1))
    }

    @Test
    fun completeAtExpiryRecordsTheSessionWithItsPlannedLength() {
        val record = FocusRules.complete(running(at = 0L), planned)

        assertNotNull(record)
        assertEquals(CompletedSession(id = 1, preset = preset, focusedMillis = planned), record)
    }

    @Test
    fun aBackwardsClockReadingDoesNotAddOrRemoveTime() {
        val session = running(at = 10_000L)

        assertEquals(planned, FocusRules.remainingMillis(session, 5_000L))
    }

    @Test
    fun pauseJustBeforeTheDeadlineIsAllowed() {
        val paused = FocusRules.pause(running(at = 0L), planned - 1)

        assertNotNull(paused)
        assertEquals(1L, FocusRules.remainingMillis(paused!!, planned + 500 * minute))
    }

    @Test
    fun pauseAtTheDeadlineIsRefusedSoTheSessionCanBeCompleted() {
        val session = running(at = 0L)

        assertNull(FocusRules.pause(session, planned))
        assertNotNull(FocusRules.complete(session, planned))
    }

    @Test
    fun pauseAfterTheDeadlineIsRefused() {
        assertNull(FocusRules.pause(running(at = 0L), planned + 1))
        assertNull(FocusRules.pause(running(at = 0L), planned + 99 * minute))
    }

    @Test
    fun resumeOfAPausedSessionWithTimeLeftIsAllowedAtAnyLaterReading() {
        val paused = FocusRules.pause(running(at = 0L), planned - 1)!!

        assertNotNull(FocusRules.resume(paused, planned))
        assertNotNull(FocusRules.resume(paused, planned + 1_000 * minute))
    }

    @Test
    fun resumeOfAPausedSessionWithNoTimeLeftIsRefused() {
        val exhausted = ActiveSession(
            id = 1,
            preset = preset,
            status = SessionStatus.PAUSED,
            accumulatedElapsedMillis = planned,
            lastResumeMillis = 0L,
        )

        assertNull(FocusRules.resume(exhausted, planned))
        assertNull(FocusRules.resume(exhausted, planned + 1))
    }

    @Test
    fun resumeAtTheDeadlineOfARunningSessionIsRefused() {
        assertNull(FocusRules.resume(running(at = 0L), planned))
    }
}
