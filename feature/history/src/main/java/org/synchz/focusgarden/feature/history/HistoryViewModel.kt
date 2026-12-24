package org.synchz.focusgarden.feature.history

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.synchz.focusgarden.core.domain.FocusSessionRepository
import org.synchz.focusgarden.core.domain.FocusTag
import org.synchz.focusgarden.core.domain.HistoryDateWindow
import org.synchz.focusgarden.core.domain.HistoryFilter
import org.synchz.focusgarden.core.domain.HistoryRules
import org.synchz.focusgarden.core.domain.HistorySummary
import org.synchz.focusgarden.core.domain.RepositoryResult
import org.synchz.focusgarden.core.domain.RepositoryStatus
import org.synchz.focusgarden.core.domain.WallClock
import org.synchz.focusgarden.core.domain.ZoneProvider

/**
 * Holds the History screen state. It depends on domain contracts only and stores no history of its
 * own: every total, bar and row is derived from the repository snapshot by [HistoryUiState.from], so
 * a session completed anywhere in the app shows up here as soon as the repository publishes it.
 *
 * The chart ends on today's device-local date, read from the injected [WallClock] and
 * [ZoneProvider]. That date is read again at the next local midnight (checked at least every
 * [MAX_CHECK_INTERVAL_MILLIS], so a changed clock or zone is noticed too), and at once when
 * [onCalendarMayHaveChanged] is called: on resume and on the system date, time and zone change
 * broadcasts. The wall clock only picks the chart window; it never changes a record or a duration.
 *
 * The list filter (date window and tag) is kept in [savedStateHandle], so it survives recreation
 * and process death. It limits the session list and the shared summary only. Filtering and sharing
 * never write to the repository.
 */
@HiltViewModel
class HistoryViewModel @Inject constructor(
    private val repository: FocusSessionRepository,
    private val wallClock: WallClock,
    private val zoneProvider: ZoneProvider,
    private val savedStateHandle: SavedStateHandle,
) : ViewModel() {

    /** The list filter, read from saved names. An unknown saved name falls back to the default. */
    private val filter: Flow<HistoryFilter> = combine(
        savedStateHandle.getStateFlow<String?>(KEY_WINDOW, null),
        savedStateHandle.getStateFlow<String?>(KEY_TAG, null),
    ) { window, tag -> filterOf(window, tag) }
        .distinctUntilChanged()

    /** Bumped to read the calendar again at once. */
    private val calendarChecks = MutableStateFlow(0)

    @OptIn(ExperimentalCoroutinesApi::class)
    private val calendar: Flow<CalendarReading> = calendarChecks
        .flatMapLatest { calendarTicks() }
        .distinctUntilChanged()

    val uiState: StateFlow<HistoryUiState> = combine(repository.state, calendar, filter) { state, reading, filter ->
        HistoryUiState.from(state, reading.today, reading.zone, filter)
    }
        .distinctUntilChanged()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            // Loading, not Empty: nothing is known until the repository has read its data.
            initialValue = HistoryUiState.Loading,
        )

    /** Shows the sessions of [window] only. */
    fun onWindowSelected(window: HistoryDateWindow) {
        savedStateHandle[KEY_WINDOW] = window.name
    }

    /** Shows the sessions with [tag] only, or every tag when it is null. */
    fun onTagFilterSelected(tag: FocusTag?) {
        savedStateHandle[KEY_TAG] = tag?.name
    }

    /** Back to every session: all time and every tag. */
    fun onFiltersCleared() {
        savedStateHandle[KEY_WINDOW] = null
        savedStateHandle[KEY_TAG] = null
    }

    /**
     * The summary to share, built now from the repository's committed state, today's date read
     * from the injected clocks and the current filter. Null while the history is not loaded, so
     * nothing incomplete is ever shared. Pure reading: nothing is written or sent.
     */
    fun summary(): HistorySummary? {
        val state = repository.state.value
        if (state.status != RepositoryStatus.Ready) return null
        val today = HistoryRules.today(wallClock, zoneProvider)
        val current = filterOf(savedStateHandle[KEY_WINDOW], savedStateHandle[KEY_TAG])
        return HistorySummary.of(HistoryRules.derive(state, today), current, today)
    }

    /** Loads the stored data again after a failed load. The state follows the repository. */
    fun retry() {
        viewModelScope.launch { ignoreFailure { repository.retry() } }
    }

    /**
     * Called when the screen returns to the foreground. A session that ran out while the app was
     * in the background is completed (at most once, by the repository), so it is listed.
     */
    fun onForegrounded() {
        viewModelScope.launch {
            if (repository.state.value.status != RepositoryStatus.Ready) return@launch
            ignoreFailure { repository.completeIfExpired() }
        }
    }

    /**
     * Reads today's date and the zone again now. Called on resume and when the system reports a
     * date, time or time zone change, so the chart window never waits for the next scheduled check.
     */
    fun onCalendarMayHaveChanged() {
        calendarChecks.update { it + 1 }
    }

    /** Emits the calendar now and again at the next local midnight, or after at most a minute. */
    private fun calendarTicks(): Flow<CalendarReading> = flow {
        while (true) {
            val now = wallClock.currentTimeMillis()
            val zone = zoneProvider.currentZone()
            emit(CalendarReading(localDate(now, zone), zone))
            delay(delayUntilNextCheck(now, zone))
        }
    }

    /**
     * Runs a repository call whose failure needs no message of its own: the repository keeps its
     * last committed state, and a failed load is already shown as [HistoryUiState.Failed].
     */
    private suspend fun ignoreFailure(block: suspend () -> RepositoryResult<*>) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // The state stays as the repository published it.
        }
    }

    /** Today's local date and the zone it was read in. */
    private data class CalendarReading(val today: LocalDate, val zone: ZoneId)

    internal companion object {
        private const val STOP_TIMEOUT_MILLIS = 5_000L

        /** Saved state keys. The values are enum names, so they stay readable across versions. */
        const val KEY_WINDOW = "history_filter_window"
        const val KEY_TAG = "history_filter_tag"

        fun filterOf(windowName: String?, tagName: String?): HistoryFilter = HistoryFilter(
            window = HistoryDateWindow.entries.firstOrNull { it.name == windowName } ?: HistoryDateWindow.ALL,
            tag = FocusTag.entries.firstOrNull { it.name == tagName },
        )

        /** Longest wait between two calendar reads, so clock and zone changes are noticed. */
        const val MAX_CHECK_INTERVAL_MILLIS = 60_000L

        fun localDate(epochMillis: Long, zone: ZoneId): LocalDate =
            Instant.ofEpochMilli(epochMillis).atZone(zone).toLocalDate()

        /**
         * Milliseconds from [nowEpochMillis] until just after the next local midnight in [zone],
         * at most [MAX_CHECK_INTERVAL_MILLIS] and at least 1. The next midnight comes from
         * [LocalDate.atStartOfDay] with the zone, so a daylight saving change on that day (or a
         * zone where the day starts at 01:00) is handled.
         */
        fun delayUntilNextCheck(nowEpochMillis: Long, zone: ZoneId): Long {
            val nextDayStart = localDate(nowEpochMillis, zone).plusDays(1).atStartOfDay(zone)
            val untilMidnight = nextDayStart.toInstant().toEpochMilli() - nowEpochMillis + 1
            return untilMidnight.coerceIn(1L, MAX_CHECK_INTERVAL_MILLIS)
        }
    }
}
