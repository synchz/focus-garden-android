package org.synchz.focusgarden.feature.garden

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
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
import org.synchz.focusgarden.core.domain.GardenRules
import org.synchz.focusgarden.core.domain.InterruptedSession
import org.synchz.focusgarden.core.domain.PlantStage
import org.synchz.focusgarden.core.domain.RepositoryError
import org.synchz.focusgarden.core.domain.RepositoryResult
import org.synchz.focusgarden.core.domain.RepositoryStatus
import org.synchz.focusgarden.core.domain.SessionMutationResult

@OptIn(ExperimentalCoroutinesApi::class)
class GardenViewModelTest {

    /**
     * A repository whose snapshot the test sets directly. The Garden only reads [state] and calls
     * [retry] and [completeIfExpired]; the other operations are not used by it.
     */
    private class FakeFocusSessionRepository : FocusSessionRepository {
        val snapshot = MutableStateFlow(FocusRepositoryState(status = RepositoryStatus.Loading))
        override val state: StateFlow<FocusRepositoryState> = snapshot

        var retryCalls = 0
            private set
        var completeCalls = 0
            private set

        /** What [retry] does: fail, throw, or make the repository Ready. */
        var retryOutcome: RetryOutcome = RetryOutcome.SUCCEED

        /** When set, [completeIfExpired] throws, as a broken implementation might. */
        var completeThrows = false

        /** A session that [completeIfExpired] turns into a completion, as an expired one would. */
        var expired: ActiveSession? = null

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
            val record = FocusRules.complete(session, Long.MAX_VALUE / 2, NOW_EPOCH_MILLIS, ZoneOffset.UTC)!!
            expired = null
            snapshot.update {
                it.copy(activeSession = null, completedSessions = it.completedSessions + record)
            }
            return RepositoryResult.Success(record)
        }

        override suspend fun startSession(preset: FocusPreset, tag: FocusTag): RepositoryResult<ActiveSession> =
            error("not used by the Garden")

        override suspend fun pauseSession(expectedSessionId: Long): RepositoryResult<SessionMutationResult> =
            error("not used by the Garden")

        override suspend fun resumeSession(expectedSessionId: Long): RepositoryResult<SessionMutationResult> =
            error("not used by the Garden")

        override suspend fun cancelActiveSession(expectedSessionId: Long): RepositoryResult<SessionMutationResult> =
            error("not used by the Garden")

        override suspend fun acknowledgeCompletion(sessionId: Long): RepositoryResult<Unit> =
            error("not used by the Garden")

        override suspend fun dismissInterruption(sessionId: Long): RepositoryResult<Unit> =
            error("not used by the Garden")
    }

    private enum class RetryOutcome { SUCCEED, FAIL, THROW }

    private companion object {
        /** Wall clock reading of a completion made by the fake: later than every test record. */
        const val NOW_EPOCH_MILLIS = 1_800_000_000_000L
    }

    private val minute = 60_000L
    private val repository = FakeFocusSessionRepository()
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

    private fun newViewModel(): GardenViewModel {
        val store = ViewModelStore().also { stores += it }
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = GardenViewModel(repository) as T
        }
        return ViewModelProvider(store, factory).get(GardenViewModel::class.java)
    }

    /** Creates the ViewModel and keeps its WhileSubscribed state collected for the whole test. */
    private fun TestScope.createViewModel(): GardenViewModel = newViewModel().also { viewModel ->
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect {} }
    }

    private fun completed(
        id: Long,
        preset: FocusPreset = FocusPreset.MINUTES_25,
        recordedAt: Long? = 1_700_000_000_000L + id * minute,
    ) = CompletedSession(
        id = id,
        preset = preset,
        focusedMillis = preset.duration.inWholeMilliseconds,
        recordedAtEpochMillis = recordedAt,
        recordedLocalDate = recordedAt?.let { LocalDate.of(2026, 12, 1) },
        recordedZoneId = recordedAt?.let { "UTC" },
    )

    private fun ready(
        sessions: List<CompletedSession> = emptyList(),
        unreadable: Int = 0,
        active: ActiveSession? = null,
    ) {
        repository.snapshot.value = FocusRepositoryState(
            status = RepositoryStatus.Ready,
            completedSessions = sessions,
            unreadableCompletedCount = unreadable,
            activeSession = active,
        )
    }

    private val GardenViewModel.populated: GardenUiState.Ready.Populated
        get() = uiState.value as GardenUiState.Ready.Populated

    @Test
    fun startsLoadingWhileTheRepositoryLoads() = runTest {
        val viewModel = createViewModel()

        assertEquals(GardenUiState.Loading, viewModel.uiState.value)
    }

    @Test
    fun isLoadingBeforeAnyoneCollects() {
        ready(listOf(completed(1)))

        // WhileSubscribed: without a collector the initial value stands, and it is never Empty.
        assertEquals(GardenUiState.Loading, newViewModel().uiState.value)
    }

    @Test
    fun aFailedLoadIsFailedNotEmpty() = runTest {
        repository.snapshot.value = FocusRepositoryState(
            status = RepositoryStatus.Failed(RepositoryError("disk")),
        )
        val viewModel = createViewModel()

        assertEquals(GardenUiState.Failed(canRetry = true), viewModel.uiState.value)
    }

    @Test
    fun retryAfterAFailedLoadShowsTheGarden() = runTest {
        repository.snapshot.value = FocusRepositoryState(
            status = RepositoryStatus.Failed(RepositoryError("disk")),
            completedSessions = listOf(completed(1)),
        )
        val viewModel = createViewModel()

        viewModel.retry()

        assertEquals(1, repository.retryCalls)
        assertEquals(listOf(1L), viewModel.populated.plants.map { it.sessionId })
    }

    @Test
    fun aRetryThatFailsAgainStaysFailed() = runTest {
        repository.snapshot.value = FocusRepositoryState(status = RepositoryStatus.Failed(RepositoryError("disk")))
        repository.retryOutcome = RetryOutcome.FAIL
        val viewModel = createViewModel()

        viewModel.retry()
        repository.retryOutcome = RetryOutcome.THROW
        viewModel.retry()

        assertEquals(2, repository.retryCalls)
        assertEquals(GardenUiState.Failed(canRetry = true), viewModel.uiState.value)
    }

    @Test
    fun noCompletionsIsEmpty() = runTest {
        ready()
        val viewModel = createViewModel()

        assertEquals(GardenUiState.Ready.Empty(), viewModel.uiState.value)
    }

    @Test
    fun loadingTurnsIntoTheStoredGarden() = runTest {
        val viewModel = createViewModel()
        assertEquals(GardenUiState.Loading, viewModel.uiState.value)

        ready(listOf(completed(1), completed(2)))

        assertEquals(listOf(2L, 1L), viewModel.populated.plants.map { it.sessionId })
        assertEquals(2, viewModel.populated.lifetimePlantCount)
    }

    @Test
    fun populatedFromOneTo35SessionsShowsAtMost28() = runTest {
        val viewModel = createViewModel()

        for (count in 1..35) {
            ready((1L..count.toLong()).map { completed(it) })

            val state = viewModel.populated
            val shown = minOf(count, GardenRules.MAX_VISIBLE_PLANTS)
            assertEquals("plants for $count", shown, state.plants.size)
            assertEquals("lifetime for $count", count, state.lifetimePlantCount)
            assertEquals("hidden for $count", count - shown, state.olderHiddenCount)
            // Newest first: the latest session is always shown.
            assertEquals(count.toLong(), state.plants.first().sessionId)
            assertEquals((count - shown + 1).toLong(), state.plants.last().sessionId)
        }
    }

    @Test
    fun aCompletionElsewhereAddsAPlantAtOnce() = runTest {
        val running = FocusRules.start(id = 3, preset = FocusPreset.MINUTES_50, nowMillis = 0L)
        ready(listOf(completed(1), completed(2)), active = running)
        val viewModel = createViewModel()
        // The running session grows nothing yet.
        assertEquals(listOf(2L, 1L), viewModel.populated.plants.map { it.sessionId })

        ready(listOf(completed(1), completed(2), completed(3, FocusPreset.MINUTES_50)))

        val plants = viewModel.populated.plants
        assertEquals(listOf(3L, 2L, 1L), plants.map { it.sessionId })
        assertEquals(PlantStage.MATURE_TREE, plants.first().stage)
        assertEquals(3, viewModel.populated.lifetimePlantCount)
    }

    @Test
    fun theFirstCompletionTurnsTheEmptyGardenIntoAPopulatedOne() = runTest {
        ready()
        val viewModel = createViewModel()
        assertEquals(GardenUiState.Ready.Empty(), viewModel.uiState.value)

        ready(listOf(completed(1, FocusPreset.MINUTES_1)))

        assertEquals(PlantStage.SEED, viewModel.populated.plants.single().stage)
    }

    @Test
    fun pausedAndInterruptedSessionsGrowNothing() = runTest {
        val paused = FocusRules.pause(
            FocusRules.start(id = 2, preset = FocusPreset.MINUTES_25, nowMillis = 0L),
            nowMillis = minute,
        )!!
        repository.snapshot.value = FocusRepositoryState(
            status = RepositoryStatus.Ready,
            activeSession = paused,
            interruptedSession = InterruptedSession(sessionId = 1, preset = FocusPreset.MINUTES_15),
        )
        val viewModel = createViewModel()

        assertEquals(GardenUiState.Ready.Empty(), viewModel.uiState.value)
    }

    @Test
    fun unreadableRecordsShowANoticeWithoutPlants() = runTest {
        ready(unreadable = 2)
        val viewModel = createViewModel()
        assertEquals(GardenUiState.Ready.Empty(unreadableCompletedCount = 2), viewModel.uiState.value)

        ready(listOf(completed(1)), unreadable = 2)

        assertEquals(1, viewModel.populated.plants.size)
        assertEquals(1, viewModel.populated.lifetimePlantCount)
        assertEquals(2, viewModel.populated.unreadableCompletedCount)
    }

    @Test
    fun theSameDataGivesTheSameGardenInANewViewModel() = runTest {
        ready((1L..30L).map { completed(it) })

        val first = createViewModel().uiState.value
        val second = createViewModel().uiState.value

        assertEquals(first, second)
    }

    @Test
    fun foregroundingCompletesAnExpiredSessionSoItsPlantAppears() = runTest {
        val session = FocusRules.start(id = 4, preset = FocusPreset.MINUTES_15, nowMillis = 0L)
        ready(listOf(completed(1)), active = session)
        repository.expired = session
        val viewModel = createViewModel()

        viewModel.onForegrounded()

        assertEquals(1, repository.completeCalls)
        assertEquals(listOf(4L, 1L), viewModel.populated.plants.map { it.sessionId })
        assertEquals(PlantStage.SPROUT, viewModel.populated.plants.first().stage)
    }

    @Test
    fun foregroundingDoesNothingUntilLoadedAndSurvivesAFailure() = runTest {
        val viewModel = createViewModel()

        viewModel.onForegrounded()
        assertEquals(0, repository.completeCalls)

        ready(listOf(completed(1)))
        repository.completeThrows = true
        viewModel.onForegrounded()

        assertEquals(1, repository.completeCalls)
        assertEquals(1, viewModel.populated.plants.size)
    }

    @Test
    fun shownStageCountsFollowStageOrderAndSkipZeros() {
        val state = GardenUiState.from(
            FocusRepositoryState(
                completedSessions = listOf(
                    completed(1, FocusPreset.MINUTES_50),
                    completed(2, FocusPreset.MINUTES_1),
                    completed(3, FocusPreset.MINUTES_50),
                ),
            ),
        ) as GardenUiState.Ready.Populated

        assertEquals(
            listOf(PlantStage.SEED to 1, PlantStage.MATURE_TREE to 2),
            state.shownStageCounts.toList(),
        )
    }

    @Test
    fun reducedMotionMeansAnAnimatorScaleOfZero() {
        assertTrue(isReducedMotion(0f))
        assertEquals(false, isReducedMotion(1f))
        assertEquals(false, isReducedMotion(0.5f))
    }
}
