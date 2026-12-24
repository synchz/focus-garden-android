package org.synchz.focusgarden.feature.history

import java.time.LocalDate
import org.synchz.focusgarden.core.domain.FocusTag
import org.synchz.focusgarden.core.domain.HistoryDateWindow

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

    /** The streak card. */
    const val STREAKS = "history_streaks"

    /** The current streak value. Its text is for example "3 days". */
    const val STREAK_CURRENT = "history_streak_current"

    /** The best streak value. */
    const val STREAK_BEST = "history_streak_best"

    /** The filter chips above the session list. */
    const val FILTERS = "history_filters"

    /** The count and focus time of the sessions that match the filters. */
    const val FILTER_SUMMARY = "history_filter_summary"

    /** The message shown when the filters hide every session. */
    const val NO_MATCH = "history_no_match"

    /** The button in [NO_MATCH] that clears the filters. */
    const val CLEAR_FILTERS = "history_clear_filters"

    /** The Share summary button. */
    const val SHARE = "history_share"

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

    /** Tag of the date window chip for [window], for example history_window_LAST_7_DAYS. */
    fun window(window: HistoryDateWindow): String = "history_window_" + window.name

    /** Tag of the tag filter chip for [tag], or history_tag_filter_ALL for every tag. */
    fun tagFilter(tag: FocusTag?): String = "history_tag_filter_" + (tag?.name ?: "ALL")
}
