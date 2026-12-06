package org.synchz.focusgarden.core.data

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.synchz.focusgarden.core.domain.Clock
import org.synchz.focusgarden.core.domain.FocusPreset
import org.synchz.focusgarden.core.domain.SessionStatus

class InMemoryFocusSessionRepositoryTest {

    private class FakeClock(@Volatile var now: Long = 0L) : Clock {
        override fun elapsedRealtimeMillis(): Long = now
    }

    private val minute = 60_000L
    private val clock = FakeClock()
    private val repository = InMemoryFocusSessionRepository(clock)

    private suspend fun active() = repository.activeSession.first()
    private suspend fun completed() = repository.completedSessions.first()

    @Test
    fun startsWithNoActiveSessionAndNoCompletions() = runTest {
        assertNull(active())
        assertEquals(emptyList<Any>(), completed())
    }

    @Test
    fun startSessionPublishesARunningSessionWithPresetAndClockReading() = runTest {
        clock.now = 1_234L

        val started = repository.startSession(FocusPreset.MINUTES_50)

        assertEquals(FocusPreset.MINUTES_50, started.preset)
        assertEquals(SessionStatus.RUNNING, started.status)
        assertEquals(1_234L, started.lastResumeMillis)
        assertEquals(started, active())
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
        repository.pauseSession()

        val second = repository.startSession(FocusPreset.MINUTES_50)

        assertEquals(first.id, second.id)
        assertEquals(SessionStatus.PAUSED, second.status)
    }

    @Test
    fun refusedStartsDoNotConsumeIds() = runTest {
        val first = repository.startSession(FocusPreset.MINUTES_15)
        repository.startSession(FocusPreset.MINUTES_50)
        repository.startSession(FocusPreset.MINUTES_25)
        repository.cancelActiveSession()

        val next = repository.startSession(FocusPreset.MINUTES_25)

        assertEquals(first.id + 1, next.id)
    }

    @Test
    fun cancelClearsTheActiveSessionAndRecordsNoCompletion() = runTest {
        repository.startSession(FocusPreset.MINUTES_25)
        clock.now = 5 * minute

        repository.cancelActiveSession()

        assertNull(active())
        assertEquals(emptyList<Any>(), completed())
        assertNull(repository.completeIfExpired())
    }

    @Test
    fun cancelWithNoActiveSessionDoesNothing() = runTest {
        repository.cancelActiveSession()

        assertNull(active())
        assertEquals(emptyList<Any>(), completed())
    }

    @Test
    fun aSessionStartedAfterCancelGetsANewId() = runTest {
        val first = repository.startSession(FocusPreset.MINUTES_25)
        repository.cancelActiveSession()

        val second = repository.startSession(FocusPreset.MINUTES_25)

        assertNotEquals(first.id, second.id)
    }

    @Test
    fun pauseThenResumeKeepsTheSessionAndExcludesPausedTime() = runTest {
        repository.startSession(FocusPreset.MINUTES_15)
        clock.now = 5 * minute
        repository.pauseSession()
        assertEquals(SessionStatus.PAUSED, active()?.status)

        clock.now = 500 * minute
        assertNull(repository.completeIfExpired())
        repository.resumeSession()
        assertEquals(SessionStatus.RUNNING, active()?.status)

        clock.now = 500 * minute + 9 * minute
        assertNull(repository.completeIfExpired())
        clock.now = 500 * minute + 10 * minute
        assertNotNull(repository.completeIfExpired())
    }

    @Test
    fun pauseWhenNothingIsActiveOrAlreadyPausedDoesNothing() = runTest {
        repository.pauseSession()
        assertNull(active())

        repository.startSession(FocusPreset.MINUTES_15)
        repository.pauseSession()
        val paused = active()
        clock.now = minute
        repository.pauseSession()
        assertEquals(paused, active())
    }

    @Test
    fun resumeWhenNothingIsActiveOrAlreadyRunningDoesNothing() = runTest {
        repository.resumeSession()
        assertNull(active())

        val running = repository.startSession(FocusPreset.MINUTES_15)
        clock.now = minute
        repository.resumeSession()
        assertEquals(running, active())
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
    fun concurrentCompletionEventsProduceExactlyOneRecord() {
        runBlocking { repository.startSession(FocusPreset.MINUTES_1) }
        clock.now = 10 * minute
        val threads = 8
        val pool = Executors.newFixedThreadPool(threads)
        val ready = CountDownLatch(threads)
        val go = CountDownLatch(1)
        val results = (1..threads).map {
            pool.submit<Any?> {
                ready.countDown()
                go.await()
                runBlocking { repository.completeIfExpired() }
            }
        }
        ready.await()
        go.countDown()
        val records = results.map { it.get() }
        pool.shutdown()

        assertEquals(1, records.count { it != null })
        assertEquals(1, runBlocking { completed() }.size)
        assertNull(runBlocking { active() })
    }

    @Test
    fun pauseAfterTheDeadlineCompletesInsteadOfPausing() = runTest {
        repository.startSession(FocusPreset.MINUTES_1)
        clock.now = 2 * minute

        repository.pauseSession()

        assertNull(active())
        assertEquals(1, completed().size)
    }

    @Test
    fun cancelAfterTheDeadlineKeepsTheCompletion() = runTest {
        repository.startSession(FocusPreset.MINUTES_1)
        clock.now = 2 * minute

        repository.cancelActiveSession()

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
        assertTrue(active()?.id == next.id)
    }
}
