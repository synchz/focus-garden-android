package org.synchz.focusgarden.core.domain

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoryFilterTest {

    private val today = LocalDate.of(2026, 12, 21)

    private fun entry(id: Long, date: LocalDate?, tag: FocusTag = FocusTag.GENERAL) = HistoryEntry(
        sessionId = id,
        preset = FocusPreset.MINUTES_25,
        focusedMillis = 25 * 60_000L,
        startedAtEpochMillis = null,
        recordedAtEpochMillis = null,
        recordedLocalDate = date,
        tag = tag,
    )

    private fun ids(entries: List<HistoryEntry>, filter: HistoryFilter, on: LocalDate = today) =
        HistoryRules.filter(entries, filter, on).map { it.sessionId }

    @Test
    fun theDefaultFilterKeepsEverything() {
        val entries = listOf(entry(1, today), entry(2, null), entry(3, today.minusDays(400)))
        assertTrue(HistoryFilter().isUnfiltered)
        assertEquals(listOf(1L, 2L, 3L), ids(entries, HistoryFilter()))
    }

    @Test
    fun sevenDaysHoldTodayAndTheSixDaysBefore() {
        val window = HistoryDateWindow.LAST_7_DAYS
        assertTrue(window.contains(today, today))
        assertTrue(window.contains(today.minusDays(6), today))
        assertFalse(window.contains(today.minusDays(7), today))
    }

    @Test
    fun thirtyDaysHoldTodayAndTheTwentyNineDaysBefore() {
        val window = HistoryDateWindow.LAST_30_DAYS
        assertTrue(window.contains(today.minusDays(29), today))
        assertFalse(window.contains(today.minusDays(30), today))
    }

    @Test
    fun undatedRecordsAreOnlyInAll() {
        assertFalse(HistoryDateWindow.LAST_7_DAYS.contains(null, today))
        assertFalse(HistoryDateWindow.LAST_30_DAYS.contains(null, today))
        assertTrue(HistoryDateWindow.ALL.contains(null, today))
    }

    @Test
    fun recordsDatedAfterTodayAreOnlyInAll() {
        val tomorrow = today.plusDays(1)
        assertFalse(HistoryDateWindow.LAST_7_DAYS.contains(tomorrow, today))
        assertFalse(HistoryDateWindow.LAST_30_DAYS.contains(tomorrow, today))
        assertTrue(HistoryDateWindow.ALL.contains(tomorrow, today))
    }

    @Test
    fun aWindowAcrossTheYearBoundaryUsesCalendarDays() {
        val jan3 = LocalDate.of(2027, 1, 3)
        assertTrue(HistoryDateWindow.LAST_7_DAYS.contains(LocalDate.of(2026, 12, 28), jan3))
        assertFalse(HistoryDateWindow.LAST_7_DAYS.contains(LocalDate.of(2026, 12, 27), jan3))
    }

    @Test
    fun aTagFilterKeepsOnlyThatTag() {
        val entries = listOf(
            entry(1, today, FocusTag.STUDY),
            entry(2, today, FocusTag.READING),
            entry(3, today, FocusTag.STUDY),
            entry(4, today),
        )
        assertEquals(listOf(1L, 3L), ids(entries, HistoryFilter(tag = FocusTag.STUDY)))
        assertEquals(listOf(4L), ids(entries, HistoryFilter(tag = FocusTag.GENERAL)))
        assertEquals(emptyList<Long>(), ids(entries, HistoryFilter(tag = FocusTag.CREATIVE)))
    }

    @Test
    fun windowAndTagCombine() {
        val entries = listOf(
            entry(1, today, FocusTag.DEEP_WORK),
            entry(2, today.minusDays(10), FocusTag.DEEP_WORK),
            entry(3, today, FocusTag.CREATIVE),
            entry(4, null, FocusTag.DEEP_WORK),
            entry(5, today.minusDays(40), FocusTag.DEEP_WORK),
        )
        val deep = FocusTag.DEEP_WORK
        assertEquals(listOf(1L), ids(entries, HistoryFilter(HistoryDateWindow.LAST_7_DAYS, deep)))
        assertEquals(listOf(1L, 2L), ids(entries, HistoryFilter(HistoryDateWindow.LAST_30_DAYS, deep)))
        assertEquals(listOf(1L, 2L, 4L, 5L), ids(entries, HistoryFilter(HistoryDateWindow.ALL, deep)))
        assertEquals(listOf(1L, 3L), ids(entries, HistoryFilter(HistoryDateWindow.LAST_7_DAYS)))
        assertFalse(HistoryFilter(HistoryDateWindow.LAST_7_DAYS).isUnfiltered)
        assertFalse(HistoryFilter(tag = deep).isUnfiltered)
    }

    @Test
    fun filteringKeepsTheNewestFirstOrderOfDerive() {
        val sessions = listOf(
            CompletedSession(1, FocusPreset.MINUTES_25, 25 * 60_000L, recordedAtEpochMillis = 10L,
                recordedLocalDate = today.minusDays(1), tag = FocusTag.STUDY),
            CompletedSession(2, FocusPreset.MINUTES_25, 25 * 60_000L, recordedAtEpochMillis = 30L,
                recordedLocalDate = today, tag = FocusTag.STUDY),
            CompletedSession(3, FocusPreset.MINUTES_25, 25 * 60_000L, recordedAtEpochMillis = 20L,
                recordedLocalDate = today, tag = FocusTag.READING),
        )
        val entries = HistoryRules.derive(sessions, today).sessions
        assertEquals(listOf(2L, 3L, 1L), entries.map { it.sessionId })
        assertEquals(listOf(2L, 1L), ids(entries, HistoryFilter(tag = FocusTag.STUDY)))
    }

    @Test
    fun deriveCarriesTheTagIntoEachEntry() {
        val sessions = listOf(
            CompletedSession(1, FocusPreset.MINUTES_25, 25 * 60_000L, recordedLocalDate = today, tag = FocusTag.CREATIVE),
            CompletedSession(2, FocusPreset.MINUTES_25, 25 * 60_000L, recordedLocalDate = today),
        )
        val tags = HistoryRules.derive(sessions, today).sessions.associate { it.sessionId to it.tag }
        assertEquals(mapOf(1L to FocusTag.CREATIVE, 2L to FocusTag.GENERAL), tags)
    }
}
