package org.synchz.focusgarden.feature.history

import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import org.synchz.focusgarden.core.domain.DailyFocusBucket
import org.synchz.focusgarden.core.domain.FocusRepositoryState
import org.synchz.focusgarden.core.domain.HistoryEntry
import org.synchz.focusgarden.core.domain.HistoryRules
import org.synchz.focusgarden.core.domain.RepositoryStatus

/**
 * One completed session in the list. Read only: the screen offers no way to change it.
 *
 * @property recordedDate The stored local date of the record, or null for a record written before
 * history fields existed ("Unknown date").
 * @property recordedTime The time of day the record was written, in the zone that produced
 * [recordedDate]. Null when the date is unknown or the record holds no time.
 */
data class HistorySessionRow(
    val sessionId: Long,
    val focusedMillis: Long,
    val recordedDate: LocalDate?,
    val recordedTime: LocalTime?,
)

/**
 * Everything the History screen needs to draw itself. Loading and Failed are never shown as an
 * empty history: an empty history is a [Ready.Empty] state, known only after the stored data
 * loaded.
 */
sealed interface HistoryUiState {

    /** The repository has not read its stored data yet. */
    data object Loading : HistoryUiState

    /** The stored data could not be read. Nothing is known about the history. */
    data class Failed(val canRetry: Boolean) : HistoryUiState

    /** The stored data is loaded. */
    sealed interface Ready : HistoryUiState {
        /** The device-local date the chart ends on. */
        val today: LocalDate

        /** [HistoryRules.WINDOW_DAYS] consecutive days, oldest first, the last one [today]. */
        val days: List<DailyFocusBucket>

        val lifetimeCompletedCount: Int
        val lifetimeFocusedMillis: Long

        /** Stored completions this version could not read. They count in no total. */
        val unreadableCompletedCount: Int

        /** No valid completed session yet: zero totals and seven zero bars. */
        data class Empty(
            override val today: LocalDate,
            override val days: List<DailyFocusBucket>,
            override val unreadableCompletedCount: Int = 0,
        ) : Ready {
            override val lifetimeCompletedCount: Int get() = 0
            override val lifetimeFocusedMillis: Long get() = 0L
        }

        /**
         * At least one valid completed session.
         *
         * @property sessions Every valid completed session, newest recorded first.
         * @property unknownDateCount Sessions without a stored date: in the totals, not the chart.
         */
        data class Populated(
            override val today: LocalDate,
            override val days: List<DailyFocusBucket>,
            val sessions: List<HistorySessionRow>,
            override val lifetimeCompletedCount: Int,
            override val lifetimeFocusedMillis: Long,
            val unknownDateCount: Int = 0,
            override val unreadableCompletedCount: Int = 0,
        ) : Ready
    }

    companion object {
        /**
         * The state for one repository snapshot. Pure, so it is tested without a ViewModel.
         *
         * @param today The device-local date the chart ends on.
         * @param currentZone Used only to show the time of a record whose stored zone is missing
         * or unknown to this device. It never moves a record to another day.
         */
        fun from(state: FocusRepositoryState, today: LocalDate, currentZone: ZoneId): HistoryUiState =
            when (val status = state.status) {
                RepositoryStatus.Loading -> Loading
                is RepositoryStatus.Failed -> Failed(canRetry = status.error.retryable)
                RepositoryStatus.Ready -> {
                    val history = HistoryRules.derive(state, today)
                    if (history.sessions.isEmpty()) {
                        Ready.Empty(today, history.days, history.unreadableCompletedCount)
                    } else {
                        Ready.Populated(
                            today = today,
                            days = history.days,
                            sessions = history.sessions.map { it.toRow(currentZone) },
                            lifetimeCompletedCount = history.lifetimeCompletedCount,
                            lifetimeFocusedMillis = history.lifetimeFocusedMillis,
                            unknownDateCount = history.unknownDateCount,
                            unreadableCompletedCount = history.unreadableCompletedCount,
                        )
                    }
                }
            }

        private fun HistoryEntry.toRow(currentZone: ZoneId): HistorySessionRow {
            val date = recordedLocalDate
            val time = if (date == null) {
                null
            } else {
                recordedAtEpochMillis?.let { millis ->
                    Instant.ofEpochMilli(millis).atZone(zoneOrNull(recordedZoneId) ?: currentZone).toLocalTime()
                }
            }
            return HistorySessionRow(
                sessionId = sessionId,
                focusedMillis = focusedMillis,
                recordedDate = date,
                recordedTime = time,
            )
        }

        private fun zoneOrNull(id: String?): ZoneId? = id?.let {
            try {
                ZoneId.of(it)
            } catch (_: DateTimeException) {
                null
            }
        }
    }
}
