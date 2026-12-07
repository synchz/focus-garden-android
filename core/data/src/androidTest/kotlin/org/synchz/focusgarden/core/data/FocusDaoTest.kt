package org.synchz.focusgarden.core.data

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.synchz.focusgarden.core.data.room.ActiveSessionEntity
import org.synchz.focusgarden.core.data.room.CompletedSessionEntity
import org.synchz.focusgarden.core.data.room.FocusDao
import org.synchz.focusgarden.core.data.room.FocusDatabase
import org.synchz.focusgarden.core.data.room.RepositoryMetaEntity

@RunWith(AndroidJUnit4::class)
class FocusDaoTest {
    private lateinit var db: FocusDatabase
    private lateinit var dao: FocusDao

    @Before
    fun openDatabase() {
        db = inMemoryDatabase(ApplicationProvider.getApplicationContext())
        dao = db.focusDao()
    }

    @After
    fun closeDatabase() = db.close()

    private fun active(id: Long, status: String = "RUNNING") = ActiveSessionEntity(
        sessionId = id, preset = "MINUTES_25", status = status,
        accumulatedElapsedMillis = 5L, lastResumeElapsedRealtimeMillis = 10L,
        lastResumeWallClockMillis = 20L, lastResumeBootId = 3L,
    )

    @Test
    fun activeSessionRoundTrips() = runBlocking {
        assertNull(dao.activeSession())
        dao.putActiveSession(active(1))
        assertEquals(active(1), dao.activeSession())
    }

    @Test
    fun activeSessionTableNeverHoldsTwoRows() = runBlocking {
        dao.putActiveSession(active(1))
        dao.putActiveSession(active(2, status = "PAUSED"))
        assertEquals(active(2, status = "PAUSED"), dao.activeSession())
        val rows = db.openHelper.readableDatabase
            .query("SELECT COUNT(*) FROM active_session").use { it.moveToFirst(); it.getInt(0) }
        assertEquals(1, rows)
    }

    @Test
    fun clearActiveSessionRemovesTheRow() = runBlocking {
        dao.putActiveSession(active(1))
        dao.clearActiveSession()
        assertNull(dao.activeSession())
    }

    @Test
    fun duplicateCompletionIsIgnored() = runBlocking {
        val first = dao.insertCompleted(CompletedSessionEntity(1, "MINUTES_25", 1_500_000L))
        val second = dao.insertCompleted(CompletedSessionEntity(1, "MINUTES_50", 9L))
        assertEquals(true, first > 0)
        assertEquals(-1L, second)
        assertEquals(listOf(CompletedSessionEntity(1, "MINUTES_25", 1_500_000L)), dao.completedSessions())
    }

    @Test
    fun completedSessionsComeBackOldestFirst() = runBlocking {
        dao.insertCompleted(CompletedSessionEntity(3, "MINUTES_1", 60_000L))
        dao.insertCompleted(CompletedSessionEntity(1, "MINUTES_1", 60_000L))
        dao.insertCompleted(CompletedSessionEntity(2, "MINUTES_1", 60_000L))
        assertEquals(listOf(1L, 2L, 3L), dao.completedSessions().map { it.sessionId })
    }

    @Test
    fun metaRoundTripsAndReplaces() = runBlocking {
        assertNull(dao.meta())
        dao.putMeta(RepositoryMetaEntity(lastIssuedSessionId = 4, lastAcknowledgedCompletionId = 2))
        dao.putMeta(RepositoryMetaEntity(lastIssuedSessionId = 5, lastAcknowledgedCompletionId = 3))
        assertEquals(RepositoryMetaEntity(lastIssuedSessionId = 5, lastAcknowledgedCompletionId = 3), dao.meta())
    }
}
