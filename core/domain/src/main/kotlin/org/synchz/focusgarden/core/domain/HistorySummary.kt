package org.synchz.focusgarden.core.domain

import java.time.LocalDate

/**
 * A shareable summary of the history, built on the device from the stored sessions only. Nothing is
 * sent anywhere: the screen hands the text to the system share sheet and the user picks the target.
 *
 * Built by [HistorySummary.of] and turned into plain text by [HistorySummary.toPlainText].
 *
 * @property today The device-local date the summary was made on.
 * @property filter The filter of the [sessions] section.
 * @property lifetimeCompletedCount Every valid completed session, whatever the filter.
 * @property lifetimeFocusedMillis Their focused time.
 * @property streaks Current and best daily streaks, whatever the filter.
 * @property days The seven day chart, oldest first.
 * @property matchingCount Sessions that match [filter].
 * @property matchingFocusedMillis Their focused time.
 * @property sessions The newest matching sessions, at most the cap given to [of].
 */
data class HistorySummary(
    val today: LocalDate,
    val filter: HistoryFilter,
    val lifetimeCompletedCount: Int,
    val lifetimeFocusedMillis: Long,
    val streaks: FocusStreaks,
    val days: List<DailyFocusBucket>,
    val matchingCount: Int,
    val matchingFocusedMillis: Long,
    val sessions: List<HistoryEntry>,
) {
    /** Matching sessions left out of [sessions] because of the cap. */
    val omittedCount: Int get() = matchingCount - sessions.size

    /**
     * Plain text, one fact per line, with ISO dates (yyyy-MM-dd) so it reads the same in any
     * locale. The words come from [labels]; the screen passes its string resources.
     */
    fun toPlainText(labels: HistorySummaryLabels = HistorySummaryLabels.English): String = buildString {
        appendLine(labels.title())
        appendLine(labels.generatedOn(today.toString()))
        appendLine()
        appendLine(labels.allTime(lifetimeCompletedCount, labels.duration(lifetimeFocusedMillis)))
        appendLine(labels.currentStreak(streaks.currentDays))
        appendLine(labels.bestStreak(streaks.bestDays))
        appendLine()
        appendLine(labels.lastSevenDaysHeading())
        days.forEach { day ->
            appendLine(labels.dayLine(day.date.toString(), labels.duration(day.focusedMillis), day.completedCount))
        }
        appendLine()
        appendLine(
            labels.sessionsHeading(
                labels.window(filter.window),
                filter.tag?.let(labels::tag) ?: labels.allTags(),
                matchingCount,
                labels.duration(matchingFocusedMillis),
            ),
        )
        if (sessions.isEmpty()) appendLine(labels.noSessions())
        sessions.forEach { entry ->
            appendLine(
                labels.sessionLine(
                    entry.recordedLocalDate?.toString() ?: labels.unknownDate(),
                    labels.duration(entry.focusedMillis),
                    labels.tag(entry.tag),
                ),
            )
        }
        if (omittedCount > 0) appendLine(labels.more(omittedCount))
    }.trimEnd()

    companion object {
        /** Most session lines in a summary, so a long history still fits a share intent. */
        const val DEFAULT_MAX_SESSIONS = 50

        /**
         * The summary of [snapshot] (from [HistoryRules.derive] on [today]) with the sessions
         * section limited to [filter] and to the newest [maxSessions] matches.
         */
        fun of(
            snapshot: HistorySnapshot,
            filter: HistoryFilter,
            today: LocalDate,
            maxSessions: Int = DEFAULT_MAX_SESSIONS,
        ): HistorySummary {
            require(maxSessions >= 0) { "maxSessions must not be negative" }
            val matching = HistoryRules.filter(snapshot.sessions, filter, today)
            return HistorySummary(
                today = today,
                filter = filter,
                lifetimeCompletedCount = snapshot.lifetimeCompletedCount,
                lifetimeFocusedMillis = snapshot.lifetimeFocusedMillis,
                streaks = snapshot.streaks,
                days = snapshot.days,
                matchingCount = matching.size,
                matchingFocusedMillis = matching.sumOf { it.focusedMillis },
                sessions = matching.take(maxSessions),
            )
        }
    }
}

/**
 * The words of a [HistorySummary] text. The History screen implements it with its string resources
 * so the text follows the app language. [English] is the built-in fallback and the tested reference.
 */
interface HistorySummaryLabels {
    fun title(): String
    fun generatedOn(isoDate: String): String
    fun allTime(sessionCount: Int, duration: String): String
    fun currentStreak(days: Int): String
    fun bestStreak(days: Int): String
    fun lastSevenDaysHeading(): String
    fun dayLine(isoDate: String, duration: String, sessionCount: Int): String
    fun sessionsHeading(window: String, tag: String, sessionCount: Int, duration: String): String
    fun noSessions(): String
    fun sessionLine(date: String, duration: String, tag: String): String
    fun more(count: Int): String
    fun unknownDate(): String
    fun allTags(): String
    fun window(window: HistoryDateWindow): String
    fun tag(tag: FocusTag): String
    fun duration(millis: Long): String

    /** English words, used when no other labels are given. */
    object English : HistorySummaryLabels {
        private const val MILLIS_PER_MINUTE = 60_000L
        private const val MINUTES_PER_HOUR = 60L

        override fun title() = "Focus Garden summary"
        override fun generatedOn(isoDate: String) = "Generated on $isoDate"
        override fun allTime(sessionCount: Int, duration: String) =
            "All time: ${sessionWord(sessionCount)}, $duration of focus"
        override fun currentStreak(days: Int) = "Current streak: ${dayWord(days)}"
        override fun bestStreak(days: Int) = "Best streak: ${dayWord(days)}"
        override fun lastSevenDaysHeading() = "Last 7 days:"
        override fun dayLine(isoDate: String, duration: String, sessionCount: Int) =
            "$isoDate: $duration, ${sessionWord(sessionCount)}"
        override fun sessionsHeading(window: String, tag: String, sessionCount: Int, duration: String) =
            "Sessions ($window, $tag): ${sessionWord(sessionCount)}, $duration of focus"
        override fun noSessions() = "No matching sessions."
        override fun sessionLine(date: String, duration: String, tag: String) = "- $date: $duration, $tag"
        override fun more(count: Int) = "...and $count more"
        override fun unknownDate() = "Unknown date"
        override fun allTags() = "all tags"
        override fun window(window: HistoryDateWindow) = when (window) {
            HistoryDateWindow.LAST_7_DAYS -> "last 7 days"
            HistoryDateWindow.LAST_30_DAYS -> "last 30 days"
            HistoryDateWindow.ALL -> "all time"
        }
        override fun tag(tag: FocusTag) = when (tag) {
            FocusTag.GENERAL -> "General"
            FocusTag.DEEP_WORK -> "Deep work"
            FocusTag.STUDY -> "Study"
            FocusTag.READING -> "Reading"
            FocusTag.CREATIVE -> "Creative"
        }
        override fun duration(millis: Long): String {
            val totalMinutes = millis.coerceAtLeast(0L) / MILLIS_PER_MINUTE
            val hours = totalMinutes / MINUTES_PER_HOUR
            val minutes = totalMinutes % MINUTES_PER_HOUR
            return if (hours == 0L) "$minutes min" else "$hours h $minutes min"
        }

        private fun sessionWord(count: Int) = if (count == 1) "1 session" else "$count sessions"
        private fun dayWord(count: Int) = if (count == 1) "1 day" else "$count days"
    }
}
