package org.synchz.focusgarden.core.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class ActiveSessionTest {

    private fun session(id: Long = 1) = ActiveSession(
        id = id,
        preset = FocusPreset.MINUTES_25,
        status = SessionStatus.RUNNING,
        accumulatedElapsedMillis = 0,
        lastResumeMillis = 10,
    )

    @Test
    fun sessionsWithTheSameValuesAreEqual() {
        assertEquals(session(), session())
    }

    @Test
    fun sessionsWithDifferentIdsAreNotEqual() {
        assertNotEquals(session(1), session(2))
    }

    @Test
    fun plannedMillisMatchesThePreset() {
        assertEquals(25 * 60_000L, session().plannedMillis)
    }
}
