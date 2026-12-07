package org.synchz.focusgarden.core.data

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.synchz.focusgarden.core.data.room.FocusDatabase
import org.synchz.focusgarden.core.domain.FocusPreset
import org.synchz.focusgarden.core.domain.SessionMutationResult
import org.synchz.focusgarden.core.domain.SessionStatus

@RunWith(AndroidJUnit4::class)
class RoomFocusRepositoryTest {
    private lateinit var db: FocusDatabase
    private lateinit var dao: FlakyDao
    private lateinit var scope: CoroutineScope
    private val clock = FakeClock()
    private val wall = FakeWallClock()
    private val boot = FakeBootIdentity()
    private lateinit var repository: RoomFocusRepository

    @Before
    fun openDatabase() {
        db = inMemoryDatabase(ApplicationProvider.getApplicationContext())
        dao = FlakyDao(db.focusDao())
        scope = newScope()
        repository = RoomFocusRepository(db, clock, wall, boot, scope, dao)
    }

    @After
    fun closeDatabase() {
        scope.cancel()
        db.close()
    }

    private fun active() = repository.state.value.activeSession
    private fun completed() = repository.state.value.completedSessions

    @Test
    fun startCreatesARunningSessionAndStoresIt() = runBlocking {
        val session = repository.startSession(FocusPreset.MINUTES_25)
        assertEquals(SessionStatus.RUNNING, session.status)
        assertEquals(session, active())
        assertEquals(session.id, dao.activeSession()?.sessionId)
        assertEquals(wall.now, dao.activeSession()?.lastResumeWallClockMillis)
        assertEquals(1L, dao.activeSession()?.lastResumeBootId)
    }

    @Test
    fun startWhileActiveReturnsTheSameSession() = runBlocking {
        val first = repository.startSession(FocusPreset.MINUTES_25)
        val second = repository.startSession(FocusPreset.MINUTES_50)
        assertEquals(first, second)
        assertEquals(FocusPreset.MINUTES_25, dao.activeSession()?.toDomain()?.preset)
    }

    @Test
    fun pauseThenResumeIsStored() = runBlocking {
        val s = repository.startSession(FocusPreset.MINUTES_25)
        clock.now += 5 * MINUTE
        assertEquals(SessionMutationResult.APPLIED, repository.pauseSession(s.id))
        assertEquals(SessionStatus.PAUSED, dao.activeSession()?.toDomain()?.status)
        assertEquals(5 * MINUTE, dao.activeSession()?.accumulatedElapsedMillis)
        clock.now += 60 * MINUTE
        assertEquals(SessionMutationResult.APPLIED, repository.resumeSession(s.id))
        assertEquals(SessionStatus.RUNNING, active()?.status)
        assertEquals(clock.now, dao.activeSession()?.lastResumeElapsedRealtimeMillis)
    }

    @Test
    fun pausingAPausedSessionIsRejectedAndResumingARunningOneToo() = runBlocking {
        val s = repository.startSession(FocusPreset.MINUTES_25)
        assertEquals(SessionMutationResult.REJECTED, repository.resumeSession(s.id))
        repository.pauseSession(s.id)
        assertEquals(SessionMutationResult.REJECTED, repository.pauseSession(s.id))
    }

    @Test
    fun cancelBeforeTheDeadlineClearsWithoutARecord() = runBlocking {
        val s = repository.startSession(FocusPreset.MINUTES_25)
        clock.now += MINUTE
        assertEquals(SessionMutationResult.APPLIED, repository.cancelActiveSession(s.id))
        assertNull(dao.activeSession())
        assertTrue(dao.completedSessions().isEmpty())
        assertNull(active())
    }

    @Test
    fun cancelAfterTheDeadlineCompletesInstead() = runBlocking {
        val s = repository.startSession(FocusPreset.MINUTES_1)
        clock.now += 2 * MINUTE
        assertEquals(SessionMutationResult.COMPLETED, repository.cancelActiveSession(s.id))
        assertEquals(listOf(s.id), dao.completedSessions().map { it.sessionId })
        assertNull(dao.activeSession())
    }

    @Test
    fun pauseAfterTheDeadlineCompletesInstead() = runBlocking {
        val s = repository.startSession(FocusPreset.MINUTES_1)
        clock.now += 2 * MINUTE
        assertEquals(SessionMutationResult.COMPLETED, repository.pauseSession(s.id))
        assertEquals(1, dao.completedSessions().size)
    }

    @Test
    fun staleSessionIdsAreRejectedForEveryMutationAndChangeNothing() = runBlocking {
        val s = repository.startSession(FocusPreset.MINUTES_25)
        val stale = s.id + 100
        assertEquals(SessionMutationResult.STALE_SESSION, repository.pauseSession(stale))
        assertEquals(SessionMutationResult.STALE_SESSION, repository.resumeSession(stale))
        assertEquals(SessionMutationResult.STALE_SESSION, repository.cancelActiveSession(stale))
        assertEquals(s, active())
        assertEquals(s, dao.activeSession()?.toDomain())
    }

    @Test
    fun mutationsWithNoActiveSessionAreStale() = runBlocking {
        assertEquals(SessionMutationResult.STALE_SESSION, repository.pauseSession(1))
        assertEquals(SessionMutationResult.STALE_SESSION, repository.cancelActiveSession(1))
        assertNull(repository.completeIfExpired())
    }

    @Test
    fun staleIdOfAnEarlierSessionCannotChangeALaterOne() = runBlocking {
        val first = repository.startSession(FocusPreset.MINUTES_25)
        repository.cancelActiveSession(first.id)
        val second = repository.startSession(FocusPreset.MINUTES_25)
        assertNotEquals(first.id, second.id)
        assertEquals(SessionMutationResult.STALE_SESSION, repository.pauseSession(first.id))
        assertEquals(SessionStatus.RUNNING, active()?.status)
    }

    @Test
    fun startAfterTheDeadlineRecordsTheOldSessionAndStartsANewOne() = runBlocking {
        val old = repository.startSession(FocusPreset.MINUTES_1)
        clock.now += 5 * MINUTE
        val new = repository.startSession(FocusPreset.MINUTES_15)
        assertNotEquals(old.id, new.id)
        assertEquals(listOf(old.id), dao.completedSessions().map { it.sessionId })
        assertEquals(new.id, dao.activeSession()?.sessionId)
        // Starting acknowledges the earlier completion.
        assertEquals(old.id, dao.meta()?.lastAcknowledgedCompletionId)
    }

    @Test
    fun completeIfExpiredRecordsOnceForRepeatedCalls() = runBlocking {
        val s = repository.startSession(FocusPreset.MINUTES_1)
        assertNull(repository.completeIfExpired())
        clock.now += 2 * MINUTE
        val record = repository.completeIfExpired()
        assertEquals(s.id, record?.id)
        repeat(10) { assertNull(repository.completeIfExpired()) }
        assertEquals(1, dao.completedSessions().size)
        assertEquals(1, completed().size)
    }

    @Test
    fun concurrentCompleteIfExpiredGivesExactlyOneRow() = runBlocking {
        repository.startSession(FocusPreset.MINUTES_1)
        clock.now += 2 * MINUTE
        val results = (1..16).map {
            async(Dispatchers.Default) { repository.completeIfExpired() }
        }.awaitAll()
        assertEquals(1, results.count { it != null })
        assertEquals(1, dao.completedSessions().size)
    }

    @Test
    fun concurrentStartsCreateOneSession() = runBlocking {
        val started = (1..16).map {
            async(Dispatchers.Default) { repository.startSession(FocusPreset.MINUTES_25) }
        }.awaitAll()
        assertEquals(1, started.map { it.id }.toSet().size)
        assertEquals(1L, dao.meta()?.lastIssuedSessionId)
    }

    @Test
    fun acknowledgementIsStoredAndIgnoredForUnknownIds() = runBlocking {
        val s = repository.startSession(FocusPreset.MINUTES_1)
        clock.now += 2 * MINUTE
        repository.completeIfExpired()
        assertNotNull(repository.state.value.unacknowledgedCompletion)
        repository.acknowledgeCompletion(s.id + 50)
        assertEquals(0L, dao.meta()?.lastAcknowledgedCompletionId ?: 0L)
        repository.acknowledgeCompletion(s.id)
        repository.acknowledgeCompletion(s.id)
        assertEquals(s.id, dao.meta()?.lastAcknowledgedCompletionId)
        assertNull(repository.state.value.unacknowledgedCompletion)
    }

    @Test
    fun failedInsertDuringCompletionLeavesTheActiveRowAndNoRecord() = runBlocking {
        val s = repository.startSession(FocusPreset.MINUTES_1)
        clock.now += 2 * MINUTE
        dao.failInsertCompleted = true
        val failure = runCatching { repository.completeIfExpired() }.exceptionOrNull()
        assertTrue(failure is IllegalStateException)
        // The clear that ran before the failing insert was rolled back.
        assertEquals(s.id, dao.activeSession()?.sessionId)
        assertTrue(dao.completedSessions().isEmpty())
        assertEquals(s, active())
        assertTrue(completed().isEmpty())

        dao.failInsertCompleted = false
        assertEquals(s.id, repository.completeIfExpired()?.id)
        assertEquals(1, dao.completedSessions().size)
        assertNull(dao.activeSession())
    }

    @Test
    fun failedWriteDuringStartLeavesNoSessionAndNoSnapshotChange() = runBlocking {
        dao.failPutMeta = true
        val failure = runCatching { repository.startSession(FocusPreset.MINUTES_25) }.exceptionOrNull()
        assertTrue(failure is IllegalStateException)
        assertNull(dao.activeSession())
        assertNull(active())

        dao.failPutMeta = false
        val s = repository.startSession(FocusPreset.MINUTES_25)
        assertEquals(s.id, dao.activeSession()?.sessionId)
        // The id counter was rolled back with the transaction: no id was skipped.
        assertEquals(1L, s.id)
        assertEquals(1L, dao.meta()?.lastIssuedSessionId)
    }

    @Test
    fun failedInsertDuringCancelAfterDeadlineKeepsTheSession() = runBlocking {
        val s = repository.startSession(FocusPreset.MINUTES_1)
        clock.now += 2 * MINUTE
        dao.failInsertCompleted = true
        runCatching { repository.cancelActiveSession(s.id) }
        assertEquals(s.id, dao.activeSession()?.sessionId)
        assertTrue(dao.completedSessions().isEmpty())
    }

    @Test
    fun completeIfExpiredDoesNotTouchTheDatabaseWhileNothingHasExpired() = runBlocking {
        repository.startSession(FocusPreset.MINUTES_25)
        dao.calls.set(0)
        repeat(5) {
            clock.now += MINUTE
            assertNull(repository.completeIfExpired())
        }
        assertEquals(0, dao.calls.get())
    }
}
