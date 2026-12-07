package org.synchz.focusgarden.core.data

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.synchz.focusgarden.core.data.room.FocusDatabase
import org.synchz.focusgarden.core.domain.FocusPreset
import org.synchz.focusgarden.core.domain.RepositoryResult
import org.synchz.focusgarden.core.domain.RepositoryStatus
import org.synchz.focusgarden.core.domain.SessionStatus
import org.synchz.focusgarden.core.domain.testing.FakeBootIdentity
import org.synchz.focusgarden.core.domain.testing.FakeClock
import org.synchz.focusgarden.core.domain.testing.FakeWallClock
import org.synchz.focusgarden.core.domain.testing.FakeZoneProvider
import org.synchz.focusgarden.core.domain.testing.MINUTE

/**
 * Persistence failures (B02) and cancellation (N01) on the Room repository. A test DAO fails on
 * request or pauses inside a call, so each case is deterministic and needs no sleeping.
 */
@RunWith(AndroidJUnit4::class)
class RoomFailureAndCancellationTest {
    private lateinit var db: FocusDatabase
    private lateinit var dao: FlakyDao
    private lateinit var scope: CoroutineScope
    private val clock = FakeClock()
    private val wall = FakeWallClock()
    private val boot = FakeBootIdentity()
    private val zone = FakeZoneProvider()

    @Before
    fun openDatabase() {
        db = inMemoryDatabase(ApplicationProvider.getApplicationContext())
        dao = FlakyDao(db.focusDao())
        scope = newScope()
    }

    @After
    fun closeDatabase() {
        scope.cancel()
        db.close()
    }

    private fun newRepository() = RoomFocusRepository(db, clock, wall, boot, zone, scope, dao)

    /** The published snapshot equals what the database holds. */
    private suspend fun assertSnapshotMatchesDatabase(repository: RoomFocusRepository) {
        val state = repository.state.value
        assertEquals(dao.activeSession()?.toDomainOrNull(), state.activeSession)
        assertEquals(
            dao.completedSessions().mapNotNull { it.toDomainOrNull() },
            state.completedSessions,
        )
        assertEquals(dao.meta()?.lastAcknowledgedCompletionId ?: 0L, state.lastAcknowledgedCompletionId)
        assertEquals(dao.meta()?.interruption(), state.interruptedSession)
    }

    // Persistence failures

    @Test
    fun aFailedFirstLoadIsFailedNotAnEmptyReadyState() = runBlocking<Unit> {
        dao.failReads = true
        val repository = newRepository()
        val result = repository.retry()
        assertTrue(result is RepositoryResult.Failed)
        val status = repository.state.value.status
        assertTrue("status was $status", status is RepositoryStatus.Failed)
        assertTrue((status as RepositoryStatus.Failed).error.retryable)
    }

    @Test
    fun theFirstLoadFailsThenSucceedsOnRetryAndTheStoredSessionAppears() = runBlocking<Unit> {
        // A session exists in the database before the load that fails.
        val before = newRepository()
        val session = before.startSession(FocusPreset.MINUTES_25).ok()

        dao.failReads = true
        val repository = newRepository()
        assertTrue(repository.retry() is RepositoryResult.Failed)
        assertNull(repository.state.value.activeSession)
        assertTrue(repository.state.value.status is RepositoryStatus.Failed)

        dao.failReads = false
        repository.retry().ok()
        assertEquals(RepositoryStatus.Ready, repository.state.value.status)
        assertEquals(session.id, repository.state.value.activeSession?.id)
    }

    @Test
    fun anOperationAfterAFailedLoadReturnsFailedAndDoesNotThrow() = runBlocking<Unit> {
        dao.failReads = true
        val repository = newRepository()
        assertTrue(repository.startSession(FocusPreset.MINUTES_25) is RepositoryResult.Failed)
        assertTrue(repository.pauseSession(1) is RepositoryResult.Failed)
        assertTrue(repository.completeIfExpired() is RepositoryResult.Failed)
        assertTrue(repository.state.value.status is RepositoryStatus.Failed)
        // Read the table directly only after the injected read failure is switched off.
        dao.failReads = false
        assertNull(dao.activeSession())
    }

    @Test
    fun theStatusIsReadyAfterASuccessfulLoad() = runBlocking<Unit> {
        val repository = newRepository()
        repository.retry().ok()
        assertEquals(RepositoryStatus.Ready, repository.state.value.status)
    }

    @Test
    fun aCompletionInsertThatFailsLeavesTheSessionRecoverableAfterARestart() = runBlocking<Unit> {
        val repository = newRepository()
        val s = repository.startSession(FocusPreset.MINUTES_1).ok()
        clock.now += 2 * MINUTE
        dao.failInsertCompleted = true
        assertTrue(repository.completeIfExpired() is RepositoryResult.Failed)
        // The next process finds the session still active and completes it.
        dao.failInsertCompleted = false
        val restarted = newRepository()
        assertEquals(s.id, restarted.completeIfExpired().ok()?.id)
        assertSnapshotMatchesDatabase(restarted)
    }

    // Cancellation

    @Test
    fun cancellationWhileWaitingForTheMutexLeavesStateUnchanged() = runBlocking<Unit> {
        val repository = newRepository()
        repository.retry().ok()
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        dao.beforePutActive = {
            entered.complete(Unit)
            release.await()
        }
        val starting = async(Dispatchers.IO) { repository.startSession(FocusPreset.MINUTES_25) }
        withTimeout(TIMEOUT_MILLIS) { entered.await() }

        // The start holds the lock. This cancel request queues behind it, then is cancelled. If it
        // ran, it would cancel the session the start is creating.
        val waiting = launch(start = CoroutineStart.UNDISPATCHED) { repository.cancelActiveSession(1) }
        waiting.cancel()
        waiting.join()
        assertTrue(waiting.isCancelled)

        release.complete(Unit)
        val session = withTimeout(TIMEOUT_MILLIS) { starting.await() }.ok()
        assertEquals(session, repository.state.value.activeSession)
        assertEquals(SessionStatus.RUNNING, repository.state.value.activeSession?.status)
        assertSnapshotMatchesDatabase(repository)
    }

    @Test
    fun cancellationAfterAcquiringTheMutexStillCompletesTheOperationConsistently() = runBlocking<Unit> {
        val repository = newRepository()
        repository.retry().ok()
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        dao.beforePutActive = {
            entered.complete(Unit)
            release.await()
        }
        val starting = async(Dispatchers.IO) { repository.startSession(FocusPreset.MINUTES_25) }
        withTimeout(TIMEOUT_MILLIS) { entered.await() }

        starting.cancel() // the caller goes away while the operation holds the lock
        release.complete(Unit)
        starting.join()

        // The operation finished: session stored and published, both the same.
        assertNotNull(repository.state.value.activeSession)
        assertNotNull(dao.activeSession())
        assertSnapshotMatchesDatabase(repository)
        // And the lock is free again.
        assertNull(withTimeout(TIMEOUT_MILLIS) { repository.completeIfExpired() }.ok())
    }

    @Test
    fun cancellationDuringASuspendedDaoCallInsideTheCompletionKeepsStateAndDatabaseInStep() = runBlocking<Unit> {
        val repository = newRepository()
        val s = repository.startSession(FocusPreset.MINUTES_1).ok()
        clock.now += 2 * MINUTE
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        dao.beforeInsertCompleted = {
            entered.complete(Unit)
            release.await()
        }
        val completing = async(Dispatchers.IO) { repository.completeIfExpired() }
        withTimeout(TIMEOUT_MILLIS) { entered.await() }

        completing.cancel()
        // Nothing is published while the transaction is open.
        assertEquals(s.id, repository.state.value.activeSession?.id)
        release.complete(Unit)
        completing.join()

        assertNull(repository.state.value.activeSession)
        assertEquals(listOf(s.id), repository.state.value.completedSessions.map { it.id })
        assertEquals(1, dao.completedSessions().size)
        assertNull(dao.activeSession())
        assertSnapshotMatchesDatabase(repository)
    }

    @Test
    fun theSnapshotMatchesTheDatabaseAfterAMixOfOperations() = runBlocking<Unit> {
        val repository = newRepository()
        val a = repository.startSession(FocusPreset.MINUTES_25).ok()
        assertSnapshotMatchesDatabase(repository)
        clock.now += MINUTE
        repository.pauseSession(a.id).ok()
        assertSnapshotMatchesDatabase(repository)
        repository.resumeSession(a.id).ok()
        clock.now += 30 * MINUTE
        repository.completeIfExpired().ok()
        assertSnapshotMatchesDatabase(repository)
        repository.acknowledgeCompletion(a.id).ok()
        val b = repository.startSession(FocusPreset.MINUTES_1).ok()
        repository.cancelActiveSession(b.id).ok()
        assertSnapshotMatchesDatabase(repository)
    }

    private companion object {
        const val TIMEOUT_MILLIS = 10_000L
    }
}
