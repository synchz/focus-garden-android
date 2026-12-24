package org.synchz.focusgarden.feature.history

import java.time.LocalDate

/** Test tags for the History screen, so UI tests can find each element. */
object HistoryTestTags {
    const val TITLE = "history_title"

    /** The progress indicator shown until the first load finishes. */
    const val LOADING = "history_loading"

    /** The message shown when the first load failed. */
    const val ERROR = "history_error"

    /** The Retry button next to [ERROR]. */
    const val RETRY = "history_retry"

    /** The scrolling list holding the totals, the chart and the sessions. */
    const val LIST = "history_list"

    /** The empty message shown before the first completed session. */
    const val EMPTY = "history_empty"

    /** The Start focusing button in [EMPTY]. */
    const val START_FOCUSING = "history_start_focusing"

    /** The number of completed sessions ever. Its text is the plain number. */
    const val LIFETIME_COUNT = "history_lifetime_count"

    /** The total completed focus time ever. */
    const val LIFETIME_DURATION = "history_lifetime_duration"

    /** The seven day bar chart. */
    const val CHART = "history_chart"

    /** The text summary of the seven day chart. */
    const val CHART_SUMMARY = "history_chart_summary"

    /** The heading above the list of completed sessions. */
    const val SESSIONS_HEADING = "history_sessions_heading"

    /** The notice that some stored sessions could not be read. */
    const val UNREADABLE_NOTICE = "history_unreadable_notice"

    /** The notice that some sessions have no recorded date. */
    const val UNKNOWN_DATE_NOTICE = "history_unknown_date_notice"

    private const val BAR_PREFIX = "history_bar_"
    private const val BAR_FILL_PREFIX = "history_bar_fill_"
    private const val SESSION_PREFIX = "history_session_"

    /** Tag of the chart bar for [date] (ISO format, for example history_bar_2026-12-21). */
    fun bar(date: LocalDate): String = BAR_PREFIX + date

    /**
     * Tag of the coloured fill inside the chart bar for [date], whose height animates. The bar
     * clears its children's semantics, so tests find the fill in the unmerged tree only
     * (`useUnmergedTree = true`); accessibility services do not see it.
     */
    fun barFill(date: LocalDate): String = BAR_FILL_PREFIX + date

    /** Tag of the list row for session [sessionId]. */
    fun session(sessionId: Long): String = SESSION_PREFIX + sessionId
}
