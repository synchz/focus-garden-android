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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.synchz.focusgarden.core.data.room.FocusDatabase
import org.synchz.focusgarden.core.domain.FocusPreset
import org.synchz.focusgarden.core.domain.RepositoryResult
import org.synchz.focusgarden.core.domain.SessionMutationResult
import org.synchz.focusgarden.core.domain.SessionStatus
import org.synchz.focusgarden.core.domain.testing.FakeBootIdentity
import org.synchz.focusgarden.core.domain.testing.FakeClock
import org.synchz.focusgarden.core.domain.testing.FakeWallClock
import org.synchz.focusgarden.core.domain.testing.FakeZoneProvider
import org.synchz.focusgarden.core.domain.testing.MINUTE

/**
 * Checks that are specific to the Room repository: what is stored, rollback when a write fails,
 * how often the database is touched and concurrency. Behavior every repository shares is in
 * [RoomContractTest].
 */
@RunWith(AndroidJUnit4::class)
class RoomFocusRepositoryTest {
    private lateinit var db: FocusDatabase
    private lateinit var dao: FlakyDao
    private lateinit var scope: CoroutineScope
    private val clock = FakeClock()
    private val wall = FakeWallClock()
    private val boot = FakeBootIdentity()
    private val zone = FakeZoneProvider()
    private lateinit var repository: RoomFocusRepository

    @Before
    fun openDatabase() {
        db = inMemoryDatabase(ApplicationProvider.getApplicationContext())
        dao = FlakyDao(db.focusDao())
        scope = newScope()
        repository = RoomFocusRepository(db, clock, wall, boot, zone, scope, dao)
    }

    @After
    fun closeDatabase() {
        scope.cancel()
        db.close()
    }

    private fun active() = repository.state.value.activeSession
    private fun completed() = repository.state.value.completedSessions

    @Test
    fun startStoresTheSessionWithItsReadings() = runBlocking<Unit> {
        val session = repository.startSession(FocusPreset.MINUTES_25).ok()
        assertEquals(SessionStatus.RUNNING, session.status)
        assertEquals(session, active())
        val row = dao.activeSession()!!
        assertEquals(session.id, row.sessionId)
        assertEquals(1L, row.lastResumeBootId)
        assertEquals(wall.now, row.startedAtEpochMillis)
        assertEquals(session, row.toDomainOrNull())
    }

    @Test
    fun pauseThenResumeIsStored() = runBlocking<Unit> {
        val s = repository.startSession(FocusPreset.MINUTES_25).ok()
        clock.now += 5 * MINUTE
        assertEquals(SessionMutationResult.APPLIED, repository.pauseSession(s.id).ok())
        assertEquals(SessionStatus.PAUSED, dao.activeSession()?.toDomainOrNull()?.status)
        assertEquals(5 * MINUTE, dao.activeSession()?.accumulatedElapsedMillis)
        clock.now += 60 * MINUTE
        assertEquals(SessionMutationResult.APPLIED, repository.resumeSession(s.id).ok())
        assertEquals(clock.now, dao.activeSession()?.lastResumeElapsedRealtimeMillis)
        assertEquals(s.startedAtEpochMillis, dao.activeSession()?.startedAtEpochMillis)
    }

    @Test
    fun cancelLeavesNoRowsAndCancelAfterTheDeadlineStoresTheCompletion() = runBlocking<Unit> {
        val a = repository.startSession(FocusPreset.MINUTES_25).ok()
        repository.cancelActiveSession(a.id).ok()
        assertNull(dao.activeSession())
        assertTrue(dao.completedSessions().isEmpty())

        val b = repository.startSession(FocusPreset.MINUTES_1).ok()
        clock.now += 2 * MINUTE
        assertEquals(SessionMutationResult.COMPLETED, repository.cancelActiveSession(b.id).ok())
        assertEquals(listOf(b.id), dao.completedSessions().map { it.sessionId })
        assertNull(dao.activeSession())
    }

    @Test
    fun theCompletedRowStoresEveryHistoryField() = runBlocking<Unit> {
        repository.startSession(FocusPreset.MINUTES_1).ok()
        clock.now += 2 * MINUTE
        wall.now += 2 * MINUTE
        val record = repository.completeIfExpired().ok()!!
        val row = dao.completedSessions().single()
        assertEquals(60_000L, row.plannedMillis)
        assertEquals(60_000L, row.focusedMillis)
        assertEquals(record.startedAtEpochMillis, row.startedAtEpochMillis)
        assertEquals(wall.now, row.recordedAtEpochMillis)
        assertEquals(record.recordedLocalDate.toString(), row.recordedLocalDate)
        assertEquals("UTC", row.recordedZoneId)
        assertEquals(record, row.toDomainOrNull())
    }

    @Test
    fun startAcknowledgesTheEarlierCompletionInTheMetaRow() = runBlocking<Unit> {
        val old = repository.startSession(FocusPreset.MINUTES_1).ok()
        clock.now += 5 * MINUTE
        val new = repository.startSession(FocusPreset.MINUTES_15).ok()
        assertEquals(old.id, dao.meta()?.lastAcknowledgedCompletionId)
        assertEquals(new.id, dao.activeSession()?.sessionId)
    }

    @Test
    fun concurrentCompleteIfExpiredGivesExactlyOneRow() = runBlocking<Unit> {
        repository.startSession(FocusPreset.MINUTES_1).ok()
        clock.now += 2 * MINUTE
        val results = (1..16).map {
            async(Dispatchers.Default) { repository.completeIfExpired().ok() }
        }.awaitAll()
        assertEquals(1, results.count { it != null })
        assertEquals(1, dao.completedSessions().size)
    }

    @Test
    fun concurrentStartsCreateOneSession() = runBlocking<Unit> {
        val started = (1..16).map {
            async(Dispatchers.Default) { repository.startSession(FocusPreset.MINUTES_25).ok() }
        }.awaitAll()
        assertEquals(1, started.map { it.id }.toSet().size)
        assertEquals(1L, dao.meta()?.lastIssuedSessionId)
    }

    @Test
    fun failedInsertDuringCompletionLeavesTheActiveRowAndNoRecord() = runBlocking<Unit> {
        val s = repository.startSession(FocusPreset.MINUTES_1).ok()
        clock.now += 2 * MINUTE
        dao.failInsertCompleted = true
        val result = repository.completeIfExpired()
        assertTrue(result is RepositoryResult.Failed)
        // The clear that ran before the failing insert was rolled back.
        assertEquals(s.id, dao.activeSession()?.sessionId)
        assertTrue(dao.completedSessions().isEmpty())
        assertEquals(s, active())
        assertTrue(completed().isEmpty())

        dao.failInsertCompleted = false
        assertEquals(s.id, repository.completeIfExpired().ok()?.id)
        assertEquals(1, dao.completedSessions().size)
        assertNull(dao.activeSession())
    }

    @Test
    fun failedWriteDuringStartLeavesNoSessionAndNoSnapshotChange() = runBlocking<Unit> {
        dao.failPutMeta = true
        assertTrue(repository.startSession(FocusPreset.MINUTES_25) is RepositoryResult.Failed)
        assertNull(dao.activeSession())
        assertNull(active())

        dao.failPutMeta = false
        val s = repository.startSession(FocusPreset.MINUTES_25).ok()
        assertEquals(s.id, dao.activeSession()?.sessionId)
        // The id counter was rolled back with the transaction: no id was skipped.
        assertEquals(1L, s.id)
        assertEquals(1L, dao.meta()?.lastIssuedSessionId)
    }

    @Test
    fun pauseResumeAndCancelFailuresKeepTheCommittedSnapshot() = runBlocking<Unit> {
        val s = repository.startSession(FocusPreset.MINUTES_25).ok()
        val committed = repository.state.value
        clock.now += MINUTE

        dao.failPutActive = true
        assertTrue(repository.pauseSession(s.id) is RepositoryResult.Failed)
        assertEquals(committed, repository.state.value)
        assertEquals(SessionStatus.RUNNING, dao.activeSession()?.toDomainOrNull()?.status)
        dao.failPutActive = false

        repository.pauseSession(s.id).ok()
        val paused = repository.state.value
        dao.failPutActive = true
        assertTrue(repository.resumeSession(s.id) is RepositoryResult.Failed)
        assertEquals(paused, repository.state.value)
        dao.failPutActive = false

        dao.failPutMeta = true
        assertTrue(repository.cancelActiveSession(s.id) is RepositoryResult.Failed)
        assertEquals(paused, repository.state.value)
        assertNotNull(dao.activeSession())
    }

    @Test
    fun failedInsertDuringCancelAfterDeadlineKeepsTheSession() = runBlocking<Unit> {
        val s = repository.startSession(FocusPreset.MINUTES_1).ok()
        clock.now += 2 * MINUTE
        dao.failInsertCompleted = true
        assertTrue(repository.cancelActiveSession(s.id) is RepositoryResult.Failed)
        assertEquals(s.id, dao.activeSession()?.sessionId)
        assertTrue(dao.completedSessions().isEmpty())
    }

    @Test
    fun aClosedDatabaseGivesFailedResultsAndNeverThrows() = runBlocking<Unit> {
        val s = repository.startSession(FocusPreset.MINUTES_25).ok()
        val committed = repository.state.value
        db.close()
        assertTrue(repository.pauseSession(s.id) is RepositoryResult.Failed)
        assertTrue(repository.startSession(FocusPreset.MINUTES_15) is RepositoryResult.Failed)
        assertTrue(repository.acknowledgeCompletion(1) is RepositoryResult.Success)
        assertEquals(committed, repository.state.value)
    }

    @Test
    fun completeIfExpiredDoesNotTouchTheDatabaseWhileNothingHasExpired() = runBlocking<Unit> {
        repository.startSession(FocusPreset.MINUTES_25).ok()
        dao.calls.set(0)
        repeat(5) {
            clock.now += MINUTE
            assertNull(repository.completeIfExpired().ok())
        }
        assertEquals(0, dao.calls.get())
    }
}
