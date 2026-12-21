package org.synchz.focusgarden.core.domain

import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoryRulesTest {

    private val minute = 60_000L
    private val today = LocalDate.of(2026, 12, 21)

    private fun completed(
        id: Long,
        date: LocalDate?,
        preset: FocusPreset = FocusPreset.MINUTES_25,
        focusedMillis: Long = preset.duration.inWholeMilliseconds,
        recordedAt: Long? = date?.let { 1_700_000_000_000L + id * minute },
        zone: String? = date?.let { "UTC" },
    ) = CompletedSession(
        id = id,
        preset = preset,
        focusedMillis = focusedMillis,
        recordedAtEpochMillis = recordedAt,
        recordedLocalDate = date,
        recordedZoneId = zone,
    )

    @Test
    fun windowIsSevenConsecutiveDaysEndingToday() {
        val snapshot = HistoryRules.derive(emptyList(), today)

        assertEquals(
            (6L downTo 0L).map { today.minusDays(it) },
            snapshot.days.map { it.date },
        )
        assertEquals(LocalDate.of(2026, 12, 15), snapshot.days.first().date)
        assertEquals(today, snapshot.days.last().date)
    }

    @Test
    fun daysWithoutCompletionsShowZero() {
        val snapshot = HistoryRules.derive(listOf(completed(1, today.minusDays(2))), today)

        assertEquals(listOf(0, 0, 0, 0, 1, 0, 0), snapshot.days.map { it.completedCount })
        assertEquals(listOf(0L, 0L, 0L, 0L, 25L, 0L, 0L), snapshot.days.map { it.focusedMinutes })
    }

    @Test
    fun sessionsAreSummedPerStoredDate() {
        val snapshot = HistoryRules.derive(
            listOf(
                completed(1, today, FocusPreset.MINUTES_25),
                completed(2, today, FocusPreset.MINUTES_50),
                completed(3, today.minusDays(6), FocusPreset.MINUTES_1),
                // Outside the window: counted in lifetime totals only.
                completed(4, today.minusDays(7), FocusPreset.MINUTES_15),
                completed(5, today.plusDays(1), FocusPreset.MINUTES_15),
            ),
            today,
        )

        assertEquals(75L, snapshot.days.last().focusedMinutes)
        assertEquals(2, snapshot.days.last().completedCount)
        assertEquals(1L, snapshot.days.first().focusedMinutes)
        assertEquals(76 * minute, snapshot.windowFocusedMillis)
        assertEquals(3, snapshot.windowCompletedCount)
        assertEquals(5, snapshot.lifetimeCompletedCount)
        assertEquals(106 * minute, snapshot.lifetimeFocusedMillis)
    }

    @Test
    fun windowAcrossSpringForwardHasNoGapOrRepeat() {
        // Europe/Berlin moved its clocks forward on 2026-03-29, a 23 hour day.
        val springToday = LocalDate.of(2026, 3, 31)
        val days = HistoryRules.windowEndingAt(springToday)

        assertEquals(
            listOf(25, 26, 27, 28, 29, 30, 31).map { LocalDate.of(2026, 3, it) },
            days,
        )
        // Stepping back by 24 hours from local midnight would land on the wrong date here.
        val berlin = ZoneId.of("Europe/Berlin")
        val naive = ZonedDateTime.of(2026, 3, 30, 0, 30, 0, 0, berlin).minusHours(24).toLocalDate()
        assertEquals(LocalDate.of(2026, 3, 28), naive)
        assertTrue(LocalDate.of(2026, 3, 29) in days)
    }

    @Test
    fun windowAcrossFallBackHasNoGapOrRepeat() {
        // Europe/Berlin moved its clocks back on 2026-10-25, a 25 hour day.
        val days = HistoryRules.windowEndingAt(LocalDate.of(2026, 10, 27))

        assertEquals((21..27).map { LocalDate.of(2026, 10, it) }, days)
        assertEquals(7, days.toSet().size)
    }

    @Test
    fun windowAcrossAYearAndALeapDay() {
        assertEquals(
            listOf(
                LocalDate.of(2027, 12, 29), LocalDate.of(2027, 12, 30), LocalDate.of(2027, 12, 31),
                LocalDate.of(2028, 1, 1), LocalDate.of(2028, 1, 2), LocalDate.of(2028, 1, 3),
                LocalDate.of(2028, 1, 4),
            ),
            HistoryRules.windowEndingAt(LocalDate.of(2028, 1, 4)),
        )
        assertTrue(LocalDate.of(2028, 2, 29) in HistoryRules.windowEndingAt(LocalDate.of(2028, 3, 2)))
    }

    @Test
    fun theStoredDateIsUsedEvenWhenTheEpochTimeSuggestsAnotherDay() {
        // Recorded at 23:30 in Tokyo, which is still the previous day in UTC. The stored date wins.
        val tokyoEvening = ZonedDateTime.of(2026, 12, 20, 23, 30, 0, 0, ZoneId.of("Asia/Tokyo"))
        val session = completed(
            id = 1,
            date = tokyoEvening.toLocalDate(),
            recordedAt = tokyoEvening.toInstant().toEpochMilli(),
            zone = "Asia/Tokyo",
        )

        val snapshot = HistoryRules.derive(listOf(session), today)

        assertEquals(LocalDate.of(2026, 12, 20), snapshot.days[5].date)
        assertEquals(1, snapshot.days[5].completedCount)
        assertEquals(0, snapshot.days[4].completedCount)
    }

    @Test
    fun resultDoesNotDependOnTheDefaultTimeZone() {
        val sessions = (1L..10L).map { completed(it, today.minusDays(it % 8)) }
        val original = java.util.TimeZone.getDefault()
        try {
            java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("Pacific/Kiritimati"))
            val east = HistoryRules.derive(sessions, today)
            java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("Pacific/Pago_Pago"))
            val west = HistoryRules.derive(sessions, today)
            assertEquals(east, west)
        } finally {
            java.util.TimeZone.setDefault(original)
        }
    }

    @Test
    fun legacySessionsCountInTotalsButNotInTheChart() {
        val snapshot = HistoryRules.derive(
            listOf(
                completed(1, date = null, preset = FocusPreset.MINUTES_15),
                completed(2, date = null, preset = FocusPreset.MINUTES_50),
                completed(3, date = today),
            ),
            today,
        )

        assertEquals(3, snapshot.lifetimeCompletedCount)
        assertEquals(90 * minute, snapshot.lifetimeFocusedMillis)
        assertEquals(2, snapshot.unknownDateCount)
        assertEquals(1, snapshot.windowCompletedCount)
        assertEquals(25 * minute, snapshot.windowFocusedMillis)
        assertEquals(listOf(false, true, true), snapshot.sessions.map { it.hasUnknownDate })
    }

    @Test
    fun sessionsAreNewestRecordedFirstWithUndatedLastAndIdBreakingTies() {
        val snapshot = HistoryRules.derive(
            listOf(
                completed(1, date = null),
                completed(2, today, recordedAt = 500L),
                completed(3, today, recordedAt = 900L),
                completed(4, today, recordedAt = 500L),
                completed(5, date = null),
                completed(6, today, recordedAt = 100L),
            ),
            today,
        )

        assertEquals(listOf(3L, 4L, 2L, 6L, 5L, 1L), snapshot.sessions.map { it.sessionId })
    }

    @Test
    fun duplicatesAndRecordsWithoutFocusedTimeAreNotCounted() {
        val record = completed(1, today)
        val snapshot = HistoryRules.derive(
            listOf(record, record.copy(), completed(2, today, focusedMillis = 0L)),
            today,
        )

        assertEquals(1, snapshot.lifetimeCompletedCount)
        assertEquals(1, snapshot.days.last().completedCount)
        assertEquals(listOf(1L), snapshot.sessions.map { it.sessionId })
    }

    @Test
    fun unreadableRecordsAreCarriedWithoutInventingTime() {
        val state = FocusRepositoryState(
            completedSessions = listOf(completed(1, today)),
            unreadableCompletedCount = 4,
        )

        val snapshot = HistoryRules.derive(state, today)

        assertEquals(4, snapshot.unreadableCompletedCount)
        assertEquals(1, snapshot.lifetimeCompletedCount)
        assertEquals(25 * minute, snapshot.lifetimeFocusedMillis)
        assertEquals(1, snapshot.sessions.size)
    }

    @Test
    fun todayComesFromTheInjectedWallClockAndZone() {
        // 2026-12-20T23:30Z is already the 21st in Tokyo and still the 20th in New York.
        val instant = ZonedDateTime.of(2026, 12, 20, 23, 30, 0, 0, ZoneId.of("UTC")).toInstant()
        val wallClock = object : WallClock {
            override fun currentTimeMillis(): Long = instant.toEpochMilli()
        }
        fun zone(id: String) = object : ZoneProvider {
            override fun currentZone(): ZoneId = ZoneId.of(id)
        }

        assertEquals(LocalDate.of(2026, 12, 21), HistoryRules.today(wallClock, zone("Asia/Tokyo")))
        assertEquals(LocalDate.of(2026, 12, 20), HistoryRules.today(wallClock, zone("America/New_York")))
    }

    @Test
    fun entriesCarryTheRecordFields() {
        val session = completed(9, today, FocusPreset.MINUTES_50).copy(startedAtEpochMillis = 42L)

        val entry = HistoryRules.derive(listOf(session), today).sessions.single()

        assertEquals(9L, entry.sessionId)
        assertEquals(FocusPreset.MINUTES_50, entry.preset)
        assertEquals(50 * minute, entry.focusedMillis)
        assertEquals(42L, entry.startedAtEpochMillis)
        assertEquals(session.recordedAtEpochMillis, entry.recordedAtEpochMillis)
        assertEquals(today, entry.recordedLocalDate)
        assertFalse(entry.hasUnknownDate)
    }

    @Test
    fun entriesCarryTheRecordedZone() {
        val session = completed(3, today).copy(recordedZoneId = "Asia/Kolkata")

        assertEquals("Asia/Kolkata", HistoryRules.derive(listOf(session), today).sessions.single().recordedZoneId)
        assertEquals(null, HistoryRules.derive(listOf(completed(4, null)), today).sessions.single().recordedZoneId)
    }

    @Test
    fun aSessionSpanningMidnightBelongsToItsRecordedDay() {
        // Started at 23:50 on the 20th, recorded at 00:15 on the 21st (device zone UTC).
        val started = ZonedDateTime.of(2026, 12, 20, 23, 50, 0, 0, ZoneId.of("UTC")).toInstant().toEpochMilli()
        val recorded = ZonedDateTime.of(2026, 12, 21, 0, 15, 0, 0, ZoneId.of("UTC")).toInstant().toEpochMilli()
        val session = completed(1, today, recordedAt = recorded).copy(startedAtEpochMillis = started)

        val days = HistoryRules.derive(listOf(session), today).days

        assertEquals(25 * minute, days.single { it.date == today }.focusedMillis)
        assertEquals(0L, days.single { it.date == today.minusDays(1) }.focusedMillis)
    }

    @Test
    fun theWindowMovesWhenTodayChangesButRecordsKeepTheirDay() {
        val sessions = listOf(completed(1, today.minusDays(6)), completed(2, today))

        val before = HistoryRules.derive(sessions, today)
        // Midnight passed (or the zone moved east across the date line): today is the 22nd.
        val after = HistoryRules.derive(sessions, today.plusDays(1))

        assertEquals(50 * minute, before.windowFocusedMillis)
        assertEquals(today.plusDays(1), after.days.last().date)
        assertEquals(today.minusDays(5), after.days.first().date)
        // The record of the 15th left the window. It was not moved to another day.
        assertEquals(25 * minute, after.windowFocusedMillis)
        assertEquals(25 * minute, after.days.single { it.date == today }.focusedMillis)
        // Lifetime totals do not depend on the window.
        assertEquals(before.lifetimeFocusedMillis, after.lifetimeFocusedMillis)
        assertEquals(2, after.lifetimeCompletedCount)
    }

    @Test
    fun aWallClockSetBackwardsNeverChangesTheFocusedTime() {
        // The wall clock was set back during the session: recorded before it started. The focused
        // time is the measured one and the record keeps its stored date.
        val session = completed(1, today, recordedAt = 1_000L).copy(startedAtEpochMillis = 5_000_000L)

        val snapshot = HistoryRules.derive(listOf(session), today)

        assertEquals(25 * minute, snapshot.lifetimeFocusedMillis)
        assertEquals(25 * minute, snapshot.days.last().focusedMillis)
        assertEquals(25 * minute, snapshot.sessions.single().focusedMillis)
    }

    @Test
    fun activeAndInterruptedSessionsAreNotHistory() {
        val active = FocusRules.start(id = 7, preset = FocusPreset.MINUTES_50, nowMillis = 0L, startedAtEpochMillis = 0L)
        val state = FocusRepositoryState(
            activeSession = active,
            completedSessions = listOf(completed(1, today)),
            interruptedSession = InterruptedSession(sessionId = 6, preset = FocusPreset.MINUTES_25),
        )

        val snapshot = HistoryRules.derive(state, today)

        assertEquals(listOf(1L), snapshot.sessions.map { it.sessionId })
        assertEquals(1, snapshot.lifetimeCompletedCount)
        assertEquals(25 * minute, snapshot.lifetimeFocusedMillis)
        assertEquals(25 * minute, snapshot.windowFocusedMillis)
    }
}
