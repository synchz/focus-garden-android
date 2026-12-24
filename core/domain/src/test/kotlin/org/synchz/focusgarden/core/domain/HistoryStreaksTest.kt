package org.synchz.focusgarden.core.domain

import java.time.LocalDate
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoryStreaksTest {

    private val today = LocalDate.of(2026, 12, 21)

    private fun on(id: Long, date: LocalDate?, focusedMillis: Long = 25 * 60_000L) = CompletedSession(
        id = id,
        preset = FocusPreset.MINUTES_25,
        focusedMillis = focusedMillis,
        recordedAtEpochMillis = date?.let { 1_700_000_000_000L + id },
        recordedLocalDate = date,
        recordedZoneId = date?.let { "UTC" },
    )

    private fun daysAgo(vararg offsets: Long) =
        offsets.mapIndexed { index, offset -> on(index + 1L, today.minusDays(offset)) }

    @Test
    fun noSessionsGiveNoStreak() {
        assertEquals(FocusStreaks.NONE, HistoryRules.streaks(emptyList(), today))
    }

    @Test
    fun aSessionTodayStartsAStreakOfOne() {
        assertEquals(FocusStreaks(1, 1, activeToday = true), HistoryRules.streaks(daysAgo(0), today))
    }

    @Test
    fun aRunEndingYesterdayIsStillCurrentWhileTodayIsEmpty() {
        val streaks = HistoryRules.streaks(daysAgo(1, 2, 3), today)
        assertEquals(3, streaks.currentDays)
        assertEquals(3, streaks.bestDays)
        assertFalse(streaks.activeToday)
    }

    @Test
    fun aRunEndingTwoDaysAgoIsNoLongerCurrentButStaysBest() {
        val streaks = HistoryRules.streaks(daysAgo(2, 3, 4, 5), today)
        assertEquals(0, streaks.currentDays)
        assertEquals(4, streaks.bestDays)
    }

    @Test
    fun bestIsTheLongestEarlierRunAndNeverBelowCurrent() {
        val streaks = HistoryRules.streaks(daysAgo(0, 1, 10, 11, 12, 13, 14, 20), today)
        assertEquals(2, streaks.currentDays)
        assertEquals(5, streaks.bestDays)
        assertTrue(streaks.activeToday)
    }

    @Test
    fun severalSessionsOnOneDayCountAsOneDay() {
        val sessions = listOf(on(1, today), on(2, today), on(3, today), on(4, today.minusDays(1)))
        assertEquals(FocusStreaks(2, 2, activeToday = true), HistoryRules.streaks(sessions, today))
    }

    @Test
    fun duplicatedRecordsCountOnce() {
        val sessions = listOf(on(1, today), on(1, today.minusDays(1)))
        // Dedup keeps one record per id, so only one day is a focus day.
        assertEquals(1, HistoryRules.streaks(sessions, today).bestDays)
    }

    @Test
    fun recordsWithoutFocusTimeDoNotMakeAFocusDay() {
        val sessions = listOf(on(1, today, focusedMillis = 0L), on(2, today.minusDays(1), focusedMillis = -5L))
        assertEquals(FocusStreaks.NONE, HistoryRules.streaks(sessions, today))
    }

    @Test
    fun undatedLegacyRecordsNeverCount() {
        val sessions = listOf(on(1, null), on(2, null), on(3, today))
        assertEquals(FocusStreaks(1, 1, activeToday = true), HistoryRules.streaks(sessions, today))
    }

    @Test
    fun recordsDatedAfterTodayCountForNeitherStreak() {
        // The clock was set back after these were recorded.
        val sessions = listOf(
            on(1, today.plusDays(1)),
            on(2, today.plusDays(2)),
            on(3, today.plusDays(3)),
            on(4, today),
        )
        assertEquals(FocusStreaks(1, 1, activeToday = true), HistoryRules.streaks(sessions, today))
    }

    @Test
    fun aRunAcrossTheYearBoundaryIsConsecutive() {
        val newYear = LocalDate.of(2027, 1, 2)
        val sessions = (0L..3L).map { on(it + 1, newYear.minusDays(it)) } // Dec 30 to Jan 2
        assertEquals(FocusStreaks(4, 4, activeToday = true), HistoryRules.streaks(sessions, newYear))
    }

    @Test
    fun aRunAcrossALeapDayIsConsecutive() {
        val march1 = LocalDate.of(2028, 3, 1)
        val sessions = listOf(on(1, LocalDate.of(2028, 2, 28)), on(2, LocalDate.of(2028, 2, 29)), on(3, march1))
        assertEquals(3, HistoryRules.streaks(sessions, march1).currentDays)
    }

    @Test
    fun aRunAcrossDaylightSavingChangesHasNoGap() {
        // Europe/Berlin: 2026-03-29 has 23 hours and 2026-10-25 has 25. Stored dates are plain dates.
        val spring = (0L..2L).map { on(it + 1, LocalDate.of(2026, 3, 30).minusDays(it)) }
        assertEquals(3, HistoryRules.streaks(spring, LocalDate.of(2026, 3, 30)).currentDays)
        val autumn = (0L..2L).map { on(it + 1, LocalDate.of(2026, 10, 26).minusDays(it)) }
        assertEquals(3, HistoryRules.streaks(autumn, LocalDate.of(2026, 10, 26)).currentDays)
    }

    @Test
    fun streaksDoNotDependOnTheDefaultTimeZone() {
        val sessions = daysAgo(0, 1, 2)
        val original = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("Pacific/Kiritimati"))
            val far = HistoryRules.streaks(sessions, today)
            TimeZone.setDefault(TimeZone.getTimeZone("Pacific/Pago_Pago"))
            assertEquals(far, HistoryRules.streaks(sessions, today))
        } finally {
            TimeZone.setDefault(original)
        }
    }

    @Test
    fun deriveCarriesTheSameStreaks() {
        val sessions = daysAgo(0, 1, 5)
        assertEquals(HistoryRules.streaks(sessions, today), HistoryRules.derive(sessions, today).streaks)
    }
}
