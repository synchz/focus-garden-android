package org.synchz.focusgarden.feature.history

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.synchz.focusgarden.core.domain.ActiveSession
import org.synchz.focusgarden.core.domain.CompletedSession
import org.synchz.focusgarden.core.domain.FocusPreset
import org.synchz.focusgarden.core.domain.FocusRepositoryState
import org.synchz.focusgarden.core.domain.FocusTag
import org.synchz.focusgarden.core.domain.FocusRules
import org.synchz.focusgarden.core.domain.FocusSessionRepository
import org.synchz.focusgarden.core.domain.FocusStreaks
import org.synchz.focusgarden.core.domain.HistoryDateWindow
import org.synchz.focusgarden.core.domain.HistoryFilter
import org.synchz.focusgarden.core.domain.HistoryRules
import org.synchz.focusgarden.core.domain.InterruptedSession
import org.synchz.focusgarden.core.domain.RepositoryError
import org.synchz.focusgarden.core.domain.RepositoryResult
import org.synchz.focusgarden.core.domain.RepositoryStatus
import org.synchz.focusgarden.core.domain.SessionMutationResult
import org.synchz.focusgarden.core.domain.WallClock
import org.synchz.focusgarden.core.domain.ZoneProvider

/**
 * HIS-01..HIS-10 and the calendar rules of the History screen, through [HistoryViewModel] with a
 * fake repository, a fake wall clock and a fake zone. No Android runtime is needed: the clock reads
 * are injected and the ticker runs on virtual time.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class HistoryViewModelTest {

    /**
     * A repository whose snapshot the test sets directly. History only reads [state] and calls
     * [retry] and [completeIfExpired]; the other operations fail the test if called.
     */
    private class FakeFocusSessionRepository : FocusSessionRepository {
        val snapshot = MutableStateFlow(FocusRepositoryState(status = RepositoryStatus.Loading))
        override val state: StateFlow<FocusRepositoryState> = snapshot

        var retryCalls = 0
            private set
        var completeCalls = 0
            private set
        var retryOutcome: RetryOutcome = RetryOutcome.SUCCEED
        var completeThrows = false

        /** A session that [completeIfExpired] turns into a completion, as an expired one would. */
        var expired: ActiveSession? = null
        var expiredRecordedAt: Long = 0L

        override suspend fun retry(): RepositoryResult<Unit> {
            retryCalls++
            return when (retryOutcome) {
                RetryOutcome.FAIL -> RepositoryResult.Failed(RepositoryError("fake retry failure"))
                RetryOutcome.THROW -> throw IllegalStateException("fake retry crash")
                RetryOutcome.SUCCEED -> {
                    snapshot.update { it.copy(status = RepositoryStatus.Ready) }
                    RepositoryResult.Success(Unit)
                }
            }
        }

        override suspend fun completeIfExpired(): RepositoryResult<CompletedSession?> {
            completeCalls++
            if (completeThrows) throw IllegalStateException("fake completion crash")
            val session = expired ?: return RepositoryResult.Success(null)
            val record = FocusRules.complete(session, Long.MAX_VALUE / 2, expiredRecordedAt, ZoneOffset.UTC)!!
            expired = null
            snapshot.update { it.copy(activeSession = null, completedSessions = it.completedSessions + record) }
            return RepositoryResult.Success(record)
        }

        /** Calls to an operation that changes sessions. History must make none. */
        var writeCalls = 0
            private set

        private fun readOnlyViolation(): Nothing {
            writeCalls++
            error("History is read only")
        }

        override suspend fun startSession(preset: FocusPreset, tag: FocusTag): RepositoryResult<ActiveSession> =
            readOnlyViolation()

        override suspend fun pauseSession(expectedSessionId: Long): RepositoryResult<SessionMutationResult> =
            readOnlyViolation()

        override suspend fun resumeSession(expectedSessionId: Long): RepositoryResult<SessionMutationResult> =
            readOnlyViolation()

        override suspend fun cancelActiveSession(expectedSessionId: Long): RepositoryResult<SessionMutationResult> =
            readOnlyViolation()

        override suspend fun acknowledgeCompletion(sessionId: Long): RepositoryResult<Unit> =
            readOnlyViolation()

        override suspend fun dismissInterruption(sessionId: Long): RepositoryResult<Unit> =
            readOnlyViolation()
    }

    private enum class RetryOutcome { SUCCEED, FAIL, THROW }

    private class FakeWallClock(var now: Long) : WallClock {
        override fun currentTimeMillis(): Long = now
    }

    private class FakeZoneProvider(var zone: ZoneId) : ZoneProvider {
        override fun currentZone(): ZoneId = zone
    }

    private val minute = 60_000L
    private val utc: ZoneId = ZoneOffset.UTC
    private val today: LocalDate = LocalDate.of(2026, 12, 21)

    private fun millis(date: LocalDate, hour: Int, minuteOfHour: Int, zone: ZoneId = utc, second: Int = 0): Long =
        ZonedDateTime.of(date.atTime(hour, minuteOfHour, second), zone).toInstant().toEpochMilli()

    private val repository = FakeFocusSessionRepository()
    private val wallClock = FakeWallClock(millis(today, 10, 0))
    private val zones = FakeZoneProvider(utc)
    private val stores = mutableListOf<ViewModelStore>()

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        stores.forEach { it.clear() }
        stores.clear()
        Dispatchers.resetMain()
    }

    private fun newViewModel(handle: SavedStateHandle = SavedStateHandle()): HistoryViewModel {
        val store = ViewModelStore().also { stores += it }
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                HistoryViewModel(repository, wallClock, zones, handle) as T
        }
        return ViewModelProvider(store, factory).get(HistoryViewModel::class.java)
    }

    /** Creates the ViewModel and keeps its WhileSubscribed state collected for the whole test. */
    private fun TestScope.createViewModel(
        handle: SavedStateHandle = SavedStateHandle(),
    ): HistoryViewModel = newViewModel(handle).also { viewModel ->
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect {} }
    }

    private fun completed(
        id: Long,
        date: LocalDate?,
        preset: FocusPreset = FocusPreset.MINUTES_25,
        focusedMillis: Long = preset.duration.inWholeMilliseconds,
        recordedAt: Long? = date?.let { millis(it, 9, 0) + id * minute },
        zone: String? = date?.let { "UTC" },
        tag: FocusTag = FocusTag.GENERAL,
    ) = CompletedSession(
        id = id,
        preset = preset,
        focusedMillis = focusedMillis,
        recordedAtEpochMillis = recordedAt,
        recordedLocalDate = date,
        recordedZoneId = zone,
        tag = tag,
    )

    private fun ready(vararg sessions: CompletedSession, unreadable: Int = 0) {
        repository.snapshot.value = FocusRepositoryState(
            completedSessions = sessions.toList(),
            status = RepositoryStatus.Ready,
            unreadableCompletedCount = unreadable,
        )
    }

    private fun HistoryViewModel.populated(): HistoryUiState.Ready.Populated =
        uiState.value as HistoryUiState.Ready.Populated

    private fun HistoryViewModel.ready(): HistoryUiState.Ready = uiState.value as HistoryUiState.Ready

    // Loading, error and empty are distinct (HIS-08 and the state rules).

    @Test
    fun loadingIsNotEmpty() = runTest {
        val viewModel = createViewModel()

        assertEquals(HistoryUiState.Loading, viewModel.uiState.value)
    }

    @Test
    fun initialValueBeforeAnyCollectorIsLoading() {
        repository.snapshot.value = FocusRepositoryState(status = RepositoryStatus.Ready)

        assertEquals(HistoryUiState.Loading, newViewModel().uiState.value)
    }

    @Test
    fun failedLoadIsAnErrorWithRetryAndNotEmpty() = runTest {
        repository.snapshot.value = FocusRepositoryState(status = RepositoryStatus.Failed(RepositoryError("disk")))
        val viewModel = createViewModel()

        assertEquals(HistoryUiState.Failed(canRetry = true), viewModel.uiState.value)
    }

    @Test
    fun aNonRetryableFailureOffersNoRetry() = runTest {
        repository.snapshot.value = FocusRepositoryState(
            status = RepositoryStatus.Failed(RepositoryError("corrupt", retryable = false)),
        )
        val viewModel = createViewModel()

        assertEquals(HistoryUiState.Failed(canRetry = false), viewModel.uiState.value)
    }

    @Test
    fun retryLoadsAgainAndAFailedOrCrashingRetryKeepsTheError() = runTest {
        repository.snapshot.value = FocusRepositoryState(status = RepositoryStatus.Failed(RepositoryError("disk")))
        val viewModel = createViewModel()

        repository.retryOutcome = RetryOutcome.FAIL
        viewModel.retry()
        repository.retryOutcome = RetryOutcome.THROW
        viewModel.retry()
        assertTrue(viewModel.uiState.value is HistoryUiState.Failed)

        repository.retryOutcome = RetryOutcome.SUCCEED
        viewModel.retry()
        assertTrue(viewModel.uiState.value is HistoryUiState.Ready.Empty)
        assertEquals(3, repository.retryCalls)
    }

    @Test
    fun emptyHistoryHasZeroTotalsAndSevenZeroBarsEndingToday() = runTest {
        ready()
        val viewModel = createViewModel()

        val state = viewModel.uiState.value as HistoryUiState.Ready.Empty
        assertEquals(today, state.today)
        assertEquals((6L downTo 0L).map { today.minusDays(it) }, state.days.map { it.date })
        assertTrue(state.days.all { it.focusedMillis == 0L && it.completedCount == 0 })
        assertEquals(0, state.lifetimeCompletedCount)
        assertEquals(0L, state.lifetimeFocusedMillis)
        assertEquals(0, state.unreadableCompletedCount)
    }

    // HIS-01..HIS-03: seven calendar days, oldest first, minutes per day, zero days kept.

    @Test
    fun chartHasSevenConsecutiveDaysWithMinutesPerDayAndZeroDaysKept() = runTest {
        ready(
            completed(1, today.minusDays(6), FocusPreset.MINUTES_15),
            completed(2, today.minusDays(3), FocusPreset.MINUTES_25),
            completed(3, today.minusDays(3), FocusPreset.MINUTES_50),
            completed(4, today, FocusPreset.MINUTES_1),
            // Outside the window: counts in the lifetime totals only.
            completed(5, today.minusDays(7), FocusPreset.MINUTES_50),
        )
        val viewModel = createViewModel()

        val days = viewModel.populated().days
        assertEquals(HistoryRules.WINDOW_DAYS, days.size)
        assertEquals(today.minusDays(6), days.first().date)
        assertEquals(today, days.last().date)
        assertEquals(listOf(15L, 0L, 0L, 75L, 0L, 0L, 1L), days.map { it.focusedMinutes })
        assertEquals(listOf(1, 0, 0, 2, 0, 0, 1), days.map { it.completedCount })
    }

    // HIS-04..HIS-06: lifetime totals and the session list.

    @Test
    fun lifetimeTotalsAndSessionsNewestRecordedFirstWithIdBreakingTies() = runTest {
        val sameTime = millis(today, 8, 0)
        ready(
            completed(1, today.minusDays(10), FocusPreset.MINUTES_50),
            completed(2, today, recordedAt = sameTime),
            completed(3, today, recordedAt = sameTime),
            completed(4, today.minusDays(1)),
        )
        val viewModel = createViewModel()

        val state = viewModel.populated()
        assertEquals(4, state.lifetimeCompletedCount)
        assertEquals(125 * minute, state.lifetimeFocusedMillis)
        assertEquals(listOf(3L, 2L, 4L, 1L), state.sessions.map { it.sessionId })
    }

    @Test
    fun rowsCarryRecordedDateTimeAndDuration() = runTest {
        ready(completed(7, today, FocusPreset.MINUTES_50, recordedAt = millis(today, 14, 35)))
        val viewModel = createViewModel()

        val row = viewModel.populated().sessions.single()
        assertEquals(HistorySessionRow(7, 50 * minute, today, LocalTime.of(14, 35)), row)
    }

    @Test
    fun recordedTimeIsShownInTheZoneThatProducedTheStoredDate() = runTest {
        // 23:30 in Kolkata is 18:00 UTC. The device is in UTC now; the row keeps the Kolkata time,
        // matching its stored date.
        val kolkata = ZoneId.of("Asia/Kolkata")
        ready(completed(1, today, recordedAt = millis(today, 23, 30, kolkata), zone = "Asia/Kolkata"))
        val viewModel = createViewModel()

        val row = viewModel.populated().sessions.single()
        assertEquals(today, row.recordedDate)
        assertEquals(LocalTime.of(23, 30), row.recordedTime)
    }

    @Test
    fun anUnknownStoredZoneFallsBackToTheCurrentZoneForTheTimeOnly() = runTest {
        ready(completed(1, today, recordedAt = millis(today, 6, 15), zone = "Not/AZone"))
        val viewModel = createViewModel()

        val row = viewModel.populated().sessions.single()
        assertEquals(today, row.recordedDate)
        assertEquals(LocalTime.of(6, 15), row.recordedTime)
    }

    // HIS-07: only completed sessions count.

    @Test
    fun activeInterruptedAndZeroLengthSessionsAreExcluded() = runTest {
        val active = FocusRules.start(id = 9, preset = FocusPreset.MINUTES_50, nowMillis = 0L)
        repository.snapshot.value = FocusRepositoryState(
            activeSession = active,
            completedSessions = listOf(completed(1, today), completed(2, today, focusedMillis = 0L)),
            status = RepositoryStatus.Ready,
            interruptedSession = InterruptedSession(sessionId = 8, preset = FocusPreset.MINUTES_25),
        )
        val viewModel = createViewModel()

        val state = viewModel.populated()
        assertEquals(listOf(1L), state.sessions.map { it.sessionId })
        assertEquals(1, state.lifetimeCompletedCount)
        assertEquals(25 * minute, state.lifetimeFocusedMillis)
        assertEquals(25L, state.days.last().focusedMinutes)
    }

    @Test
    fun onlyAnActiveSessionIsStillAnEmptyHistory() = runTest {
        repository.snapshot.value = FocusRepositoryState(
            activeSession = FocusRules.start(id = 1, preset = FocusPreset.MINUTES_25, nowMillis = 0L),
            status = RepositoryStatus.Ready,
        )
        val viewModel = createViewModel()

        assertTrue(viewModel.uiState.value is HistoryUiState.Ready.Empty)
    }

    // HIS-09: reactive, no manual refresh.

    @Test
    fun aNewCompletionShowsUpWithoutRefresh() = runTest {
        ready()
        val viewModel = createViewModel()
        assertTrue(viewModel.uiState.value is HistoryUiState.Ready.Empty)

        repository.snapshot.update { it.copy(completedSessions = listOf(completed(1, today))) }

        val state = viewModel.populated()
        assertEquals(1, state.lifetimeCompletedCount)
        assertEquals(25L, state.days.last().focusedMinutes)

        repository.snapshot.update { it.copy(completedSessions = it.completedSessions + completed(2, today)) }
        assertEquals(listOf(2L, 1L), viewModel.populated().sessions.map { it.sessionId })
        assertEquals(50L, viewModel.populated().days.last().focusedMinutes)
    }

    @Test
    fun loadingThenReadyGoesStraightToTheData() = runTest {
        val viewModel = createViewModel()
        assertEquals(HistoryUiState.Loading, viewModel.uiState.value)

        ready(completed(1, today))

        assertEquals(1, viewModel.populated().lifetimeCompletedCount)
    }

    @Test
    fun aSessionThatExpiredInTheBackgroundIsCompletedOnForeground() = runTest {
        ready()
        repository.expired = FocusRules.start(id = 4, preset = FocusPreset.MINUTES_15, nowMillis = 0L)
        repository.expiredRecordedAt = millis(today, 7, 0)
        val viewModel = createViewModel()

        viewModel.onForegrounded()

        assertEquals(1, repository.completeCalls)
        assertEquals(listOf(4L), viewModel.populated().sessions.map { it.sessionId })
    }

    @Test
    fun foregroundDoesNotTouchARepositoryThatIsNotReadyAndSwallowsCrashes() = runTest {
        val viewModel = createViewModel()
        viewModel.onForegrounded()
        assertEquals(0, repository.completeCalls)

        ready()
        repository.completeThrows = true
        viewModel.onForegrounded()
        assertEquals(1, repository.completeCalls)
        assertTrue(viewModel.uiState.value is HistoryUiState.Ready.Empty)
    }

    // The chart window follows today's date: midnight, zone change, foreground.

    @Test
    fun windowMovesAtLocalMidnightWithoutAnyCall() = runTest {
        ready(completed(1, today))
        wallClock.now = millis(today, 23, 59, second = 30)
        val viewModel = createViewModel()
        assertEquals(today, viewModel.ready().today)

        // The ticker waits until just after midnight: 30 s here.
        wallClock.now = millis(today, 23, 59, second = 50)
        advanceTimeBy(20_000L)
        runCurrent()
        assertEquals(today, viewModel.ready().today)

        wallClock.now = millis(today.plusDays(1), 0, 0, second = 1)
        advanceTimeBy(10_002L)
        runCurrent()

        val state = viewModel.populated()
        assertEquals(today.plusDays(1), state.today)
        assertEquals(today.plusDays(1), state.days.last().date)
        // The session of the 21st stays on the 21st, now the second to last bar.
        assertEquals(25L, state.days[5].focusedMinutes)
        assertEquals(0L, state.days[6].focusedMinutes)
    }

    @Test
    fun aClockOrZoneChangeIsNoticedWithinTheMaximumCheckInterval() = runTest {
        ready()
        val viewModel = createViewModel()

        // Tokyo is already on the 22nd at 16:00 UTC on the 21st.
        wallClock.now = millis(today, 16, 0)
        zones.zone = ZoneId.of("Asia/Tokyo")
        advanceTimeBy(HistoryViewModel.MAX_CHECK_INTERVAL_MILLIS + 1)
        runCurrent()

        assertEquals(today.plusDays(1), viewModel.ready().today)
    }

    @Test
    fun aZoneChangeRefreshesAtOnceAndNeverRegroupsStoredRecords() = runTest {
        ready(completed(1, today, recordedAt = millis(today, 22, 0)))
        wallClock.now = millis(today, 22, 30)
        val viewModel = createViewModel()
        assertEquals(today, viewModel.ready().today)

        // The user flies east: 22:30 UTC is 07:30 on the 22nd in Tokyo.
        zones.zone = ZoneId.of("Asia/Tokyo")
        viewModel.onCalendarMayHaveChanged()

        val state = viewModel.populated()
        assertEquals(today.plusDays(1), state.today)
        // The record keeps its stored date (the 21st), even though its epoch time is the 22nd in Tokyo.
        assertEquals(today, state.sessions.single().recordedDate)
        assertEquals(25L, state.days.single { it.date == today }.focusedMinutes)
        assertEquals(0L, state.days.last().focusedMinutes)
        // The time stays in the zone it was recorded in.
        assertEquals(LocalTime.of(22, 0), state.sessions.single().recordedTime)
    }

    @Test
    fun foregroundAfterDaysAwayMovesTheWindowAtOnce() = runTest {
        ready(completed(1, today))
        val viewModel = createViewModel()

        // Away for three days (the ticker would also catch it, but resume must not wait for it).
        wallClock.now = millis(today.plusDays(3), 9, 0)
        viewModel.onCalendarMayHaveChanged()

        val state = viewModel.populated()
        assertEquals(today.plusDays(3), state.today)
        assertEquals(today.minusDays(3), state.days.first().date)
        assertEquals(25L, state.days.single { it.date == today }.focusedMinutes)
    }

    @Test
    fun aWallClockJumpNeverChangesEarnedFocus() = runTest {
        ready(completed(1, today), completed(2, today.minusDays(2)))
        val viewModel = createViewModel()
        val before = viewModel.populated()

        // The clock is set back a day and then forward a day: totals and durations stay.
        wallClock.now = millis(today.minusDays(1), 10, 0)
        viewModel.onCalendarMayHaveChanged()
        val back = viewModel.populated()
        wallClock.now = millis(today, 10, 0)
        viewModel.onCalendarMayHaveChanged()
        val after = viewModel.populated()

        assertEquals(today.minusDays(1), back.today)
        listOf(back, after).forEach {
            assertEquals(before.lifetimeFocusedMillis, it.lifetimeFocusedMillis)
            assertEquals(before.lifetimeCompletedCount, it.lifetimeCompletedCount)
            assertEquals(before.sessions, it.sessions)
        }
        assertEquals(before, after)
    }

    @Test
    fun windowAcrossADaylightSavingChangeHasNoGapOrRepeat() = runTest {
        // Clocks go forward on 2026-03-29 in Berlin (a 23 hour day).
        val berlin = ZoneId.of("Europe/Berlin")
        zones.zone = berlin
        wallClock.now = millis(LocalDate.of(2026, 4, 1), 12, 0, berlin)
        ready()
        val viewModel = createViewModel()

        val dates = viewModel.ready().days.map { it.date }
        assertEquals((6L downTo 0L).map { LocalDate.of(2026, 4, 1).minusDays(it) }, dates)
    }

    // Legacy and unreadable records.

    @Test
    fun legacyUndatedSessionsKeepLifetimeCreditButAreInNoBar() = runTest {
        ready(completed(1, null, FocusPreset.MINUTES_50), completed(2, today))
        val viewModel = createViewModel()

        val state = viewModel.populated()
        assertEquals(2, state.lifetimeCompletedCount)
        assertEquals(75 * minute, state.lifetimeFocusedMillis)
        assertEquals(1, state.unknownDateCount)
        assertEquals(25 * minute, state.days.sumOf { it.focusedMillis })
        // Undated last, shown as an unknown date without a time.
        val legacy = state.sessions.last()
        assertEquals(1L, legacy.sessionId)
        assertNull(legacy.recordedDate)
        assertNull(legacy.recordedTime)
        assertEquals(50 * minute, legacy.focusedMillis)
    }

    @Test
    fun aLegacyRecordWithATimeButNoDateStillShowsNoTime() = runTest {
        ready(completed(1, null, recordedAt = millis(today, 9, 0), zone = null))
        val viewModel = createViewModel()

        val row = viewModel.populated().sessions.single()
        assertNull(row.recordedDate)
        assertNull(row.recordedTime)
    }

    @Test
    fun unreadableRecordsAreReportedWithoutInventingSessionsOrTime() = runTest {
        ready(completed(1, today), unreadable = 3)
        val viewModel = createViewModel()

        val state = viewModel.populated()
        assertEquals(3, state.unreadableCompletedCount)
        assertEquals(1, state.lifetimeCompletedCount)
        assertEquals(25 * minute, state.lifetimeFocusedMillis)
        assertEquals(1, state.sessions.size)
    }

    @Test
    fun onlyUnreadableRecordsIsAnEmptyHistoryWithTheNotice() = runTest {
        ready(unreadable = 2)
        val viewModel = createViewModel()

        val state = viewModel.uiState.value as HistoryUiState.Ready.Empty
        assertEquals(2, state.unreadableCompletedCount)
        assertEquals(0, state.lifetimeCompletedCount)
        assertEquals(0L, state.lifetimeFocusedMillis)
        assertTrue(state.days.all { it.focusedMillis == 0L })
    }

    // HIS-10: read only.

    @Test
    fun theScreenNeverWritesToTheRepository() = runTest {
        ready(completed(1, today))
        val viewModel = createViewModel()

        viewModel.onCalendarMayHaveChanged()
        viewModel.onForegrounded()
        viewModel.retry()
        viewModel.onWindowSelected(HistoryDateWindow.LAST_7_DAYS)
        viewModel.onTagFilterSelected(FocusTag.STUDY)
        viewModel.summary()
        viewModel.onFiltersCleared()

        assertEquals(0, repository.writeCalls)
        assertEquals(1, viewModel.populated().sessions.size)
    }

    // Pure helpers.

    @Test
    fun nextCheckIsJustAfterMidnightOrAtMostTheMaximumInterval() {
        assertEquals(30_001L, HistoryViewModel.delayUntilNextCheck(millis(today, 23, 59, second = 30), utc))
        assertEquals(2L, HistoryViewModel.delayUntilNextCheck(millis(today.plusDays(1), 0, 0) - 1, utc))
        assertEquals(
            HistoryViewModel.MAX_CHECK_INTERVAL_MILLIS,
            HistoryViewModel.delayUntilNextCheck(millis(today, 12, 0), utc),
        )
        // Midnight in the given zone, not in UTC: 23:59:50 in New York.
        val newYork = ZoneId.of("America/New_York")
        assertEquals(10_001L, HistoryViewModel.delayUntilNextCheck(millis(today, 23, 59, newYork, 50), newYork))
    }

    @Test
    fun durationsSplitIntoHoursAndMinutes() {
        assertEquals(HoursMinutes(0, 0), HistoryDurations.split(0L))
        assertEquals(HoursMinutes(0, 0), HistoryDurations.split(59_999L))
        assertEquals(HoursMinutes(0, 25), HistoryDurations.split(25 * minute))
        assertEquals(HoursMinutes(1, 15), HistoryDurations.split(75 * minute))
        assertEquals(HoursMinutes(0, 0), HistoryDurations.split(-5L))
    }

    @Test
    fun barFractionsAreRelativeToTheTallestDayAndZeroForAnEmptyWeek() {
        assertEquals(List(7) { 0f }, HistoryDurations.barFractions(List(7) { 0L }))
        assertEquals(listOf(0f, 0.5f, 1f), HistoryDurations.barFractions(listOf(0L, 25L, 50L)))
    }

    // FG-09: streaks, filters and the share summary.

    private fun tagged() = arrayOf(
        completed(1, today, tag = FocusTag.STUDY),
        completed(2, today.minusDays(1), tag = FocusTag.READING),
        completed(3, today.minusDays(10), tag = FocusTag.STUDY),
        completed(4, today.minusDays(40), tag = FocusTag.CREATIVE),
        completed(5, null),
    )

    private fun HistoryViewModel.rowIds() = populated().sessions.map { it.sessionId }

    @Test
    fun theDefaultFilterShowsEverySessionWithItsTag() = runTest {
        ready(*tagged())
        val viewModel = createViewModel()
        val state = viewModel.populated()
        assertEquals(HistoryFilter(), state.filter)
        assertEquals(listOf(1L, 2L, 3L, 4L, 5L), viewModel.rowIds())
        assertEquals(
            listOf(FocusTag.STUDY, FocusTag.READING, FocusTag.STUDY, FocusTag.CREATIVE, FocusTag.GENERAL),
            state.sessions.map { it.tag },
        )
        assertEquals(125 * minute, state.matchingFocusedMillis)
    }

    @Test
    fun aDateWindowLimitsTheListButNotTheTotalsOrTheChart() = runTest {
        ready(*tagged())
        val viewModel = createViewModel()
        val before = viewModel.populated()

        viewModel.onWindowSelected(HistoryDateWindow.LAST_7_DAYS)
        assertEquals(listOf(1L, 2L), viewModel.rowIds())
        viewModel.onWindowSelected(HistoryDateWindow.LAST_30_DAYS)
        assertEquals(listOf(1L, 2L, 3L), viewModel.rowIds())

        val after = viewModel.populated()
        assertEquals(before.lifetimeCompletedCount, after.lifetimeCompletedCount)
        assertEquals(before.lifetimeFocusedMillis, after.lifetimeFocusedMillis)
        assertEquals(before.days, after.days)
        assertEquals(before.streaks, after.streaks)
        assertEquals(75 * minute, after.matchingFocusedMillis)
    }

    @Test
    fun aTagFilterAndAWindowCombineAndClearing() = runTest {
        ready(*tagged())
        val viewModel = createViewModel()

        viewModel.onTagFilterSelected(FocusTag.STUDY)
        assertEquals(listOf(1L, 3L), viewModel.rowIds())
        viewModel.onWindowSelected(HistoryDateWindow.LAST_7_DAYS)
        assertEquals(listOf(1L), viewModel.rowIds())
        viewModel.onTagFilterSelected(null)
        assertEquals(listOf(1L, 2L), viewModel.rowIds())
        viewModel.onTagFilterSelected(FocusTag.GENERAL)
        assertEquals(emptyList<Long>(), viewModel.rowIds())
        viewModel.onFiltersCleared()
        assertEquals(HistoryFilter(), viewModel.populated().filter)
        assertEquals(5, viewModel.rowIds().size)
    }

    @Test
    fun aFilterWithoutMatchesIsNotAnEmptyHistory() = runTest {
        ready(*tagged())
        val viewModel = createViewModel()
        viewModel.onTagFilterSelected(FocusTag.DEEP_WORK)
        val state = viewModel.populated()
        assertTrue(state.nothingMatches)
        assertEquals(0L, state.matchingFocusedMillis)
        assertEquals(5, state.lifetimeCompletedCount)
    }

    @Test
    fun theFilterIsKeptInTheSavedStateAndRestored() = runTest {
        ready(*tagged())
        val handle = SavedStateHandle()
        val first = createViewModel(handle)
        first.onWindowSelected(HistoryDateWindow.LAST_30_DAYS)
        first.onTagFilterSelected(FocusTag.STUDY)
        assertEquals("LAST_30_DAYS", handle[HistoryViewModel.KEY_WINDOW])
        assertEquals("STUDY", handle[HistoryViewModel.KEY_TAG])

        // A new ViewModel on the same saved state, as after process death.
        val restored = createViewModel(SavedStateHandle(mapOf(
            HistoryViewModel.KEY_WINDOW to "LAST_30_DAYS",
            HistoryViewModel.KEY_TAG to "STUDY",
        )))
        assertEquals(HistoryFilter(HistoryDateWindow.LAST_30_DAYS, FocusTag.STUDY), restored.populated().filter)
        assertEquals(listOf(1L, 3L), restored.rowIds())
    }

    @Test
    fun unknownSavedFilterNamesFallBackToTheDefault() {
        assertEquals(HistoryFilter(), HistoryViewModel.filterOf("LAST_YEAR", "SLEEP"))
        assertEquals(HistoryFilter(), HistoryViewModel.filterOf(null, null))
        assertEquals(
            HistoryFilter(HistoryDateWindow.LAST_7_DAYS, FocusTag.CREATIVE),
            HistoryViewModel.filterOf("LAST_7_DAYS", "CREATIVE"),
        )
    }

    @Test
    fun theStateCarriesTheStreaks() = runTest {
        ready(completed(1, today), completed(2, today.minusDays(1)), completed(3, today.minusDays(5)))
        val viewModel = createViewModel()
        assertEquals(FocusStreaks(currentDays = 2, bestDays = 2, activeToday = true), viewModel.populated().streaks)
        viewModel.onTagFilterSelected(FocusTag.CREATIVE)
        // Streaks ignore the filter.
        assertEquals(2, viewModel.populated().streaks.currentDays)
    }

    @Test
    fun anEmptyHistoryHasNoStreak() = runTest {
        ready()
        val viewModel = createViewModel()
        assertEquals(FocusStreaks.NONE, viewModel.ready().streaks)
    }

    @Test
    fun theWindowAndTheStreakMoveAtLocalMidnight() = runTest {
        ready(completed(1, today.minusDays(6)), completed(2, today))
        wallClock.now = millis(today, 23, 59, second = 50)
        val viewModel = createViewModel()
        viewModel.onWindowSelected(HistoryDateWindow.LAST_7_DAYS)
        assertEquals(listOf(2L, 1L), viewModel.rowIds())
        assertTrue(viewModel.populated().streaks.activeToday)

        wallClock.now = millis(today.plusDays(1), 0, 0, second = 1)
        advanceTimeBy(HistoryViewModel.MAX_CHECK_INTERVAL_MILLIS + 1)

        assertEquals(listOf(2L), viewModel.rowIds())
        val streaks = viewModel.populated().streaks
        assertFalse(streaks.activeToday)
        assertEquals(1, streaks.currentDays)
    }

    @Test
    fun aNewCompletionAppearsUnderTheActiveFilter() = runTest {
        ready(completed(1, today, tag = FocusTag.STUDY))
        val viewModel = createViewModel()
        viewModel.onTagFilterSelected(FocusTag.STUDY)
        repository.snapshot.update {
            it.copy(completedSessions = it.completedSessions + completed(2, today, tag = FocusTag.STUDY) +
                completed(3, today, tag = FocusTag.READING))
        }
        assertEquals(listOf(2L, 1L), viewModel.rowIds())
    }

    @Test
    fun theSummaryFollowsTheFilterAndIsNullUntilLoaded() = runTest {
        val viewModel = createViewModel()
        assertNull(viewModel.summary())
        repository.snapshot.value = FocusRepositoryState(status = RepositoryStatus.Failed(RepositoryError("disk")))
        assertNull(viewModel.summary())

        ready(*tagged())
        viewModel.onWindowSelected(HistoryDateWindow.LAST_30_DAYS)
        viewModel.onTagFilterSelected(FocusTag.STUDY)
        val summary = viewModel.summary()!!
        assertEquals(today, summary.today)
        assertEquals(HistoryFilter(HistoryDateWindow.LAST_30_DAYS, FocusTag.STUDY), summary.filter)
        assertEquals(listOf(1L, 3L), summary.sessions.map { it.sessionId })
        assertEquals(5, summary.lifetimeCompletedCount)
        val text = summary.toPlainText()
        assertTrue(text, text.contains("Sessions (last 30 days, Study): 2 sessions, 50 min of focus"))
    }

    @Test
    fun theSummaryReadsTodayFromTheInjectedClockAndZone() = runTest {
        ready(completed(1, today))
        val viewModel = createViewModel()
        // 23:30 UTC on the 21st is already the 22nd in Tokyo.
        wallClock.now = millis(today, 23, 30)
        zones.zone = ZoneId.of("Asia/Tokyo")
        assertEquals(today.plusDays(1), viewModel.summary()!!.today)
    }
}
