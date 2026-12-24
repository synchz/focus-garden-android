package org.synchz.focusgarden.notification

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.synchz.focusgarden.core.domain.ActiveSession
import org.synchz.focusgarden.core.domain.FocusPreferences
import org.synchz.focusgarden.core.domain.FocusPreset
import org.synchz.focusgarden.core.domain.FocusRepositoryState
import org.synchz.focusgarden.core.domain.RepositoryError
import org.synchz.focusgarden.core.domain.RepositoryResult
import org.synchz.focusgarden.core.domain.RepositoryStatus
import org.synchz.focusgarden.core.domain.SessionStatus
import org.synchz.focusgarden.core.domain.testing.FakeFocusPreferencesRepository

private const val MINUTE = 60_000L

@OptIn(ExperimentalCoroutinesApi::class)
class CompletionAlarmTest {

    private val on = FocusPreferences(completionNotificationEnabled = true)

    private fun running(accumulated: Long = 10 * MINUTE, lastResume: Long = 5_000_000L) = ActiveSession(
        id = 1L,
        preset = FocusPreset.MINUTES_25,
        status = SessionStatus.RUNNING,
        accumulatedElapsedMillis = accumulated,
        lastResumeMillis = lastResume,
    )

    // Planner

    @Test
    fun theWakeUpIsAtTheDeadlineOfTheRunningSession() {
        val state = FocusRepositoryState(activeSession = running())
        assertEquals(5_000_000L + 15 * MINUTE, CompletionAlarmPlanner.triggerAtMillis(state, on))
        val fresh = FocusRepositoryState(activeSession = running(accumulated = 0L))
        assertEquals(5_000_000L + 25 * MINUTE, CompletionAlarmPlanner.triggerAtMillis(fresh, on))
    }

    @Test
    fun aDeadlineInThePastIsKeptSoTheAlarmFiresAtOnce() {
        val state = FocusRepositoryState(activeSession = running(accumulated = 26 * MINUTE))
        assertEquals(5_000_000L - MINUTE, CompletionAlarmPlanner.triggerAtMillis(state, on))
    }

    @Test
    fun noWakeUpWithoutARunningSessionOrWithoutTheChoice() {
        val paused = running().copy(status = SessionStatus.PAUSED)
        assertNull(CompletionAlarmPlanner.triggerAtMillis(FocusRepositoryState(activeSession = paused), on))
        assertNull(CompletionAlarmPlanner.triggerAtMillis(FocusRepositoryState(), on))
        val runningState = FocusRepositoryState(activeSession = running())
        assertNull(CompletionAlarmPlanner.triggerAtMillis(runningState, null))
        assertNull(CompletionAlarmPlanner.triggerAtMillis(runningState, FocusPreferences()))
        assertNull(
            CompletionAlarmPlanner.triggerAtMillis(runningState.copy(status = RepositoryStatus.Loading), on),
        )
        assertNull(
            CompletionAlarmPlanner.triggerAtMillis(
                runningState.copy(status = RepositoryStatus.Failed(RepositoryError("x"))),
                on,
            ),
        )
    }

    // Coordinator

    private fun notifierOn(prefs: FakeFocusPreferencesRepository) =
        CompletionNotifier(prefs, FakeGate(), FakePoster(), FakeLedger(), visibility, RecordingLog())

    @Test
    fun aCompletionRecordedInThisProcessWhileHiddenIsNotified() = runTest {
        // The screen's ticker records it a few seconds after the app was left: no alarm fires.
        val repository = FakeSessionRepository(FocusRepositoryState(activeSession = running()))
        visibility.visible.value = false
        val coordinator = CompletionAlarmCoordinator(
            repository, preferences, FakeScheduler(), visibility, notifier, RecordingLog(),
        )
        coordinator.start(backgroundScope.childOn(UnconfinedTestDispatcher(testScheduler)))
        repository.mutableState.value = FocusRepositoryState(completedSessions = listOf(completion(1)))
        assertEquals(listOf(1L), poster.posted.map { it.id })
        // The alarm, if it still fires, finds it handled.
        val handler = CompletionAlarmHandler(repository, notifier)
        assertEquals(DispatchOutcome.ALREADY_HANDLED, handler.onAlarm())
        assertEquals(1, poster.posted.size)
    }

    @Test
    fun aCompletionRecordedWhileVisibleIsMarkedAndNeverNotifiedLater() = runTest {
        val repository = FakeSessionRepository(FocusRepositoryState(activeSession = running()))
        visibility.visible.value = true
        val coordinator = CompletionAlarmCoordinator(
            repository, preferences, FakeScheduler(), visibility, notifier, RecordingLog(),
        )
        coordinator.start(backgroundScope.childOn(UnconfinedTestDispatcher(testScheduler)))
        repository.mutableState.value = FocusRepositoryState(completedSessions = listOf(completion(1)))
        visibility.visible.value = false
        assertEquals(DispatchOutcome.ALREADY_HANDLED, CompletionAlarmHandler(repository, notifier).onAlarm())
        assertTrue(poster.posted.isEmpty())
        assertEquals(listOf(1L), ledger.marked)
    }

    @Test
    fun aCompletionStoredBeforeTheProcessStartedIsNotNotifiedByTheCoordinator() = runTest {
        // Loading first, then the stored state: opening the app must not notify an old completion.
        val repository = FakeSessionRepository(FocusRepositoryState(status = RepositoryStatus.Loading))
        val coordinator = CompletionAlarmCoordinator(
            repository, preferences, FakeScheduler(), visibility, notifier, RecordingLog(),
        )
        coordinator.start(backgroundScope.childOn(UnconfinedTestDispatcher(testScheduler)))
        repository.mutableState.value = FocusRepositoryState(completedSessions = listOf(completion(1)))
        assertTrue(poster.posted.isEmpty())
        assertTrue(ledger.marked.isEmpty())
    }

    @Test
    fun aFailingAlarmCallIsLoggedAndTheCoordinatorKeepsFollowing() = runTest {
        val repository = FakeSessionRepository()
        val log = RecordingLog()
        var fail = true
        val scheduler = object : CompletionAlarmScheduler {
            val calls = mutableListOf<Long?>()
            override fun schedule(triggerAtElapsedMillis: Long) {
                if (fail) throw IllegalStateException("alarm service")
                calls += triggerAtElapsedMillis
            }
            override fun cancel() {
                calls += null
            }
        }
        val coordinator = CompletionAlarmCoordinator(
            repository, preferences, scheduler, visibility, notifier, log,
        )
        coordinator.start(backgroundScope.childOn(UnconfinedTestDispatcher(testScheduler)))
        repository.mutableState.value = FocusRepositoryState(activeSession = running())
        fail = false
        repository.mutableState.value = FocusRepositoryState(activeSession = running(lastResume = 6_000_000L))
        assertEquals(listOf(null, 6_000_000L + 15 * MINUTE), scheduler.calls)
        assertTrue(log.events.any { it.contains("step=schedule_alarm outcome=error") })
    }

    @Test
    fun theCoordinatorFollowsStartPauseAndTheChoice() = runTest {
        val repository = FakeSessionRepository()
        val preferences = FakeFocusPreferencesRepository(on)
        val scheduler = FakeScheduler()
        val coordinator = CompletionAlarmCoordinator(repository, preferences, scheduler, visibility, notifierOn(preferences), RecordingLog())
        coordinator.start(backgroundScope.childOn(UnconfinedTestDispatcher(testScheduler)))

        repository.mutableState.value = FocusRepositoryState(activeSession = running())
        repository.mutableState.value = FocusRepositoryState(activeSession = running().copy(status = SessionStatus.PAUSED))
        repository.mutableState.value = FocusRepositoryState(activeSession = running(lastResume = 6_000_000L))
        preferences.emit(FocusPreferences())

        assertEquals(
            listOf(null, 5_000_000L + 15 * MINUTE, null, 6_000_000L + 15 * MINUTE, null),
            scheduler.calls,
        )
    }

    @Test
    fun theCoordinatorDoesNotRescheduleTheSameDeadline() = runTest {
        val repository = FakeSessionRepository(FocusRepositoryState(activeSession = running()))
        val scheduler = FakeScheduler()
        val coordinator = CompletionAlarmCoordinator(
            repository, FakeFocusPreferencesRepository(on), scheduler, visibility, notifier, RecordingLog(),
        )
        coordinator.start(backgroundScope.childOn(UnconfinedTestDispatcher(testScheduler)))
        // A new snapshot with the same session (for example a completion acknowledged elsewhere).
        repository.mutableState.value = repository.mutableState.value.copy(lastAcknowledgedCompletionId = 3L)
        assertEquals(listOf<Long?>(5_000_000L + 15 * MINUTE), scheduler.calls)
    }

    @Test
    fun theNotificationIsRemovedWhenTheAppBecomesVisible() = runTest {
        val coordinator = CompletionAlarmCoordinator(
            FakeSessionRepository(), FakeFocusPreferencesRepository(on), FakeScheduler(), visibility,
            notifier, RecordingLog(),
        )
        coordinator.start(backgroundScope.childOn(UnconfinedTestDispatcher(testScheduler)))
        assertEquals(0, poster.cancels)
        visibility.visible.value = true
        assertEquals(1, poster.cancels)
    }

    @Test
    fun theAppComingToTheFrontWhileADispatchWaitsLeavesNoNotification() = runTest {
        // B01 end to end: hidden when the completion is recorded, the dispatch waits for the
        // preferences, the app comes to the front and the coordinator asks to remove the
        // notification before the dispatch could post.
        val unread = FakeFocusPreferencesRepository(loaded = false)
        val notifier = CompletionNotifier(unread, FakeGate(), poster, ledger, visibility, RecordingLog())
        val repository = FakeSessionRepository(FocusRepositoryState(activeSession = running()))
        val coordinator = CompletionAlarmCoordinator(
            repository, unread, FakeScheduler(), visibility, notifier, RecordingLog(),
        )
        coordinator.start(backgroundScope.childOn(UnconfinedTestDispatcher(testScheduler)))
        repository.mutableState.value = FocusRepositoryState(completedSessions = listOf(completion(1)))
        visibility.visible.value = true
        unread.emit(on)
        assertTrue(poster.posted.isEmpty())
        assertFalse(poster.showing)
        assertEquals(1, poster.cancels)
        assertEquals(listOf(1L), ledger.marked)
    }

    // Handler

    private val preferences = FakeFocusPreferencesRepository(on)
    private val poster = FakePoster()
    private val ledger = FakeLedger()
    private val visibility = FakeVisibility(visible = false)
    private val notifier = CompletionNotifier(preferences, FakeGate(), poster, ledger, visibility, RecordingLog())

    @Test
    fun theAlarmRecordsTheExpiredSessionAndNotifiesIt() = runTest {
        val repository = FakeSessionRepository(FocusRepositoryState(activeSession = running()))
        val c = completion(1)
        repository.expired = RepositoryResult.Success(c)
        val handler = CompletionAlarmHandler(repository, notifier)
        assertEquals(DispatchOutcome.POSTED, handler.onAlarm())
        assertEquals(1, repository.completeCalls)
        assertEquals(listOf(c), poster.posted)
    }

    @Test
    fun aCompletionAlreadyRecordedButNotShownIsNotified() = runTest {
        val c = completion(2)
        val repository = FakeSessionRepository(FocusRepositoryState(completedSessions = listOf(c)))
        val handler = CompletionAlarmHandler(repository, notifier)
        assertEquals(DispatchOutcome.POSTED, handler.onAlarm())
        assertEquals(listOf(c), poster.posted)
    }

    @Test
    fun anAcknowledgedCompletionIsNotNotified() = runTest {
        val repository = FakeSessionRepository(
            FocusRepositoryState(completedSessions = listOf(completion(2)), lastAcknowledgedCompletionId = 2L),
        )
        val handler = CompletionAlarmHandler(repository, notifier)
        assertEquals(DispatchOutcome.NO_COMPLETION, handler.onAlarm())
        assertTrue(poster.posted.isEmpty())
    }

    @Test
    fun aRepeatedAlarmNotifiesOnce() = runTest {
        val repository = FakeSessionRepository(FocusRepositoryState(activeSession = running()))
        repository.expired = RepositoryResult.Success(completion(1))
        val handler = CompletionAlarmHandler(repository, notifier)
        handler.onAlarm()
        assertEquals(DispatchOutcome.ALREADY_HANDLED, handler.onAlarm())
        assertEquals(1, poster.posted.size)
    }

    @Test
    fun anAlarmWhileTheAppIsVisibleDoesNotNotify() = runTest {
        val repository = FakeSessionRepository(FocusRepositoryState(activeSession = running()))
        repository.expired = RepositoryResult.Success(completion(1))
        visibility.visible.value = true
        val handler = CompletionAlarmHandler(repository, notifier)
        assertEquals(DispatchOutcome.SHOWN_IN_APP, handler.onAlarm())
        assertTrue(poster.posted.isEmpty())
    }

    @Test
    fun aStorageFailureAtTheAlarmPostsNothingAndDoesNotThrow() = runTest {
        val repository = FakeSessionRepository(FocusRepositoryState(activeSession = running()))
        repository.expired = RepositoryResult.Failed(RepositoryError("disk"))
        val handler = CompletionAlarmHandler(repository, notifier)
        assertEquals(DispatchOutcome.NO_COMPLETION, handler.onAlarm())
        assertTrue(poster.posted.isEmpty())
    }
}

private fun kotlinx.coroutines.CoroutineScope.childOn(
    dispatcher: kotlinx.coroutines.CoroutineDispatcher,
): kotlinx.coroutines.CoroutineScope = kotlinx.coroutines.CoroutineScope(coroutineContext + dispatcher)
