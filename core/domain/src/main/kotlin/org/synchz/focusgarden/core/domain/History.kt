package org.synchz.focusgarden.core.domain

import java.time.Instant
import java.time.LocalDate

/**
 * Completed focus on one local calendar day.
 *
 * @property date The device-local date, as stored with each record.
 * @property completedCount Completed sessions recorded on [date].
 * @property focusedMillis Their focused time. Zero on a day without completions.
 */
data class DailyFocusBucket(
    val date: LocalDate,
    val completedCount: Int,
    val focusedMillis: Long,
) {
    /** Whole minutes of [focusedMillis], rounded down. */
    val focusedMinutes: Long get() = focusedMillis / MILLIS_PER_MINUTE

    private companion object {
        const val MILLIS_PER_MINUTE = 60_000L
    }
}

/**
 * One completed session in the history list.
 *
 * @property recordedZoneId The zone that [recordedLocalDate] was computed in, so a screen can show
 * the recorded time in the same zone as the stored date. Null for a record without history fields.
 * @property hasUnknownDate True for a record written before history fields existed. It counts in
 * the lifetime totals but in no day of the chart.
 */
data class HistoryEntry(
    val sessionId: Long,
    val preset: FocusPreset,
    val focusedMillis: Long,
    val startedAtEpochMillis: Long?,
    val recordedAtEpochMillis: Long?,
    val recordedLocalDate: LocalDate?,
    val recordedZoneId: String? = null,
) {
    val hasUnknownDate: Boolean get() = recordedLocalDate == null
}

/**
 * What the History screen shows.
 *
 * @property days [HistoryRules.WINDOW_DAYS] consecutive days, oldest first, ending with today.
 * @property sessions Every valid completed session, newest recorded first.
 * @property lifetimeCompletedCount All valid completed sessions, including undated legacy ones.
 * @property lifetimeFocusedMillis Their focused time.
 * @property unknownDateCount Sessions without a stored local date. Counted in the lifetime totals,
 * not in [days].
 * @property unreadableCompletedCount Stored completions that could not be read. Not counted in any
 * total, since their duration is unknown.
 */
data class HistorySnapshot(
    val days: List<DailyFocusBucket>,
    val sessions: List<HistoryEntry>,
    val lifetimeCompletedCount: Int,
    val lifetimeFocusedMillis: Long,
    val unknownDateCount: Int,
    val unreadableCompletedCount: Int,
) {
    /** Focused time in the [days] window. */
    val windowFocusedMillis: Long get() = days.sumOf { it.focusedMillis }

    /** Completed sessions in the [days] window. */
    val windowCompletedCount: Int get() = days.sumOf { it.completedCount }
}

/**
 * Derives history totals and the seven day chart. Pure: the caller passes today's local date,
 * read once from its injected clock and zone.
 *
 * - The window is today and the six calendar days before it, built with [LocalDate.minusDays], so
 *   a daylight saving change (a 23 or 25 hour day) never skips or repeats a day.
 * - A session belongs to its stored [CompletedSession.recordedLocalDate]. The date is never
 *   recomputed from the epoch time and a zone, so a later zone change does not move it.
 * - Sessions without a stored date (written before history fields existed) count in the lifetime
 *   totals and are listed with [HistoryEntry.hasUnknownDate], but are in no day of the chart.
 * - Validity and order follow the same rules as the garden: a positive focused time, each id once,
 *   newest recorded first with undated records last and the id breaking ties.
 */
object HistoryRules {

    /** Number of days in the chart. */
    const val WINDOW_DAYS = 7

    fun derive(state: FocusRepositoryState, today: LocalDate): HistorySnapshot =
        derive(state.completedSessions, today, state.unreadableCompletedCount)

    fun derive(
        sessions: List<CompletedSession>,
        today: LocalDate,
        unreadableCompletedCount: Int = 0,
    ): HistorySnapshot {
        val valid = CompletedSessionOrdering.validNewestFirst(sessions)
        val byDate = valid.filter { it.recordedLocalDate != null }.groupBy { it.recordedLocalDate }
        val days = windowEndingAt(today).map { date ->
            val onDay = byDate[date].orEmpty()
            DailyFocusBucket(
                date = date,
                completedCount = onDay.size,
                focusedMillis = onDay.sumOf { it.focusedMillis },
            )
        }
        return HistorySnapshot(
            days = days,
            sessions = valid.map { it.toEntry() },
            lifetimeCompletedCount = valid.size,
            lifetimeFocusedMillis = valid.sumOf { it.focusedMillis },
            unknownDateCount = valid.count { it.recordedLocalDate == null },
            unreadableCompletedCount = unreadableCompletedCount.coerceAtLeast(0),
        )
    }

    /**
     * Today's device-local date from the injected clocks, read once. History screens pass it to
     * [derive]. Used only to choose the chart window, never to date a record.
     */
    fun today(wallClock: WallClock, zoneProvider: ZoneProvider): LocalDate =
        Instant.ofEpochMilli(wallClock.currentTimeMillis()).atZone(zoneProvider.currentZone()).toLocalDate()

    /** [WINDOW_DAYS] consecutive calendar days, oldest first, the last one being [today]. */
    fun windowEndingAt(today: LocalDate): List<LocalDate> =
        (WINDOW_DAYS - 1 downTo 0).map { today.minusDays(it.toLong()) }

    private fun CompletedSession.toEntry() = HistoryEntry(
        sessionId = id,
        preset = preset,
        focusedMillis = focusedMillis,
        startedAtEpochMillis = startedAtEpochMillis,
        recordedAtEpochMillis = recordedAtEpochMillis,
        recordedLocalDate = recordedLocalDate,
        recordedZoneId = recordedZoneId,
    )
}
