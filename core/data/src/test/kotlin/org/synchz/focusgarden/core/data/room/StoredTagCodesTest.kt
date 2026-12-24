package org.synchz.focusgarden.core.data.room

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.synchz.focusgarden.core.domain.ActiveSession
import org.synchz.focusgarden.core.domain.CompletedSession
import org.synchz.focusgarden.core.domain.FocusPreset
import org.synchz.focusgarden.core.domain.FocusTag
import org.synchz.focusgarden.core.domain.SessionStatus

/** The stored tag codes and how entities carry the tag. Codes are on disk: they never change. */
class StoredTagCodesTest {

    @Test
    fun tagCodesAreStable() {
        assertEquals(
            mapOf(
                FocusTag.GENERAL to 1,
                FocusTag.DEEP_WORK to 2,
                FocusTag.STUDY to 3,
                FocusTag.READING to 4,
                FocusTag.CREATIVE to 5,
            ),
            FocusTag.entries.associateWith(StoredCodes::tagCode),
        )
        assertEquals(1, StoredCodes.TAG_GENERAL)
    }

    @Test
    fun everyTagRoundTrips() {
        FocusTag.entries.forEach { assertEquals(it, StoredCodes.tagOf(StoredCodes.tagCode(it))) }
    }

    @Test
    fun unknownTagCodesReadAsGeneral() {
        listOf(StoredCodes.UNKNOWN, 6, 99, -1, Int.MAX_VALUE).forEach {
            assertEquals(FocusTag.GENERAL, StoredCodes.tagOf(it))
        }
    }

    private val completedRow = CompletedSessionEntity(
        sessionId = 3L,
        preset = 25,
        plannedMillis = 25 * 60_000L,
        focusedMillis = 25 * 60_000L,
        startedAtEpochMillis = 1L,
        recordedAtEpochMillis = 2L,
        recordedLocalDate = "2026-12-21",
        recordedZoneId = "UTC",
    )

    @Test
    fun aCompletedRowWithoutATagValueIsGeneral() {
        assertEquals(StoredCodes.TAG_GENERAL, completedRow.tag)
        assertEquals(FocusTag.GENERAL, completedRow.toDomainOrNull()!!.tag)
    }

    @Test
    fun completedRowsCarryEveryTag() {
        FocusTag.entries.forEach { tag ->
            val record = CompletedSession(3L, FocusPreset.MINUTES_25, 25 * 60_000L, tag = tag)
            assertEquals(tag, CompletedSessionEntity.from(record).toDomainOrNull()!!.tag)
        }
    }

    @Test
    fun anUnknownTagDoesNotMakeACompletedRowUnreadable() {
        val record = completedRow.copy(tag = 42).toDomainOrNull()
        assertNotNull(record)
        assertEquals(FocusTag.GENERAL, record!!.tag)
    }

    private fun active(tag: FocusTag) = ActiveSession(
        id = 4L,
        preset = FocusPreset.MINUTES_15,
        status = SessionStatus.PAUSED,
        accumulatedElapsedMillis = 60_000L,
        lastResumeMillis = 10L,
        startedAtEpochMillis = 5L,
        tag = tag,
    )

    @Test
    fun activeRowsCarryEveryTag() {
        FocusTag.entries.forEach { tag ->
            val row = ActiveSessionEntity.from(active(tag), bootId = 1L)
            assertEquals(StoredCodes.tagCode(tag), row.tag)
            assertEquals(active(tag), row.toDomainOrNull())
        }
    }

    @Test
    fun anUnknownTagDoesNotMakeAnActiveRowUnreadable() {
        val row = ActiveSessionEntity.from(active(FocusTag.STUDY), bootId = 1L).copy(tag = 0)
        assertEquals(active(FocusTag.GENERAL), row.toDomainOrNull())
    }
}
