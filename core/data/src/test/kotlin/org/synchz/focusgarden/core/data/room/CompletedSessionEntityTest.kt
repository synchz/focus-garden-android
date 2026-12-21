package org.synchz.focusgarden.core.data.room

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Reading a stored completed row. A row that cannot describe a completed session is unreadable
 * (null), so the repository counts it in `unreadableCompletedCount` instead of dropping it silently.
 */
class CompletedSessionEntityTest {

    private val valid = CompletedSessionEntity(
        sessionId = 7L,
        preset = 25,
        plannedMillis = 25 * 60_000L,
        focusedMillis = 25 * 60_000L,
        startedAtEpochMillis = 1_000L,
        recordedAtEpochMillis = 1_501_000L,
        recordedLocalDate = "2026-12-21",
        recordedZoneId = "Europe/Berlin",
    )

    @Test
    fun aValidRowIsRead() {
        val record = valid.toDomainOrNull()
        assertNotNull(record)
        assertEquals(7L, record!!.id)
        assertEquals(25 * 60_000L, record.focusedMillis)
        assertEquals(LocalDate.of(2026, 12, 21), record.recordedLocalDate)
    }

    @Test
    fun zeroFocusedTimeIsUnreadable() {
        assertNull(valid.copy(focusedMillis = 0L).toDomainOrNull())
    }

    @Test
    fun negativeFocusedTimeIsUnreadable() {
        assertNull(valid.copy(focusedMillis = -1L).toDomainOrNull())
    }

    @Test
    fun theSmallestPositiveFocusedTimeIsRead() {
        assertNotNull(valid.copy(focusedMillis = 1L).toDomainOrNull())
    }

    @Test
    fun otherDamagedRowsStayUnreadable() {
        assertNull(valid.copy(sessionId = 0L).toDomainOrNull())
        assertNull(valid.copy(plannedMillis = 0L).toDomainOrNull())
        assertNull(valid.copy(preset = 0).toDomainOrNull())
        assertNull(valid.copy(recordedLocalDate = "21/12/2026").toDomainOrNull())
    }

    @Test
    fun aRoundTripKeepsTheRecord() {
        val record = valid.toDomainOrNull()!!
        assertEquals(valid, CompletedSessionEntity.from(record))
    }
}
