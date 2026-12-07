package org.synchz.focusgarden.core.data

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.synchz.focusgarden.core.domain.Clock
import org.synchz.focusgarden.core.domain.FocusPreset
import org.synchz.focusgarden.core.domain.FocusRepositoryState
import org.synchz.focusgarden.core.domain.FocusSessionRepository
import org.synchz.focusgarden.core.domain.RepositoryResult
import org.synchz.focusgarden.core.domain.SessionMutationResult
import org.synchz.focusgarden.core.domain.SessionStatus
import org.synchz.focusgarden.core.domain.testing.FakeWallClock
import org.synchz.focusgarden.core.domain.testing.FakeZoneProvider

@OptIn(ExperimentalCoroutinesApi::class)
class InMemoryFocusSessionRepositoryTest {

    private class FakeClock(@Volatile var now: Long = 0L) : Clock {
        override fun elapsedRealtimeMillis(): Long = now
    }

    /**
     * Unwraps the results, so the checks below read as they did before calls returned a
     * [RepositoryResult]. The in-memory repository never fails, so a failure is a test error.
     */
    private class Unwrapped(private val inner: FocusSessionRepository) {
        val state get() = inner.state
        val activeSession get() = inner.activeSession
        val completedSessions get() = inner.completedSessions

        private fun <T> RepositoryResult<T>.ok(): T = when (this) {
            is RepositoryResult.Success -> value
            is RepositoryResult.Failed -> throw AssertionError("unexpected failure: $error")
        }

        suspend fun startSession(preset: FocusPreset) = inner.startSession(preset).ok()
        suspend fun pauseSession(id: Long) = inner.pauseSession(id).ok()
        suspend fun resumeSession(id: Long) = inner.resumeSession(id).ok()
        suspend fun cancelActiveSession(id: Long) = inner.cancelActiveSession(id).ok()
        suspend fun acknowledgeCompletion(id: Long) = inner.acknowledgeCompletion(id).ok()
        suspend fun completeIfExpired() = inner.completeIfExpired().ok()
    }

    private val minute = 60_000L
    private val clock = FakeClock()
    private val wall = FakeWallClock()
    private val repository = Unwrapped(
        InMemoryFocusSessionRepository(clock, wall, FakeZoneProvider()),
    )

    private fun active() = repository.state.value.activeSession
    private fun completed() = repository.state.value.completedSessions

    /**
     * Runs [tasks] on separate threads that are released together. Every wait is bounded, and the
     * pool is always shut down.
     */
    private fun <T> runConcurrently(tasks: List<() -> T>): List<T> {
        val pool = Executors.newFixedThreadPool(tasks.size)
        try {
            val ready = CountDownLatch(tasks.size)
            val go = CountDownLatch(1)
            val futures = tasks.map { task ->
                pool.submit<T> {
                    ready.countDown()
                    assertTrue("start signal not received", go.await(5, TimeUnit.SECONDS))
                    task()
                }
            }
            assertTrue("threads were not ready", ready.await(5, TimeUnit.SECONDS))
            go.countDown()
            return futures.map { it.get(5, TimeUnit.SECONDS) }
        } finally {
            pool.shutdownNow()
            pool.awaitTermination(5, TimeUnit.SECONDS)
        }
    }

    @Test
    fun startsWithNoActiveSessionAndNoCompletions() = runTest {
        assertNull(repository.activeSession.first())
        assertEquals(emptyList<Any>(), repository.completedSessions.first())
        assertEquals(FocusRepositoryState(), repository.state.value)
    }

    @Test
    fun startSessionPublishesARunningSessionWithPresetAndClockReading() = runTest {
        clock.now = 1_234L

        val started = repository.startSession(FocusPreset.MINUTES_50)

        assertEquals(FocusPreset.MINUTES_50, started.preset)
        assertEquals(SessionStatus.RUNNING, started.status)
        assertEquals(1_234L, started.lastResumeMillis)
        assertEquals(started, active())
        assertEquals(started, repository.activeSession.first())
    }

    @Test
    fun startSessionWhileActiveReturnsTheExistingSession() = runTest {
        val first = repository.startSession(FocusPreset.MINUTES_15)

        val second = repository.startSession(FocusPreset.MINUTES_50)

        assertEquals(first, second)
        assertEquals(first, active())
    }

    @Test
    fun startSessionWhilePausedAlsoReturnsTheExistingSession() = runTest {
        val first = repository.startSession(FocusPreset.MINUTES_15)
        repository.pauseSession(first.id)

        val second = repository.startSession(FocusPreset.MINUTES_50)

        assertEquals(first.id, second.id)
        assertEquals(SessionStatus.PAUSED, second.status)
    }

    @Test
    fun refusedStartsDoNotConsumeIds() = runTest {
        val first = repository.startSession(FocusPreset.MINUTES_15)
        repository.startSession(FocusPreset.MINUTES_50)
        repository.startSession(FocusPreset.MINUTES_25)
        repository.cancelActiveSession(first.id)

        val next = repository.startSession(FocusPreset.MINUTES_25)

        assertEquals(first.id + 1, next.id)
    }

    @Test
    fun cancelClearsTheActiveSessionAndRecordsNoCompletion() = runTest {
        val session = repository.startSession(FocusPreset.MINUTES_25)
        clock.now = 5 * minute

        val result = repository.cancelActiveSession(session.id)

        assertEquals(SessionMutationResult.APPLIED, result)
        assertNull(active())
        assertEquals(emptyList<Any>(), completed())
        assertNull(repository.completeIfExpired())
    }

    @Test
    fun cancelWithNoActiveSessionIsStaleAndDoesNothing() = runTest {
        val result = repository.cancelActiveSession(1L)

        assertEquals(SessionMutationResult.STALE_SESSION, result)
        assertNull(active())
        assertEquals(emptyList<Any>(), completed())
    }

    @Test
    fun aSessionStartedAfterCancelGetsANewId() = runTest {
        val first = repository.startSession(FocusPreset.MINUTES_25)
        repository.cancelActiveSession(first.id)

        val second = repository.startSession(FocusPreset.MINUTES_25)

        assertNotEquals(first.id, second.id)
    }

    @Test
    fun pauseThenResumeKeepsTheSessionAndExcludesPausedTime() = runTest {
        val session = repository.startSession(FocusPreset.MINUTES_15)
        clock.now = 5 * minute
        assertEquals(SessionMutationResult.APPLIED, repository.pauseSession(session.id))
        assertEquals(SessionStatus.PAUSED, active()?.status)

        clock.now = 500 * minute
        assertNull(repository.completeIfExpired())
        assertEquals(SessionMutationResult.APPLIED, repository.resumeSession(session.id))
        assertEquals(SessionStatus.RUNNING, active()?.status)

        clock.now = 500 * minute + 9 * minute
        assertNull(repository.completeIfExpired())
        clock.now = 500 * minute + 10 * minute
        assertNotNull(repository.completeIfExpired())
    }

    @Test
    fun multiplePauseAndResumeCyclesCountOnlyRunningTime() = runTest {
        val session = repository.startSession(FocusPreset.MINUTES_15)
        repeat(3) {
            clock.now += minute
            assertEquals(SessionMutationResult.APPLIED, repository.pauseSession(session.id))
            clock.now += 100 * minute
            assertEquals(SessionMutationResult.APPLIED, repository.resumeSession(session.id))
        }
        // Three minutes were focused. Twelve are left.
        clock.now += 12 * minute - 1
        assertNull(repository.completeIfExpired())
        clock.now += 1
        assertEquals(session.id, repository.completeIfExpired()?.id)
        assertEquals(1, completed().size)
    }

    @Test
    fun pauseWhenAlreadyPausedIsRejectedAndChangesNothing() = runTest {
        val session = repository.startSession(FocusPreset.MINUTES_15)
        repository.pauseSession(session.id)
        val paused = active()
        clock.now = minute

        val result = repository.pauseSession(session.id)

        assertEquals(SessionMutationResult.REJECTED, result)
        assertEquals(paused, active())
    }

    @Test
    fun pauseWhenNothingIsActiveIsStale() = runTest {
        assertEquals(SessionMutationResult.STALE_SESSION, repository.pauseSession(1L))
        assertNull(active())
    }

    @Test
    fun resumeWhenAlreadyRunningIsRejectedAndChangesNothing() = runTest {
        val running = repository.startSession(FocusPreset.MINUTES_15)
        clock.now = minute

        val result = repository.resumeSession(running.id)

        assertEquals(SessionMutationResult.REJECTED, result)
        assertEquals(running, active())
    }

    @Test
    fun resumeWhenNothingIsActiveIsStale() = runTest {
        assertEquals(SessionMutationResult.STALE_SESSION, repository.resumeSession(1L))
        assertNull(active())
    }

    @Test
    fun resumeAtTheDeadlineOfARunningSessionCompletesIt() = runTest {
        val session = repository.startSession(FocusPreset.MINUTES_15)
        clock.now = 15 * minute

        val result = repository.resumeSession(session.id)

        assertEquals(SessionMutationResult.COMPLETED, result)
        assertNull(active())
        assertEquals(listOf(session.id), completed().map { it.id })
    }

    @Test
    fun resumeAfterTheDeadlineOfARunningSessionCompletesItOnce() = runTest {
        val session = repository.startSession(FocusPreset.MINUTES_15)
        clock.now = 99 * minute

        assertEquals(SessionMutationResult.COMPLETED, repository.resumeSession(session.id))
        assertEquals(SessionMutationResult.STALE_SESSION, repository.resumeSession(session.id))
        assertEquals(1, completed().size)
    }

    @Test
    fun resumeAfterALongPauseStartsCountingFromTheResume() = runTest {
        val session = repository.startSession(FocusPreset.MINUTES_15)
        clock.now = 14 * minute
        repository.pauseSession(session.id)
        clock.now = 5_000 * minute

        assertEquals(SessionMutationResult.APPLIED, repository.resumeSession(session.id))
        assertNull(repository.completeIfExpired())
        clock.now += minute
        assertNotNull(repository.completeIfExpired())
    }

    @Test
    fun completeIfExpiredBeforeTheDeadlineRecordsNothing() = runTest {
        repository.startSession(FocusPreset.MINUTES_15)
        clock.now = 15 * minute - 1

        assertNull(repository.completeIfExpired())
        assertNotNull(active())
        assertEquals(emptyList<Any>(), completed())
    }

    @Test
    fun completeIfExpiredAtTheDeadlineRecordsOneCompletionAndClearsTheSession() = runTest {
        val started = repository.startSession(FocusPreset.MINUTES_15)
        clock.now = 15 * minute

        val record = repository.completeIfExpired()

        assertEquals(started.id, record?.id)
        assertEquals(FocusPreset.MINUTES_15, record?.preset)
        assertNull(active())
        assertEquals(listOf(record), completed())
    }

    @Test
    fun repeatedCompleteIfExpiredCallsNeverCreateASecondRecord() = runTest {
        repository.startSession(FocusPreset.MINUTES_15)
        clock.now = 99 * minute

        assertNotNull(repository.completeIfExpired())
        repeat(5) { assertNull(repository.completeIfExpired()) }

        assertEquals(1, completed().size)
    }

    @Test
    fun pauseAfterTheDeadlineCompletesInsteadOfPausing() = runTest {
        val session = repository.startSession(FocusPreset.MINUTES_1)
        clock.now = 2 * minute

        val result = repository.pauseSession(session.id)

        assertEquals(SessionMutationResult.COMPLETED, result)
        assertNull(active())
        assertEquals(1, completed().size)
    }

    @Test
    fun pauseAtTheDeadlineCompletesInsteadOfPausing() = runTest {
        val session = repository.startSession(FocusPreset.MINUTES_1)
        clock.now = minute

        assertEquals(SessionMutationResult.COMPLETED, repository.pauseSession(session.id))
        assertNull(active())
        assertEquals(1, completed().size)
    }

    @Test
    fun cancelAfterTheDeadlineKeepsTheCompletion() = runTest {
        val session = repository.startSession(FocusPreset.MINUTES_1)
        clock.now = 2 * minute

        val result = repository.cancelActiveSession(session.id)

        assertEquals(SessionMutationResult.COMPLETED, result)
        assertNull(active())
        assertEquals(1, completed().size)
    }

    @Test
    fun startAfterTheDeadlineCompletesTheOldSessionAndStartsANewOne() = runTest {
        val old = repository.startSession(FocusPreset.MINUTES_1)
        clock.now = 2 * minute

        val next = repository.startSession(FocusPreset.MINUTES_25)

        assertNotEquals(old.id, next.id)
        assertEquals(FocusPreset.MINUTES_25, next.preset)
        assertEquals(listOf(old.id), completed().map { it.id })
        assertEquals(next.id, active()?.id)
    }

    // Session-scoped mutations: a request meant for session A must not change session B.

    private suspend fun expireFirstAndStartSecond(): Pair<Long, Long> {
        val first = repository.startSession(FocusPreset.MINUTES_1)
        clock.now = 2 * minute
        assertNotNull(repository.completeIfExpired())
        val second = repository.startSession(FocusPreset.MINUTES_25)
        return first.id to second.id
    }

    @Test
    fun aStalePauseCannotPauseTheNextSession() = runTest {
        val (a, b) = expireFirstAndStartSecond()

        val result = repository.pauseSession(a)

        assertEquals(SessionMutationResult.STALE_SESSION, result)
        assertEquals(b, active()?.id)
        assertEquals(SessionStatus.RUNNING, active()?.status)
    }

    @Test
    fun aStaleResumeCannotResumeTheNextSession() = runTest {
        val (a, b) = expireFirstAndStartSecond()
        repository.pauseSession(b)

        val result = repository.resumeSession(a)

        assertEquals(SessionMutationResult.STALE_SESSION, result)
        assertEquals(SessionStatus.PAUSED, active()?.status)
    }

    @Test
    fun aStaleCancelCannotCancelTheNextSession() = runTest {
        val (a, b) = expireFirstAndStartSecond()

        val result = repository.cancelActiveSession(a)

        assertEquals(SessionMutationResult.STALE_SESSION, result)
        assertEquals(b, active()?.id)
        assertEquals(listOf(a), completed().map { it.id })
    }

    @Test
    fun anIdThatNeverExistedChangesNothing() = runTest {
        val session = repository.startSession(FocusPreset.MINUTES_25)

        assertEquals(SessionMutationResult.STALE_SESSION, repository.pauseSession(session.id + 7))
        assertEquals(SessionMutationResult.STALE_SESSION, repository.cancelActiveSession(0L))
        assertEquals(session, active())
    }

    @Test
    fun aStaleCancelOfACancelledSessionCannotCancelTheNextOne() = runTest {
        val a = repository.startSession(FocusPreset.MINUTES_25)
        repository.cancelActiveSession(a.id)
        val b = repository.startSession(FocusPreset.MINUTES_25)

        assertEquals(SessionMutationResult.STALE_SESSION, repository.cancelActiveSession(a.id))
        assertEquals(b, active())
    }

    // Completion acknowledgement is owned by the repository.

    @Test
    fun aNewCompletionIsUnacknowledged() = runTest {
        val session = repository.startSession(FocusPreset.MINUTES_1)
        clock.now = minute

        repository.completeIfExpired()

        assertEquals(session.id, repository.state.value.unacknowledgedCompletion?.id)
    }

    @Test
    fun acknowledgingACompletionClearsItAndIsRepeatable() = runTest {
        val session = repository.startSession(FocusPreset.MINUTES_1)
        clock.now = minute
        repository.completeIfExpired()

        repository.acknowledgeCompletion(session.id)
        repository.acknowledgeCompletion(session.id)

        assertNull(repository.state.value.unacknowledgedCompletion)
        assertEquals(1, completed().size)
    }

    @Test
    fun acknowledgingAnUnknownOrActiveIdChangesNothing() = runTest {
        val session = repository.startSession(FocusPreset.MINUTES_1)
        repository.acknowledgeCompletion(session.id)
        repository.acknowledgeCompletion(99L)
        clock.now = minute
        repository.completeIfExpired()

        assertEquals(session.id, repository.state.value.unacknowledgedCompletion?.id)
    }

    @Test
    fun startingASessionAcknowledgesEarlierCompletions() = runTest {
        val (a, b) = expireFirstAndStartSecond()

        assertNull(repository.state.value.unacknowledgedCompletion)
        clock.now += 25 * minute
        repository.completeIfExpired()

        assertEquals(b, repository.state.value.unacknowledgedCompletion?.id)
        assertEquals(listOf(a, b), completed().map { it.id })
    }

    @Test
    fun cancellingAcknowledgesEarlierCompletionsAndAddsNone() = runTest {
        val (a, b) = expireFirstAndStartSecond()

        repository.cancelActiveSession(b)

        assertNull(repository.state.value.unacknowledgedCompletion)
        assertEquals(listOf(a), completed().map { it.id })
    }

    @Test
    fun cancelAfterExpiryLeavesTheNewCompletionUnacknowledged() = runTest {
        val session = repository.startSession(FocusPreset.MINUTES_1)
        clock.now = 2 * minute

        repository.cancelActiveSession(session.id)

        assertEquals(session.id, repository.state.value.unacknowledgedCompletion?.id)
    }

    // One snapshot per transition.

    @Test
    fun noCollectorSeesTheSessionClearedWithoutItsCompletion() = runTest {
        val seen = mutableListOf<FocusRepositoryState>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            repository.state.collect { seen += it }
        }
        val session = repository.startSession(FocusPreset.MINUTES_1)
        clock.now = minute

        repository.completeIfExpired()

        val afterStart = seen.dropWhile { it.activeSession == null }
        assertTrue(afterStart.isNotEmpty())
        val withoutSession = afterStart.filter { it.activeSession == null }
        assertTrue(withoutSession.isNotEmpty())
        assertTrue(withoutSession.all { state -> state.completedSessions.map { it.id } == listOf(session.id) })
    }

    @Test
    fun noCollectorSeesTheOldSessionClearedBeforeTheNewOneStarts() = runTest {
        val first = repository.startSession(FocusPreset.MINUTES_1)
        clock.now = 2 * minute
        val seen = mutableListOf<FocusRepositoryState>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            repository.state.collect { seen += it }
        }

        val second = repository.startSession(FocusPreset.MINUTES_25)

        assertTrue(seen.none { it.activeSession == null })
        assertEquals(second.id, seen.last().activeSession?.id)
        assertEquals(listOf(first.id), seen.last().completedSessions.map { it.id })
    }

    // Concurrency. Each test releases its threads together and waits with bounds.

    @Test
    fun simultaneousStartsCreateExactlyOneSession() {
        val tasks = List(8) { { runBlocking { repository.startSession(FocusPreset.MINUTES_25) } } }

        val results = runConcurrently(tasks)

        assertEquals(1, results.map { it.id }.toSet().size)
        assertEquals(results.first(), active())
        // Only one id was consumed.
        val next = runBlocking {
            repository.cancelActiveSession(results.first().id)
            repository.startSession(FocusPreset.MINUTES_25)
        }
        assertEquals(results.first().id + 1, next.id)
    }

    @Test
    fun concurrentCompletionEventsProduceExactlyOneRecord() {
        runBlocking { repository.startSession(FocusPreset.MINUTES_1) }
        clock.now = 10 * minute
        val tasks = List(8) { { runBlocking { repository.completeIfExpired() } } }

        val records = runConcurrently(tasks)

        assertEquals(1, records.count { it != null })
        assertEquals(1, completed().size)
        assertNull(active())
    }

    @Test
    fun startRacingCompletionRecordsTheOldSessionOnceAndStartsOneNew() {
        val old = runBlocking { repository.startSession(FocusPreset.MINUTES_1) }
        clock.now = 10 * minute
        val completions: List<() -> Long?> = List(4) {
            { runBlocking { repository.completeIfExpired() }?.id }
        }
        val starts: List<() -> Long?> = List(4) {
            { runBlocking { repository.startSession(FocusPreset.MINUTES_25) }.id }
        }
        val tasks = completions + starts

        val results = runConcurrently(tasks)

        assertEquals(listOf(old.id), completed().map { it.id })
        val newId = active()?.id
        assertNotNull(newId)
        assertNotEquals(old.id, newId)
        // Every start returned the one new session, and no start returned the expired one.
        assertTrue(results.drop(4).all { it == newId })
    }

    @Test
    fun pauseRacingCompletionNeverPausesAnExpiredSession() {
        val session = runBlocking { repository.startSession(FocusPreset.MINUTES_1) }
        clock.now = 10 * minute
        val pauses: List<() -> Any?> = List(4) {
            { runBlocking { repository.pauseSession(session.id) } }
        }
        val completions: List<() -> Any?> = List(4) {
            { runBlocking { repository.completeIfExpired() } }
        }

        val results = runConcurrently(pauses + completions)

        assertFalse(results.take(4).contains(SessionMutationResult.APPLIED))
        assertEquals(listOf(session.id), completed().map { it.id })
        assertNull(active())
    }

    @Test
    fun cancelRacingCompletionKeepsTheCompletion() {
        val session = runBlocking { repository.startSession(FocusPreset.MINUTES_1) }
        clock.now = 10 * minute
        val cancels: List<() -> Any?> = List(4) {
            { runBlocking { repository.cancelActiveSession(session.id) } }
        }
        val completions: List<() -> Any?> = List(4) {
            { runBlocking { repository.completeIfExpired() } }
        }

        val results = runConcurrently(cancels + completions)

        assertFalse(results.take(4).contains(SessionMutationResult.APPLIED))
        assertEquals(listOf(session.id), completed().map { it.id })
        assertNull(active())
    }
}
