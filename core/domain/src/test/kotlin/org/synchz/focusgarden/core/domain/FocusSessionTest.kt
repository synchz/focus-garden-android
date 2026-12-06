package org.synchz.focusgarden.core.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class FocusSessionTest {

    @Test
    fun sessionsWithTheSameValuesAreEqual() {
        val a = FocusSession(id = 1, preset = FocusPreset.MINUTES_25, startedAtElapsedMillis = 10)
        val b = FocusSession(id = 1, preset = FocusPreset.MINUTES_25, startedAtElapsedMillis = 10)
        assertEquals(a, b)
    }

    @Test
    fun sessionsWithDifferentIdsAreNotEqual() {
        val a = FocusSession(id = 1, preset = FocusPreset.MINUTES_25, startedAtElapsedMillis = 10)
        assertNotEquals(a, a.copy(id = 2))
    }
}
