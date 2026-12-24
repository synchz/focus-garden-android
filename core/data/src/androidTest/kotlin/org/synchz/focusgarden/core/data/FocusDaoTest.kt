package org.synchz.focusgarden.core.data

import android.database.sqlite.SQLiteException
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.synchz.focusgarden.core.data.room.ActiveSessionEntity
import org.synchz.focusgarden.core.data.room.CompletedSessionEntity
import org.synchz.focusgarden.core.data.room.FocusDao
import org.synchz.focusgarden.core.data.room.FocusDatabase
import org.synchz.focusgarden.core.data.room.RepositoryMetaEntity
import org.synchz.focusgarden.core.data.room.StoredCodes
import org.synchz.focusgarden.core.domain.FocusPreset
import org.synchz.focusgarden.core.domain.FocusTag
import org.synchz.focusgarden.core.domain.InterruptedSession
import org.synchz.focusgarden.core.domain.SessionStatus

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

    private fun active(id: Long, status: SessionStatus = SessionStatus.RUNNING) = ActiveSessionEntity(
        slot = ActiveSessionEntity.SLOT,
        sessionId = id,
        preset = StoredCodes.presetCode(FocusPreset.MINUTES_25),
        status = StoredCodes.statusCode(status),
        accumulatedElapsedMillis = 5L,
        lastResumeElapsedRealtimeMillis = 10L,
        lastResumeBootId = 3L,
        startedAtEpochMillis = 99L,
    )

    private fun completed(id: Long, preset: FocusPreset = FocusPreset.MINUTES_1) =
        CompletedSessionEntity(
            sessionId = id,
            preset = StoredCodes.presetCode(preset),
            plannedMillis = preset.duration.inWholeMilliseconds,
            focusedMillis = preset.duration.inWholeMilliseconds,
            startedAtEpochMillis = 1L,
            recordedAtEpochMillis = 2L,
            recordedLocalDate = "2026-03-10",
            recordedZoneId = "UTC",
        )

    private fun count(table: String): Int = db.openHelper.readableDatabase
        .query("SELECT COUNT(*) FROM $table").use { it.moveToFirst(); it.getInt(0) }

    @Test
    fun activeSessionRoundTrips() = runBlocking<Unit> {
        assertNull(dao.activeSession())
        dao.putActiveSession(active(1))
        assertEquals(active(1), dao.activeSession())
    }

    @Test
    fun everyTagCodeRoundTripsInBothSessionTables() = runBlocking<Unit> {
        FocusTag.entries.forEachIndexed { index, tag ->
            val code = StoredCodes.tagCode(tag)
            dao.putActiveSession(active(index + 1L).copy(tag = code))
            assertEquals(tag, dao.activeSession()?.toDomainOrNull()?.tag)
            dao.insertCompleted(completed(index + 1L).copy(tag = code))
        }
        assertEquals(FocusTag.entries, dao.completedSessions().map { it.toDomainOrNull()?.tag })
    }

    @Test
    fun activeSessionTableNeverHoldsTwoRows() = runBlocking<Unit> {
        dao.putActiveSession(active(1))
        dao.putActiveSession(active(2, status = SessionStatus.PAUSED))
        assertEquals(active(2, status = SessionStatus.PAUSED), dao.activeSession())
        assertEquals(1, count("active_session"))
    }

    @Test
    fun aSecondSlotIsRejectedInTheActiveSessionTable() = runBlocking<Unit> {
        dao.putActiveSession(active(1))
        assertThrows(SQLiteException::class.java) {
            runBlocking { dao.putActiveSession(active(2).copy(slot = 2)) }
        }
        assertEquals(1, count("active_session"))
        assertEquals(1L, dao.activeSession()?.sessionId)
    }

    @Test
    fun theSlotCannotBeUpdatedAwayFromOne() {
        runBlocking { dao.putActiveSession(active(1)) }
        assertThrows(SQLiteException::class.java) {
            db.openHelper.writableDatabase.execSQL("UPDATE active_session SET slot = 2")
        }
        assertThrows(SQLiteException::class.java) {
            db.openHelper.writableDatabase.execSQL(
                "INSERT INTO active_session (slot, sessionId, preset, status, " +
                    "accumulatedElapsedMillis, lastResumeElapsedRealtimeMillis) " +
                    "VALUES (3, 1, 25, 1, 0, 0)",
            )
        }
        assertEquals(1, count("active_session"))
    }

    @Test
    fun aSecondSlotIsRejectedInTheMetaTable() = runBlocking<Unit> {
        dao.putMeta(RepositoryMetaEntity.of(lastIssuedSessionId = 1))
        assertThrows(SQLiteException::class.java) {
            runBlocking { dao.putMeta(RepositoryMetaEntity.of(lastIssuedSessionId = 2).copy(slot = 2)) }
        }
        assertEquals(1, count("repository_meta"))
        assertEquals(1L, dao.meta()?.lastIssuedSessionId)
    }

    @Test
    fun clearActiveSessionRemovesTheRow() = runBlocking<Unit> {
        dao.putActiveSession(active(1))
        dao.clearActiveSession()
        assertNull(dao.activeSession())
    }

    @Test
    fun duplicateCompletionIsIgnored() = runBlocking<Unit> {
        val first = dao.insertCompleted(completed(1, FocusPreset.MINUTES_25))
        val second = dao.insertCompleted(completed(1, FocusPreset.MINUTES_50))
        assertEquals(true, first > 0)
        assertEquals(-1L, second)
        assertEquals(listOf(completed(1, FocusPreset.MINUTES_25)), dao.completedSessions())
    }

    @Test
    fun completedSessionsComeBackOldestFirst() = runBlocking<Unit> {
        dao.insertCompleted(completed(3))
        dao.insertCompleted(completed(1))
        dao.insertCompleted(completed(2))
        assertEquals(listOf(1L, 2L, 3L), dao.completedSessions().map { it.sessionId })
    }

    @Test
    fun metaRoundTripsAndReplaces() = runBlocking<Unit> {
        assertNull(dao.meta())
        dao.putMeta(RepositoryMetaEntity.of(lastIssuedSessionId = 4, lastAcknowledgedCompletionId = 2))
        val notice = InterruptedSession(sessionId = 4, preset = FocusPreset.MINUTES_15)
        dao.putMeta(
            RepositoryMetaEntity.of(
                lastIssuedSessionId = 5,
                lastAcknowledgedCompletionId = 3,
                interruption = notice,
            ),
        )
        val stored = dao.meta()!!
        assertEquals(5L, stored.lastIssuedSessionId)
        assertEquals(3L, stored.lastAcknowledgedCompletionId)
        assertEquals(notice, stored.interruption())
    }

    @Test
    fun codesAreFixedAndRoundTrip() {
        assertEquals(listOf(1, 15, 25, 50), FocusPreset.entries.map(StoredCodes::presetCode))
        assertEquals(1, StoredCodes.statusCode(SessionStatus.RUNNING))
        assertEquals(2, StoredCodes.statusCode(SessionStatus.PAUSED))
        FocusPreset.entries.forEach {
            assertEquals(it, StoredCodes.presetOrNull(StoredCodes.presetCode(it)))
        }
        assertNull(StoredCodes.presetOrNull(StoredCodes.UNKNOWN))
        assertNull(StoredCodes.statusOrNull(StoredCodes.UNKNOWN))
    }
}
