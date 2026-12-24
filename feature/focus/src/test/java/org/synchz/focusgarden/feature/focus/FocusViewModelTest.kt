package org.synchz.focusgarden.feature.focus

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import java.time.ZoneOffset
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.synchz.focusgarden.core.domain.ActiveSession
import org.synchz.focusgarden.core.domain.Clock
import org.synchz.focusgarden.core.domain.CompletedSession
import org.synchz.focusgarden.core.domain.FocusPreset
import org.synchz.focusgarden.core.domain.FocusRepositoryState
import org.synchz.focusgarden.core.domain.FocusRules
import org.synchz.focusgarden.core.domain.FocusTag
import org.synchz.focusgarden.core.domain.FocusSessionRepository
import org.synchz.focusgarden.core.domain.InterruptedSession
import org.synchz.focusgarden.core.domain.RepositoryError
import org.synchz.focusgarden.core.domain.RepositoryResult
import org.synchz.focusgarden.core.domain.RepositoryStatus
import org.synchz.focusgarden.core.domain.SessionMutationResult

@OptIn(ExperimentalCoroutinesApi::class)
class FocusViewModelTest {

    private class FakeClock(var now: Long = 0L) : Clock {
        /** How many times the clock was read. Used to show that nothing ticks while unsubscribed. */
        var reads = 0
            private set

        override fun elapsedRealtimeMillis(): Long {
            reads++
            return now
        }
    }

    /**
     * Follows the repository contract, using the domain rules and the shared fake clock. It can be
     * told to fail an operation, to wait inside one, and to report Loading or Failed.
     */
    private class FakeFocusSessionRepository(private val clock: Clock) : FocusSessionRepository {
        private val snapshot = MutableStateFlow(FocusRepositoryState())
        override val state: StateFlow<FocusRepositoryState> = snapshot
        var createdCount = 0
            private set
        var completionCount = 0
            private set
        var cancelCount = 0
            private set

        /** Names of the operations that fail with [RepositoryResult.Failed] while set. */
        val failing = mutableSetOf<String>()

        /** When set, every mutating call waits for it before it does anything. */
        var gate: CompletableDeferred<Unit>? = null

        /** Number of calls to each operation, by name, including failed ones. */
        val calls = mutableMapOf<String, Int>()

        /** What happens at [retry]: it makes the repository Ready unless this is true. */
        var retryFails = false

        fun setStatus(status: RepositoryStatus) {
            snapshot.value = snapshot.value.copy(status = status)
        }

        fun setInterrupted(sessionId: Long) {
            snapshot.value = snapshot.value.copy(
                interruptedSession = InterruptedSession(sessionId, FocusPreset.MINUTES_25),
            )
        }

        private suspend fun <T> op(name: String, body: () -> T): RepositoryResult<T> {
            calls[name] = (calls[name] ?: 0) + 1
            gate?.await()
            if (name in failing) return RepositoryResult.Failed(RepositoryError("fake $name failure"))
            return RepositoryResult.Success(body())
        }

        /** Every tag passed to [startSession], in call order. */
        val startedTags = mutableListOf<FocusTag>()

        override suspend fun startSession(preset: FocusPreset, tag: FocusTag): RepositoryResult<ActiveSession> =
            op("start") {
                startedTags += tag
                reconcile()
                snapshot.value.activeSession ?: run {
                    createdCount++
                    val started = FocusRules.start(
                        createdCount.toLong(), preset, clock.elapsedRealtimeMillis(), tag = tag,
                    )
                    snapshot.value = snapshot.value.copy(
                        activeSession = started,
                        lastAcknowledgedCompletionId = latestCompletionId(),
                        interruptedSession = null,
                    )
                    started
                }
            }

        override suspend fun pauseSession(expectedSessionId: Long) =
            mutate("pause", expectedSessionId) { s, now -> FocusRules.pause(s, now) }

        override suspend fun resumeSession(expectedSessionId: Long) =
            mutate("resume", expectedSessionId) { s, now -> FocusRules.resume(s, now) }

        override suspend fun cancelActiveSession(expectedSessionId: Long) = op("cancel") {
            val record = reconcile()
            if (record?.id == expectedSessionId) return@op SessionMutationResult.COMPLETED
            if (snapshot.value.activeSession?.id != expectedSessionId) {
                return@op SessionMutationResult.STALE_SESSION
            }
            cancelCount++
            snapshot.value = snapshot.value.copy(
                activeSession = null,
                lastAcknowledgedCompletionId = latestCompletionId(),
            )
            SessionMutationResult.APPLIED
        }

        override suspend fun acknowledgeCompletion(sessionId: Long) = op("acknowledge") {
            val current = snapshot.value
            if (current.completedSessions.none { it.id == sessionId }) return@op
            snapshot.value = current.copy(
                lastAcknowledgedCompletionId = maxOf(current.lastAcknowledgedCompletionId, sessionId),
            )
        }

        override suspend fun dismissInterruption(sessionId: Long) = op("dismiss") {
            if (snapshot.value.interruptedSession?.sessionId == sessionId) {
                snapshot.value = snapshot.value.copy(interruptedSession = null)
            }
        }

        override suspend fun completeIfExpired(): RepositoryResult<CompletedSession?> =
            op("complete") { reconcile() }

        override suspend fun retry(): RepositoryResult<Unit> {
            calls["retry"] = (calls["retry"] ?: 0) + 1
            if (retryFails) return RepositoryResult.Failed(RepositoryError("fake retry failure"))
            snapshot.value = snapshot.value.copy(status = RepositoryStatus.Ready)
            return RepositoryResult.Success(Unit)
        }

        private suspend fun mutate(
            name: String,
            expectedId: Long,
            transition: (ActiveSession, Long) -> ActiveSession?,
        ) = op(name) {
            val record = reconcile()
            if (record?.id == expectedId) return@op SessionMutationResult.COMPLETED
            val session = snapshot.value.activeSession
            if (session == null || session.id != expectedId) {
                return@op SessionMutationResult.STALE_SESSION
            }
            val next = transition(session, clock.elapsedRealtimeMillis())
                ?: return@op SessionMutationResult.REJECTED
            snapshot.value = snapshot.value.copy(activeSession = next)
            SessionMutationResult.APPLIED
        }

        private fun reconcile(): CompletedSession? {
            val s = snapshot.value.activeSession ?: return null
            val record = FocusRules.complete(s, clock.elapsedRealtimeMillis(), 0L, ZoneOffset.UTC)
                ?: return null
            snapshot.value = snapshot.value.copy(
                activeSession = null,
                completedSessions = snapshot.value.completedSessions + record,
            )
            completionCount++
            return record
        }

        private fun latestCompletionId(): Long = maxOf(
            snapshot.value.lastAcknowledgedCompletionId,
            snapshot.value.completedSessions.lastOrNull()?.id ?: 0L,
        )
    }

    private val minute = 60_000L
    private val clock = FakeClock()
    private val repository = FakeFocusSessionRepository(clock)

    /** Every store a test created, cleared in [tearDown] so no viewModelScope outlives its test. */
    private val stores = mutableListOf<ViewModelStore>()

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        // Clearing a store cancels viewModelScope, so no coroutine outlives its test.
        stores.forEach { it.clear() }
        stores.clear()
        Dispatchers.resetMain()
    }

    /**
     * Creates a ViewModel in [store], the way a screen does. Clearing the store clears the
     * ViewModel, which is what happens when a screen is closed for good.
     */
    private fun newViewModel(store: ViewModelStore = ViewModelStore()): FocusViewModel {
        stores += store
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                FocusViewModel(repository, clock, tickIntervalMillis = 1_000L) as T
        }
        return ViewModelProvider(store, factory).get(FocusViewModel::class.java)
    }

    /**
     * Subscribes to the state flow until the returned job is cancelled. The state uses
     * WhileSubscribed, so without a collector its value stays stale. The collector runs on an
     * unconfined dispatcher so it is active before the first assertion.
     */
    private fun TestScope.startCollecting(viewModel: FocusViewModel): Job =
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }

    /** Creates the ViewModel and keeps its state flow subscribed for the rest of the test. */
    private fun TestScope.createViewModel(): FocusViewModel =
        newViewModel().also { startCollecting(it) }

    /**
     * Stops the collector and lets virtual time pass beyond the 5 second WhileSubscribed timeout,
     * so the upstream flow and the ticker are really cancelled.
     */
    private fun TestScope.unsubscribe(collector: Job) {
        collector.cancel()
        advanceTimeBy(6_000L)
        runCurrent()
    }

    /** Moves both the fake clock and virtual time, as real time would. */
    private fun TestScope.passTime(millis: Long) {
        clock.now += millis
        advanceTimeBy(millis)
    }

    private fun FocusViewModel.tapPause() = onPauseClicked(uiState.value.sessionId!!)
    private fun FocusViewModel.tapResume() = onResumeClicked(uiState.value.sessionId!!)
    private fun FocusViewModel.tapCancel() = onCancelClicked(uiState.value.sessionId!!)

    @Test
    fun initialStateIsIdleWithTwentyFiveMinutesSelected() = runTest {
        val state = createViewModel().uiState.value

        assertEquals(FocusPreset.entries, state.presets)
        assertEquals(FocusPreset.MINUTES_25, state.selectedPreset)
        assertEquals(FocusStatus.IDLE, state.status)
        assertEquals(25 * minute, state.remainingMillis)
        assertTrue(state.canStart)
        assertFalse(state.canPause || state.canResume || state.canCancel)
        assertNull(state.pendingCancelSessionId)
    }

    @Test
    fun selectingAPresetUpdatesTheIdleCountdown() = runTest {
        val viewModel = createViewModel()

        viewModel.onPresetSelected(FocusPreset.MINUTES_50)

        assertEquals(FocusPreset.MINUTES_50, viewModel.uiState.value.selectedPreset)
        assertEquals(50 * minute, viewModel.uiState.value.remainingMillis)
    }

    @Test
    fun startingUsesTheSelectedPresetAndRuns() = runTest {
        val viewModel = createViewModel()
        viewModel.onPresetSelected(FocusPreset.MINUTES_15)

        viewModel.onStartClicked()

        val state = viewModel.uiState.value
        assertEquals(FocusStatus.RUNNING, state.status)
        assertEquals(FocusPreset.MINUTES_15, state.selectedPreset)
        assertEquals(15 * minute, state.remainingMillis)
        assertEquals(1L, state.sessionId)
        assertTrue(state.canPause && state.canCancel)
        assertFalse(state.canStart || state.canResume)
    }

    @Test
    fun startingWhileASessionIsActiveDoesNotStartAnother() = runTest {
        val viewModel = createViewModel()
        viewModel.onStartClicked()

        viewModel.onStartClicked()

        assertEquals(1, repository.createdCount)
    }

    @Test
    fun remainingTimeFollowsTheClockOnEachTick() = runTest {
        val viewModel = createViewModel()
        viewModel.onStartClicked()

        passTime(3_000L)

        assertEquals(25 * minute - 3_000L, viewModel.uiState.value.remainingMillis)
        assertTrue(viewModel.uiState.value.progress > 0f)
    }

    @Test
    fun remainingTimeIsNotCountedTickByTick() = runTest {
        val viewModel = createViewModel()
        viewModel.onStartClicked()

        // The clock jumps 10 minutes but only one tick fires.
        clock.now += 10 * minute
        advanceTimeBy(1_001L)

        assertEquals(15 * minute, viewModel.uiState.value.remainingMillis)
    }

    @Test
    fun pausingFreezesTheCountdown() = runTest {
        val viewModel = createViewModel()
        viewModel.onStartClicked()
        passTime(5_000L)

        viewModel.tapPause()
        val frozen = viewModel.uiState.value.remainingMillis
        passTime(60_000L)

        val state = viewModel.uiState.value
        assertEquals(FocusStatus.PAUSED, state.status)
        assertEquals(25 * minute - 5_000L, frozen)
        assertEquals(frozen, state.remainingMillis)
        assertTrue(state.canResume && state.canCancel)
        assertFalse(state.canPause || state.canStart)
    }

    @Test
    fun resumingContinuesFromWhereItPaused() = runTest {
        val viewModel = createViewModel()
        viewModel.onStartClicked()
        passTime(5_000L)
        viewModel.tapPause()
        passTime(60_000L)

        viewModel.tapResume()
        passTime(2_000L)

        val state = viewModel.uiState.value
        assertEquals(FocusStatus.RUNNING, state.status)
        assertEquals(25 * minute - 7_000L, state.remainingMillis)
    }

    @Test
    fun theSessionCompletesAtExpiryAfterAdvancingTime() = runTest {
        val viewModel = createViewModel()
        viewModel.onPresetSelected(FocusPreset.MINUTES_1)
        viewModel.onStartClicked()

        passTime(59_000L)
        assertEquals(FocusStatus.RUNNING, viewModel.uiState.value.status)
        passTime(2_000L)

        val state = viewModel.uiState.value
        assertEquals(FocusStatus.COMPLETED, state.status)
        assertEquals(0L, state.remainingMillis)
        assertEquals(1f, state.progress, 0f)
        assertEquals(1, repository.completionCount)
    }

    @Test
    fun noFurtherCompletionsAreRecordedAfterExpiry() = runTest {
        val viewModel = createViewModel()
        viewModel.onPresetSelected(FocusPreset.MINUTES_1)
        viewModel.onStartClicked()
        passTime(61_000L)

        viewModel.onForegrounded()
        viewModel.onForegrounded()
        passTime(30_000L)

        assertEquals(1, repository.completionCount)
    }

    @Test
    fun foregroundingBeforeExpiryChangesNothing() = runTest {
        val viewModel = createViewModel()
        viewModel.onStartClicked()
        passTime(10_000L)

        viewModel.onForegrounded()

        assertEquals(FocusStatus.RUNNING, viewModel.uiState.value.status)
        assertEquals(0, repository.completionCount)
    }

    @Test
    fun foregroundingRefreshesTheRemainingTimeWithoutWaitingForATick() = runTest {
        val viewModel = createViewModel()
        viewModel.onStartClicked()
        // Time passes on the clock but no tick has fired yet.
        clock.now += 10_000L
        assertEquals(25 * minute, viewModel.uiState.value.remainingMillis)

        viewModel.onForegrounded()

        assertEquals(25 * minute - 10_000L, viewModel.uiState.value.remainingMillis)
        assertEquals(FocusStatus.RUNNING, viewModel.uiState.value.status)
    }

    @Test
    fun startingAgainAfterCompletionBeginsANewSession() = runTest {
        val viewModel = createViewModel()
        viewModel.onPresetSelected(FocusPreset.MINUTES_1)
        viewModel.onStartClicked()
        passTime(61_000L)

        viewModel.onStartClicked()

        assertEquals(FocusStatus.RUNNING, viewModel.uiState.value.status)
        assertEquals(2, repository.createdCount)
        assertEquals(1, repository.completionCount)
    }

    @Test
    fun aNewCollectorOnTheSameViewModelSeesTheRunningSession() = runTest {
        val viewModel = createViewModel()
        viewModel.onStartClicked()
        passTime(5_000L)

        // A configuration change keeps the ViewModel. Only the collector is replaced.
        var latest: FocusUiState? = null
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect { latest = it }
        }

        assertEquals(FocusStatus.RUNNING, latest?.status)
        assertEquals(25 * minute - 5_000L, latest?.remainingMillis)
    }

    // B01: cancel confirmation.

    @Test
    fun tappingCancelOpensTheConfirmationAndChangesNothingElse() = runTest {
        val viewModel = createViewModel()
        viewModel.onStartClicked()

        viewModel.tapCancel()

        val state = viewModel.uiState.value
        assertEquals(1L, state.pendingCancelSessionId)
        assertEquals(FocusStatus.RUNNING, state.status)
        assertEquals(0, repository.cancelCount)
    }

    @Test
    fun dismissingTheConfirmationKeepsTheSession() = runTest {
        val viewModel = createViewModel()
        viewModel.onStartClicked()
        passTime(5_000L)
        viewModel.tapCancel()

        viewModel.onCancelDismissed()

        val state = viewModel.uiState.value
        assertNull(state.pendingCancelSessionId)
        assertEquals(FocusStatus.RUNNING, state.status)
        assertEquals(25 * minute - 5_000L, state.remainingMillis)
        assertEquals(0, repository.cancelCount)
        assertEquals(0, repository.completionCount)
    }

    @Test
    fun confirmingTheCancelClearsTheSessionWithNoCompletionRecord() = runTest {
        val viewModel = createViewModel()
        viewModel.onStartClicked()
        passTime(5_000L)
        viewModel.tapCancel()

        viewModel.onCancelConfirmed()

        val state = viewModel.uiState.value
        assertEquals(FocusStatus.IDLE, state.status)
        assertNull(state.pendingCancelSessionId)
        assertTrue(state.canStart)
        assertNull(repository.state.value.activeSession)
        assertEquals(emptyList<CompletedSession>(), repository.state.value.completedSessions)
        assertEquals(1, repository.cancelCount)
        assertEquals(0, repository.completionCount)
    }

    @Test
    fun confirmingAfterTheSessionExpiredKeepsExactlyOneCompletionAndNoCancellation() = runTest {
        val viewModel = createViewModel()
        viewModel.onPresetSelected(FocusPreset.MINUTES_1)
        viewModel.onStartClicked()
        viewModel.tapCancel()
        // The time runs out while the dialog is open and no tick has fired yet.
        clock.now += 2 * minute

        viewModel.onCancelConfirmed()

        val state = viewModel.uiState.value
        assertEquals(FocusStatus.COMPLETED, state.status)
        assertNull(state.pendingCancelSessionId)
        assertEquals(1, repository.completionCount)
        assertEquals(1, repository.state.value.completedSessions.size)
        assertEquals(0, repository.cancelCount)
    }

    @Test
    fun theConfirmationClosesWhenTheSessionExpiresWhileItIsOpen() = runTest {
        val viewModel = createViewModel()
        viewModel.onPresetSelected(FocusPreset.MINUTES_1)
        viewModel.onStartClicked()
        viewModel.tapCancel()
        assertNotNull(viewModel.uiState.value.pendingCancelSessionId)

        passTime(61_000L)

        val state = viewModel.uiState.value
        assertEquals(FocusStatus.COMPLETED, state.status)
        assertNull(state.pendingCancelSessionId)
        viewModel.onCancelConfirmed()
        assertEquals(1, repository.completionCount)
        assertEquals(0, repository.cancelCount)
    }

    @Test
    fun theConfirmationSurvivesANewCollectorOnTheSameViewModel() = runTest {
        val viewModel = createViewModel()
        viewModel.onStartClicked()
        viewModel.tapCancel()

        var latest: FocusUiState? = null
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect { latest = it }
        }

        assertEquals(1L, latest?.pendingCancelSessionId)
    }

    @Test
    fun anOldConfirmationCannotCancelALaterSession() = runTest {
        val viewModel = createViewModel()
        viewModel.onPresetSelected(FocusPreset.MINUTES_1)
        viewModel.onStartClicked()
        viewModel.tapCancel()
        passTime(61_000L)
        // The second session is started behind the dialog's back, so the dialog target is old.
        repository.startSession(FocusPreset.MINUTES_25)
        assertEquals(2L, viewModel.uiState.value.sessionId)

        viewModel.onCancelConfirmed()

        assertEquals(2L, repository.state.value.activeSession?.id)
        assertEquals(0, repository.cancelCount)
    }

    // B02: completion acknowledgement lives in the repository.

    @Test
    fun cancellingTheNextSessionDoesNotShowTheOldCompletionAgain() = runTest {
        val viewModel = createViewModel()
        viewModel.onPresetSelected(FocusPreset.MINUTES_1)
        viewModel.onStartClicked()
        passTime(61_000L)
        viewModel.onStartClicked()

        viewModel.tapCancel()
        viewModel.onCancelConfirmed()

        assertEquals(FocusStatus.IDLE, viewModel.uiState.value.status)
    }

    @Test
    fun aRecreatedViewModelDoesNotReplayACompletionThatWasAlreadySuperseded() = runTest {
        val store = ViewModelStore()
        val first = newViewModel(store)
        val collector = startCollecting(first)
        first.onPresetSelected(FocusPreset.MINUTES_1)
        first.onStartClicked()
        passTime(61_000L)
        assertEquals(FocusStatus.COMPLETED, first.uiState.value.status)
        // Start B, cancel it before it expires, and see Idle.
        first.onStartClicked()
        passTime(10_000L)
        first.tapCancel()
        first.onCancelConfirmed()
        assertEquals(FocusStatus.IDLE, first.uiState.value.status)

        collector.cancel()
        store.clear()
        val recreated = newViewModel(ViewModelStore())
        startCollecting(recreated)

        assertEquals(FocusStatus.IDLE, recreated.uiState.value.status)
        assertEquals(1, repository.completionCount)
    }

    @Test
    fun aRecreatedViewModelStillShowsACompletionThatWasNotAcknowledged() = runTest {
        val store = ViewModelStore()
        val first = newViewModel(store)
        val collector = startCollecting(first)
        first.onPresetSelected(FocusPreset.MINUTES_1)
        first.onStartClicked()
        passTime(61_000L)
        assertEquals(FocusStatus.COMPLETED, first.uiState.value.status)

        collector.cancel()
        store.clear()
        val recreated = newViewModel(ViewModelStore())
        val recreatedCollector = startCollecting(recreated)

        assertEquals(FocusStatus.COMPLETED, recreated.uiState.value.status)

        // Once it is dismissed it stays dismissed after another recreation.
        recreated.onCompletionDismissed()
        assertEquals(FocusStatus.IDLE, recreated.uiState.value.status)
        recreatedCollector.cancel()
        val third = newViewModel(ViewModelStore())
        startCollecting(third)
        assertEquals(FocusStatus.IDLE, third.uiState.value.status)
        assertEquals(1, repository.completionCount)
    }

    // N01: choosing a different length after a completion.

    @Test
    fun selectingAPresetAfterCompletionAcknowledgesItAndShowsTheSelectedDuration() = runTest {
        val viewModel = createViewModel()
        viewModel.onPresetSelected(FocusPreset.MINUTES_1)
        viewModel.onStartClicked()
        passTime(61_000L)
        assertEquals(FocusStatus.COMPLETED, viewModel.uiState.value.status)

        viewModel.onPresetSelected(FocusPreset.MINUTES_50)

        val state = viewModel.uiState.value
        assertEquals(FocusStatus.IDLE, state.status)
        assertEquals(FocusPreset.MINUTES_50, state.selectedPreset)
        assertEquals(50 * minute, state.remainingMillis)
        assertNull(repository.state.value.unacknowledgedCompletion)
    }

    @Test
    fun dismissingTheCompletionReturnsToIdle() = runTest {
        val viewModel = createViewModel()
        viewModel.onPresetSelected(FocusPreset.MINUTES_1)
        viewModel.onStartClicked()
        passTime(61_000L)

        viewModel.onCompletionDismissed()

        assertEquals(FocusStatus.IDLE, viewModel.uiState.value.status)
        assertEquals(FocusPreset.MINUTES_1, viewModel.uiState.value.selectedPreset)
    }

    // B03: a tap meant for session A must not change session B.

    private fun TestScope.completeFirstAndStartSecond(viewModel: FocusViewModel) {
        viewModel.onPresetSelected(FocusPreset.MINUTES_1)
        viewModel.onStartClicked()
        passTime(61_000L)
        viewModel.onPresetSelected(FocusPreset.MINUTES_25)
        viewModel.onStartClicked()
    }

    @Test
    fun aStalePauseForTheFirstSessionDoesNotPauseTheSecond() = runTest {
        val viewModel = createViewModel()
        completeFirstAndStartSecond(viewModel)

        viewModel.onPauseClicked(1L)

        assertEquals(2L, viewModel.uiState.value.sessionId)
        assertEquals(FocusStatus.RUNNING, viewModel.uiState.value.status)
    }

    @Test
    fun aStaleResumeForTheFirstSessionDoesNotResumeTheSecond() = runTest {
        val viewModel = createViewModel()
        completeFirstAndStartSecond(viewModel)
        viewModel.tapPause()

        viewModel.onResumeClicked(1L)

        assertEquals(FocusStatus.PAUSED, viewModel.uiState.value.status)
    }

    @Test
    fun aStaleCancelForTheFirstSessionDoesNotCancelTheSecond() = runTest {
        val viewModel = createViewModel()
        completeFirstAndStartSecond(viewModel)

        viewModel.onCancelClicked(1L)
        // The dialog is about session 1, which is not the active session, so it is not shown.
        assertNull(viewModel.uiState.value.pendingCancelSessionId)
        viewModel.onCancelConfirmed()

        assertEquals(FocusStatus.RUNNING, viewModel.uiState.value.status)
        assertEquals(2L, viewModel.uiState.value.sessionId)
        assertEquals(0, repository.cancelCount)
    }

    // B04: lifecycle. The collector goes away, the timeout passes, the upstream and ticker stop.

    @Test
    fun aRunningSessionIsCorrectAfterAllCollectorsStoppedBeyondTheTimeout() = runTest {
        val viewModel = newViewModel()
        val collector = startCollecting(viewModel)
        viewModel.onStartClicked()
        val readsBeforeTicks = clock.reads
        passTime(3_000L)
        assertTrue("the ticker reads the clock while subscribed", clock.reads > readsBeforeTicks)

        unsubscribe(collector)
        val readsWhenStopped = clock.reads
        clock.now += 10 * minute
        advanceTimeBy(10 * minute)
        runCurrent()

        assertEquals("no ticker while unsubscribed", readsWhenStopped, clock.reads)
        assertEquals(0, repository.completionCount)
        startCollecting(viewModel)
        assertEquals(FocusStatus.RUNNING, viewModel.uiState.value.status)
        assertEquals(25 * minute - clock.now, viewModel.uiState.value.remainingMillis)
    }

    @Test
    fun anExpiredSessionIsCompletedOnceAfterResubscribingAndForegrounding() = runTest {
        val viewModel = newViewModel()
        val collector = startCollecting(viewModel)
        viewModel.onPresetSelected(FocusPreset.MINUTES_1)
        viewModel.onStartClicked()
        passTime(1_000L)

        unsubscribe(collector)
        val readsWhenStopped = clock.reads
        clock.now += 5 * minute
        advanceTimeBy(5 * minute)
        runCurrent()

        // Nothing ticked, so the expiry is not noticed while unsubscribed.
        assertEquals("no ticker while unsubscribed", readsWhenStopped, clock.reads)
        assertEquals(0, repository.completionCount)
        assertNotNull(repository.state.value.activeSession)

        startCollecting(viewModel)
        runCurrent()
        viewModel.onForegrounded()
        viewModel.onForegrounded()
        runCurrent()

        assertEquals(FocusStatus.COMPLETED, viewModel.uiState.value.status)
        assertEquals(1, repository.completionCount)
        assertEquals(1, repository.state.value.completedSessions.size)
    }

    @Test
    fun aPausedSessionAccumulatesNoTimeWhileCollectorsAreStopped() = runTest {
        val viewModel = newViewModel()
        val collector = startCollecting(viewModel)
        viewModel.onStartClicked()
        passTime(5_000L)
        viewModel.tapPause()

        unsubscribe(collector)
        val readsWhenStopped = clock.reads
        clock.now += 120 * minute
        advanceTimeBy(120 * minute)
        runCurrent()

        assertEquals("no ticker while unsubscribed", readsWhenStopped, clock.reads)
        startCollecting(viewModel)
        runCurrent()
        assertEquals(FocusStatus.PAUSED, viewModel.uiState.value.status)
        assertEquals(25 * minute - 5_000L, viewModel.uiState.value.remainingMillis)
        assertEquals(0, repository.completionCount)

        viewModel.tapResume()
        passTime(2_000L)
        assertEquals(25 * minute - 7_000L, viewModel.uiState.value.remainingMillis)
    }

    @Test
    fun foregroundingAfterALongGapWithNoCollectorsCompletesTheSession() = runTest {
        val viewModel = newViewModel()
        val collector = startCollecting(viewModel)
        viewModel.onPresetSelected(FocusPreset.MINUTES_15)
        viewModel.onStartClicked()
        unsubscribe(collector)
        // The app was in the background: the clock moved and nothing was collecting or ticking.
        clock.now += 3 * 60 * minute
        advanceTimeBy(3 * 60 * minute)

        viewModel.onForegrounded()
        runCurrent()

        assertEquals(1, repository.completionCount)
        startCollecting(viewModel)
        assertEquals(FocusStatus.COMPLETED, viewModel.uiState.value.status)
        assertEquals(1, repository.completionCount)
    }

    @Test
    fun aRecreatedViewModelOnTheSameRepositoryShowsTheRunningSession() = runTest {
        val store = ViewModelStore()
        val first = newViewModel(store)
        val collector = startCollecting(first)
        first.onStartClicked()
        passTime(5_000L)

        // The screen is destroyed for good: its ViewModel is cleared. The repository stays.
        collector.cancel()
        store.clear()
        val second = newViewModel(ViewModelStore())
        startCollecting(second)

        assertEquals(FocusStatus.RUNNING, second.uiState.value.status)
        assertEquals(25 * minute - 5_000L, second.uiState.value.remainingMillis)
        assertEquals(1, repository.createdCount)
    }

    // Loading, failures and the interruption notice

    @Test
    fun theScreenIsLoadingUntilTheRepositoryIsReadyAndStartIsUnavailable() = runTest {
        repository.setStatus(RepositoryStatus.Loading)
        val viewModel = createViewModel()

        val loading = viewModel.uiState.value
        assertEquals(FocusStatus.LOADING, loading.status)
        assertFalse(loading.canStart)

        viewModel.onStartClicked()
        assertEquals(0, repository.createdCount)
        assertNull(repository.state.value.activeSession)

        repository.setStatus(RepositoryStatus.Ready)
        assertEquals(FocusStatus.IDLE, viewModel.uiState.value.status)
        assertTrue(viewModel.uiState.value.canStart)
    }

    @Test
    fun theFirstStateBeforeAnyEmissionIsLoadingNotIdle() = runTest {
        val viewModel = newViewModel()

        assertEquals(FocusStatus.LOADING, viewModel.uiState.value.status)
    }

    @Test
    fun aStoredSessionIsNeverPrecededByIdle() = runTest {
        // A session is stored, and the repository has not finished loading it.
        repository.startSession(FocusPreset.MINUTES_25)
        repository.setStatus(RepositoryStatus.Loading)
        val seen = mutableListOf<FocusStatus>()
        val viewModel = newViewModel()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect { seen += it.status }
        }

        repository.setStatus(RepositoryStatus.Ready)

        assertEquals(FocusStatus.LOADING, seen.first())
        assertFalse(FocusStatus.IDLE in seen)
        assertEquals(FocusStatus.RUNNING, seen.last())
    }

    @Test
    fun aFailedInitialLoadShowsErrorAndRetrySucceeds() = runTest {
        repository.setStatus(RepositoryStatus.Failed(RepositoryError("disk")))
        repository.retryFails = true
        val viewModel = createViewModel()
        assertEquals(FocusStatus.ERROR, viewModel.uiState.value.status)
        assertFalse(viewModel.uiState.value.canStart)

        viewModel.onRetryClicked()
        assertEquals(FocusStatus.ERROR, viewModel.uiState.value.status)
        assertEquals(1, repository.calls["retry"])

        repository.retryFails = false
        viewModel.onRetryClicked()
        assertEquals(FocusStatus.IDLE, viewModel.uiState.value.status)
        assertNull(viewModel.uiState.value.operationError)
    }

    @Test
    fun aFailedStartShowsTheErrorAndDoesNotClaimASession() = runTest {
        val viewModel = createViewModel()
        repository.failing += "start"

        viewModel.onStartClicked()

        val state = viewModel.uiState.value
        assertEquals(FocusOperation.START, state.operationError)
        assertEquals(FocusStatus.IDLE, state.status)
        assertNull(repository.state.value.activeSession)

        repository.failing -= "start"
        viewModel.onStartClicked()
        assertEquals(FocusStatus.RUNNING, viewModel.uiState.value.status)
        assertNull(viewModel.uiState.value.operationError)
    }

    @Test
    fun aFailedPauseResumeAndCancelEachShowTheirErrorAndKeepTheSession() = runTest {
        val viewModel = createViewModel()
        viewModel.onStartClicked()

        repository.failing += "pause"
        viewModel.tapPause()
        assertEquals(FocusOperation.PAUSE, viewModel.uiState.value.operationError)
        assertEquals(FocusStatus.RUNNING, viewModel.uiState.value.status)
        repository.failing -= "pause"
        viewModel.tapPause()
        assertEquals(FocusStatus.PAUSED, viewModel.uiState.value.status)
        assertNull(viewModel.uiState.value.operationError)

        repository.failing += "resume"
        viewModel.tapResume()
        assertEquals(FocusOperation.RESUME, viewModel.uiState.value.operationError)
        assertEquals(FocusStatus.PAUSED, viewModel.uiState.value.status)
        repository.failing -= "resume"

        repository.failing += "cancel"
        viewModel.tapCancel()
        viewModel.onCancelConfirmed()
        assertEquals(FocusOperation.CANCEL, viewModel.uiState.value.operationError)
        assertNotNull(repository.state.value.activeSession)
        assertEquals(0, repository.cancelCount)
    }

    @Test
    fun aFailedCompletionIsReportedAndRetriedByTheTickerWithoutCrashing() = runTest {
        val viewModel = createViewModel()
        viewModel.onStartClicked()
        repository.failing += "complete"

        passTime(26 * minute)

        assertEquals(FocusOperation.COMPLETE, viewModel.uiState.value.operationError)
        assertNotNull(repository.state.value.activeSession)
        assertEquals(0, repository.completionCount)

        repository.failing -= "complete"
        passTime(2_000L)
        assertEquals(1, repository.completionCount)
        assertNull(viewModel.uiState.value.operationError)
        assertEquals(FocusStatus.COMPLETED, viewModel.uiState.value.status)
    }

    @Test
    fun foregroundingWhileCompletionFailsReportsTheErrorAndCarriesOn() = runTest {
        val viewModel = createViewModel()
        viewModel.onStartClicked()
        clock.now += 30 * minute
        repository.failing += "complete"

        viewModel.onForegrounded()

        assertEquals(FocusOperation.COMPLETE, viewModel.uiState.value.operationError)
        repository.failing -= "complete"
        viewModel.onForegrounded()
        assertEquals(FocusStatus.COMPLETED, viewModel.uiState.value.status)
    }

    @Test
    fun foregroundingAfterAFailedLoadTriesTheLoadAgain() = runTest {
        repository.setStatus(RepositoryStatus.Failed(RepositoryError("disk")))
        val viewModel = createViewModel()

        viewModel.onForegrounded()

        assertEquals(1, repository.calls["retry"])
        assertEquals(FocusStatus.IDLE, viewModel.uiState.value.status)
    }

    @Test
    fun aSlowStartDoesNotChangeTheStateUntilItFinishes() = runTest {
        val viewModel = createViewModel()
        val gate = CompletableDeferred<Unit>()
        repository.gate = gate

        viewModel.onStartClicked()
        assertEquals(FocusStatus.IDLE, viewModel.uiState.value.status)
        assertNull(viewModel.uiState.value.operationError)

        gate.complete(Unit)
        runCurrent()
        assertEquals(FocusStatus.RUNNING, viewModel.uiState.value.status)
    }

    @Test
    fun theInterruptionNoticeIsShownUntilDismissed() = runTest {
        repository.setInterrupted(sessionId = 4)
        val viewModel = createViewModel()
        assertEquals(4L, viewModel.uiState.value.interruptedSessionId)
        assertEquals(FocusStatus.IDLE, viewModel.uiState.value.status)

        viewModel.onInterruptionDismissed()

        assertNull(viewModel.uiState.value.interruptedSessionId)
        assertNull(repository.state.value.interruptedSession)
        viewModel.onInterruptionDismissed() // nothing left to dismiss, nothing happens
        assertEquals(1, repository.calls["dismiss"])
    }

    @Test
    fun aFailedDismissKeepsTheNoticeAndShowsAnError() = runTest {
        repository.setInterrupted(sessionId = 4)
        val viewModel = createViewModel()
        repository.failing += "dismiss"

        viewModel.onInterruptionDismissed()

        assertEquals(4L, viewModel.uiState.value.interruptedSessionId)
        assertEquals(FocusOperation.DISMISS_NOTICE, viewModel.uiState.value.operationError)
    }

    // Tags

    @Test
    fun theInitialTagIsGeneralWithEveryTagOffered() = runTest {
        val state = createViewModel().uiState.value
        assertEquals(FocusTag.entries, state.tags)
        assertEquals(FocusTag.GENERAL, state.selectedTag)
    }

    @Test
    fun selectingATagUpdatesTheIdleState() = runTest {
        val viewModel = createViewModel()
        viewModel.onTagSelected(FocusTag.CREATIVE)
        assertEquals(FocusTag.CREATIVE, viewModel.uiState.value.selectedTag)
        assertEquals(FocusStatus.IDLE, viewModel.uiState.value.status)
    }

    @Test
    fun startingPassesTheSelectedTagToTheRepository() = runTest {
        val viewModel = createViewModel()
        viewModel.onTagSelected(FocusTag.DEEP_WORK)
        viewModel.onStartClicked()
        assertEquals(listOf(FocusTag.DEEP_WORK), repository.startedTags)
        assertEquals(FocusTag.DEEP_WORK, repository.state.value.activeSession?.tag)
        assertEquals(FocusTag.DEEP_WORK, viewModel.uiState.value.selectedTag)
    }

    @Test
    fun startingWithoutChoosingUsesGeneral() = runTest {
        val viewModel = createViewModel()
        viewModel.onStartClicked()
        assertEquals(listOf(FocusTag.GENERAL), repository.startedTags)
    }

    @Test
    fun anActiveSessionShowsItsOwnTagNotTheChoice() = runTest {
        // A session started elsewhere (or before recreation) with Study.
        repository.startSession(FocusPreset.MINUTES_25, FocusTag.STUDY)
        val viewModel = createViewModel()
        assertEquals(FocusStatus.RUNNING, viewModel.uiState.value.status)
        assertEquals(FocusTag.STUDY, viewModel.uiState.value.selectedTag)
    }

    @Test
    fun aRecreatedViewModelShowsTheStoredSessionTag() = runTest {
        val first = newViewModel()
        val collector = startCollecting(first)
        first.onTagSelected(FocusTag.READING)
        first.onStartClicked()
        first.tapPause()
        unsubscribe(collector)

        val second = createViewModel()
        assertEquals(FocusStatus.PAUSED, second.uiState.value.status)
        assertEquals(FocusTag.READING, second.uiState.value.selectedTag)
    }

    @Test
    fun selectingATagWhileASessionIsActiveIsIgnored() = runTest {
        val viewModel = createViewModel()
        viewModel.onTagSelected(FocusTag.STUDY)
        viewModel.onStartClicked()
        viewModel.onTagSelected(FocusTag.CREATIVE)
        assertEquals(FocusTag.STUDY, viewModel.uiState.value.selectedTag)
        viewModel.tapPause()
        viewModel.onTagSelected(FocusTag.CREATIVE)
        assertEquals(FocusTag.STUDY, viewModel.uiState.value.selectedTag)
        assertEquals(FocusTag.STUDY, repository.state.value.activeSession?.tag)
    }

    @Test
    fun theChoiceIsBackAfterCancelAndUsableAfterCompletion() = runTest {
        val viewModel = createViewModel()
        viewModel.onPresetSelected(FocusPreset.MINUTES_1)
        viewModel.onTagSelected(FocusTag.READING)
        viewModel.onStartClicked()
        viewModel.tapCancel()
        viewModel.onCancelConfirmed()
        assertEquals(FocusStatus.IDLE, viewModel.uiState.value.status)
        assertEquals(FocusTag.READING, viewModel.uiState.value.selectedTag)

        viewModel.onStartClicked()
        passTime(61_000L)
        assertEquals(FocusStatus.COMPLETED, viewModel.uiState.value.status)
        assertEquals(FocusTag.READING, repository.state.value.completedSessions.last().tag)
        // Choosing a tag on the completion screen dismisses it, like choosing a length.
        viewModel.onTagSelected(FocusTag.GENERAL)
        assertEquals(FocusStatus.IDLE, viewModel.uiState.value.status)
        assertEquals(FocusTag.GENERAL, viewModel.uiState.value.selectedTag)
    }

    @Test
    fun aFailedStartKeepsTheSelectedTag() = runTest {
        val viewModel = createViewModel()
        viewModel.onTagSelected(FocusTag.CREATIVE)
        repository.failing += "start"
        viewModel.onStartClicked()
        assertEquals(FocusOperation.START, viewModel.uiState.value.operationError)
        assertEquals(FocusStatus.IDLE, viewModel.uiState.value.status)
        assertEquals(FocusTag.CREATIVE, viewModel.uiState.value.selectedTag)
        repository.failing -= "start"
        viewModel.onStartClicked()
        assertEquals(listOf(FocusTag.CREATIVE), repository.startedTags)
    }
}
