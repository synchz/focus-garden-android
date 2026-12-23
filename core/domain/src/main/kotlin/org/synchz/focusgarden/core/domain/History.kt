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
 * @property tag The session's label. [FocusTag.GENERAL] for a record written before tags existed.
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
    val tag: FocusTag = FocusTag.DEFAULT,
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
 * @property streaks Current and best daily streaks, see [HistoryRules.streaks].
 */
data class HistorySnapshot(
    val days: List<DailyFocusBucket>,
    val sessions: List<HistoryEntry>,
    val lifetimeCompletedCount: Int,
    val lifetimeFocusedMillis: Long,
    val unknownDateCount: Int,
    val unreadableCompletedCount: Int,
    val streaks: FocusStreaks = FocusStreaks.NONE,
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
            streaks = streaksOf(valid, today),
        )
    }

    /**
     * Current and best daily streaks of [sessions] as seen on [today]. See [FocusStreaks] for the
     * rules. Invalid and duplicated records are dropped first, as in [derive].
     */
    fun streaks(sessions: List<CompletedSession>, today: LocalDate): FocusStreaks =
        streaksOf(CompletedSessionOrdering.validNewestFirst(sessions), today)

    /**
     * The entries that match [filter] on [today], in the order given. [derive] already lists them
     * newest first, so filtering its [HistorySnapshot.sessions] keeps that order.
     */
    fun filter(entries: List<HistoryEntry>, filter: HistoryFilter, today: LocalDate): List<HistoryEntry> =
        entries.filter { filter.matches(it, today) }

    private fun streaksOf(valid: List<CompletedSession>, today: LocalDate): FocusStreaks {
        // A date after today (the clock was set back after recording) cannot belong to a run that
        // ends today, and counting it in the best run would reward a clock change.
        val activeDays = valid.mapNotNull { it.recordedLocalDate }.filter { !it.isAfter(today) }.toSortedSet()
        if (activeDays.isEmpty()) return FocusStreaks.NONE
        var best = 0
        var run = 0
        var previous: LocalDate? = null
        for (day in activeDays) {
            run = if (previous != null && previous.plusDays(1) == day) run + 1 else 1
            best = maxOf(best, run)
            previous = day
        }
        val activeToday = today in activeDays
        var current = 0
        var cursor = if (activeToday) today else today.minusDays(1)
        while (cursor in activeDays) {
            current++
            cursor = cursor.minusDays(1)
        }
        return FocusStreaks(currentDays = current, bestDays = best, activeToday = activeToday)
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
        tag = tag,
    )
}

/**
 * Daily focus streaks. A day is a focus day when it holds at least one valid completed session by
 * its stored [CompletedSession.recordedLocalDate]. Records without a stored date and records dated
 * after today are not counted.
 *
 * @property currentDays Consecutive focus days ending today. While today has no completion yet the
 * run ending yesterday still counts, because the user can keep it going today. Zero when neither
 * today nor yesterday is a focus day.
 * @property bestDays The longest run of consecutive focus days ever. Never below [currentDays].
 * @property activeToday True when today is a focus day already.
 */
data class FocusStreaks(
    val currentDays: Int,
    val bestDays: Int,
    val activeToday: Boolean,
) {
    companion object {
        val NONE = FocusStreaks(currentDays = 0, bestDays = 0, activeToday = false)
    }
}

/**
 * How far back the History list reaches, by stored local date.
 *
 * @property days The number of calendar days, today included, or null for every session.
 */
enum class HistoryDateWindow(val days: Int?) {
    LAST_7_DAYS(7),
    LAST_30_DAYS(30),
    ALL(null);

    /**
     * True when [date] is inside this window ending on [today]. A bounded window holds today and
     * the days before it, built with [LocalDate.minusDays] so daylight saving never shifts it. A
     * record without a stored date, or dated after today, is only in [ALL].
     */
    fun contains(date: LocalDate?, today: LocalDate): Boolean {
        val length = days ?: return true
        if (date == null || date.isAfter(today)) return false
        return !date.isBefore(today.minusDays(length - 1L))
    }
}

/**
 * What the History list shows.
 *
 * @property window The date window, [HistoryDateWindow.ALL] by default.
 * @property tag Only sessions with this tag, or null for every tag.
 */
data class HistoryFilter(
    val window: HistoryDateWindow = HistoryDateWindow.ALL,
    val tag: FocusTag? = null,
) {
    /** True when nothing is filtered out. */
    val isUnfiltered: Boolean get() = window == HistoryDateWindow.ALL && tag == null

    fun matches(entry: HistoryEntry, today: LocalDate): Boolean =
        (tag == null || entry.tag == tag) && window.contains(entry.recordedLocalDate, today)
}
