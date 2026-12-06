package org.synchz.focusgarden.feature.focus

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.synchz.focusgarden.core.domain.ActiveSession
import org.synchz.focusgarden.core.domain.Clock
import org.synchz.focusgarden.core.domain.CompletedSession
import org.synchz.focusgarden.core.domain.FocusPreset
import org.synchz.focusgarden.core.domain.FocusRules
import org.synchz.focusgarden.core.domain.FocusSessionRepository

@OptIn(ExperimentalCoroutinesApi::class)
class FocusViewModelTest {

    private class FakeClock(var now: Long = 0L) : Clock {
        override fun elapsedRealtimeMillis(): Long = now
    }

    /** Follows the repository contract, using the domain rules and the shared fake clock. */
    private class FakeFocusSessionRepository(private val clock: Clock) : FocusSessionRepository {
        private val active = MutableStateFlow<ActiveSession?>(null)
        private val completed = MutableStateFlow<List<CompletedSession>>(emptyList())
        var createdCount = 0
            private set
        var completionCount = 0
            private set

        override val activeSession: Flow<ActiveSession?> = active
        override val completedSessions: Flow<List<CompletedSession>> = completed

        override suspend fun startSession(preset: FocusPreset): ActiveSession {
            completeIfExpired()
            active.value?.let { return it }
            createdCount++
            return FocusRules.start(createdCount.toLong(), preset, clock.elapsedRealtimeMillis())
                .also { active.value = it }
        }

        override suspend fun pauseSession() {
            if (completeIfExpired() != null) return
            val s = active.value ?: return
            FocusRules.pause(s, clock.elapsedRealtimeMillis())?.let { active.value = it }
        }

        override suspend fun resumeSession() {
            if (completeIfExpired() != null) return
            val s = active.value ?: return
            FocusRules.resume(s, clock.elapsedRealtimeMillis())?.let { active.value = it }
        }

        override suspend fun cancelActiveSession() {
            if (completeIfExpired() != null) return
            active.value = null
        }

        override suspend fun completeIfExpired(): CompletedSession? {
            val s = active.value ?: return null
            val record = FocusRules.complete(s, clock.elapsedRealtimeMillis()) ?: return null
            active.value = null
            completed.value = completed.value + record
            completionCount++
            return record
        }
    }

    private val minute = 60_000L
    private val clock = FakeClock()
    private val repository = FakeFocusSessionRepository(clock)

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    /**
     * Creates the ViewModel and keeps its state flow subscribed for the duration of the test.
     * The state uses WhileSubscribed, so without a collector its value stays at the initial state.
     * The collector runs on an unconfined dispatcher so it is active before the first assertion.
     */
    private fun TestScope.createViewModel(): FocusViewModel {
        val viewModel = FocusViewModel(repository, clock, tickIntervalMillis = 1_000L)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }
        return viewModel
    }

    /** Moves both the fake clock and virtual time, as real time would. */
    private fun TestScope.passTime(millis: Long) {
        clock.now += millis
        advanceTimeBy(millis)
    }

    @Test
    fun initialStateIsIdleWithTwentyFiveMinutesSelected() = runTest {
        val state = createViewModel().uiState.value

        assertEquals(FocusPreset.entries, state.presets)
        assertEquals(FocusPreset.MINUTES_25, state.selectedPreset)
        assertEquals(FocusStatus.IDLE, state.status)
        assertEquals(25 * minute, state.remainingMillis)
        assertTrue(state.canStart)
        assertFalse(state.canPause || state.canResume || state.canCancel)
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

        viewModel.onPauseClicked()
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
        viewModel.onPauseClicked()
        passTime(60_000L)

        viewModel.onResumeClicked()
        passTime(2_000L)

        val state = viewModel.uiState.value
        assertEquals(FocusStatus.RUNNING, state.status)
        assertEquals(25 * minute - 7_000L, state.remainingMillis)
    }

    @Test
    fun cancellingReturnsToIdleWithNoCompletion() = runTest {
        val viewModel = createViewModel()
        viewModel.onStartClicked()
        passTime(5_000L)

        viewModel.onCancelClicked()

        val state = viewModel.uiState.value
        assertEquals(FocusStatus.IDLE, state.status)
        assertTrue(state.canStart)
        assertEquals(0, repository.completionCount)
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
    fun foregroundingAfterALongGapCompletesTheSession() = runTest {
        val viewModel = createViewModel()
        viewModel.onPresetSelected(FocusPreset.MINUTES_15)
        viewModel.onStartClicked()
        // The app was in the background: the clock moved but no tick ran.
        clock.now += 3 * 60 * minute

        viewModel.onForegrounded()

        assertEquals(FocusStatus.COMPLETED, viewModel.uiState.value.status)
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
    fun cancellingTheNextSessionDoesNotShowTheOldCompletionAgain() = runTest {
        val viewModel = createViewModel()
        viewModel.onPresetSelected(FocusPreset.MINUTES_1)
        viewModel.onStartClicked()
        passTime(61_000L)
        viewModel.onStartClicked()

        viewModel.onCancelClicked()

        assertEquals(FocusStatus.IDLE, viewModel.uiState.value.status)
    }

    @Test
    fun sessionStateSurvivesTheScreenBeingRecreated() = runTest {
        val viewModel = createViewModel()
        viewModel.onStartClicked()
        passTime(5_000L)

        // Rotation keeps the ViewModel and the repository, and a new collector subscribes.
        var latest: FocusUiState? = null
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect { latest = it }
        }

        assertEquals(FocusStatus.RUNNING, latest?.status)
        assertEquals(25 * minute - 5_000L, latest?.remainingMillis)
    }

    @Test
    fun aNewViewModelOverTheSameRepositoryShowsTheRunningSession() = runTest {
        createViewModel().onStartClicked()
        passTime(5_000L)

        val second = createViewModel()

        assertEquals(FocusStatus.RUNNING, second.uiState.value.status)
        assertEquals(25 * minute - 5_000L, second.uiState.value.remainingMillis)
    }
}
