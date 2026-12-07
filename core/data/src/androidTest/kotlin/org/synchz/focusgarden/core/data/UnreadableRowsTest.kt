package org.synchz.focusgarden.core.data

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.synchz.focusgarden.core.data.room.FocusDatabase
import org.synchz.focusgarden.core.domain.FocusPreset
import org.synchz.focusgarden.core.domain.RepositoryStatus
import org.synchz.focusgarden.core.domain.testing.FakeBootIdentity
import org.synchz.focusgarden.core.domain.testing.FakeClock
import org.synchz.focusgarden.core.domain.testing.FakeWallClock
import org.synchz.focusgarden.core.domain.testing.FakeZoneProvider

/**
 * Rows this version cannot read (for example written by a newer version) are never silently
 * dropped. An unreadable completed row stays in the database and is counted. An unreadable active
 * row becomes an interruption notice. Rows are written with plain SQL, to stand for another version.
 */
@RunWith(AndroidJUnit4::class)
class UnreadableRowsTest {
    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val name = "unreadable-rows-test.db"
    private lateinit var db: FocusDatabase
    private val scope = newScope()
    private val clock = FakeClock()

    @Before
    fun openDatabase() {
        context.deleteDatabase(name)
        db = fileDatabase(context, name)
        db.openHelper.writableDatabase // creates the file with the current schema
    }

    @After
    fun closeDatabase() {
        scope.cancel()
        db.close()
        context.deleteDatabase(name)
    }

    private fun sql(statement: String) = db.openHelper.writableDatabase.execSQL(statement)

    private fun count(table: String): Int = db.openHelper.readableDatabase
        .query("SELECT COUNT(*) FROM $table").use { it.moveToFirst(); it.getInt(0) }

    private fun completedRow(id: Long, preset: Int, date: String? = "2026-03-10") =
        "INSERT INTO completed_session (sessionId, preset, plannedMillis, focusedMillis, " +
            "startedAtEpochMillis, recordedAtEpochMillis, recordedLocalDate, recordedZoneId) " +
            "VALUES ($id, $preset, 60000, 60000, 1, 2, ${date?.let { "'$it'" }}, 'UTC')"

    private fun repository() = RoomFocusRepository(
        db, clock, FakeWallClock(), FakeBootIdentity(7L), FakeZoneProvider(), scope,
    )

    @Test
    fun anUnreadableCompletedRowIsKeptAndCounted() = runBlocking<Unit> {
        sql(completedRow(1, preset = 1))
        sql(completedRow(2, preset = 99)) // a preset code this version does not know
        sql(completedRow(3, preset = 15, date = "not-a-date"))
        sql(completedRow(4, preset = 25))

        val repository = repository()
        repository.retry().ok()

        val state = repository.state.value
        assertEquals(RepositoryStatus.Ready, state.status)
        assertEquals(listOf(1L, 4L), state.completedSessions.map { it.id })
        assertEquals(2, state.unreadableCompletedCount)
        // Nothing was deleted.
        assertEquals(4, count("completed_session"))
        // Their ids are not reused.
        assertEquals(5L, repository.startSession(FocusPreset.MINUTES_1).ok().id)
        assertEquals(4, count("completed_session"))
    }

    @Test
    fun anUnreadableActiveRowBecomesAnInterruptionNoticeInsteadOfASilentDelete() = runBlocking<Unit> {
        sql(
            "INSERT INTO active_session (slot, sessionId, preset, status, accumulatedElapsedMillis, " +
                "lastResumeElapsedRealtimeMillis, lastResumeBootId, startedAtEpochMillis) " +
                "VALUES (1, 6, 99, 1, 0, 1000, 7, 5)",
        )

        val repository = repository()
        repository.retry().ok()

        val state = repository.state.value
        assertNull(state.activeSession)
        assertEquals(6L, state.interruptedSession?.sessionId)
        assertNull(state.interruptedSession?.preset)
        assertEquals(0, count("active_session"))
        assertEquals(0, count("completed_session"))
        // The notice is stored, so it survives a restart until it is dismissed.
        assertEquals(6L, db.focusDao().meta()?.interruptedSessionId)
        assertEquals(7L, repository.startSession(FocusPreset.MINUTES_1).ok().id)
    }

    @Test
    fun anActiveRowWithAnImpossibleElapsedTimeIsUnreadableToo() = runBlocking<Unit> {
        sql(
            "INSERT INTO active_session (slot, sessionId, preset, status, accumulatedElapsedMillis, " +
                "lastResumeElapsedRealtimeMillis, lastResumeBootId, startedAtEpochMillis) " +
                "VALUES (1, 2, 1, 1, 999999999, 1000, 7, 5)",
        )
        val repository = repository()
        repository.retry().ok()
        assertEquals(2L, repository.state.value.interruptedSession?.sessionId)
        assertEquals(FocusPreset.MINUTES_1, repository.state.value.interruptedSession?.preset)
    }

    @Test
    fun aRepositoryWithOnlyReadableRowsReportsZeroUnreadable() = runBlocking<Unit> {
        sql(completedRow(1, preset = 1))
        val repository = repository()
        repository.retry().ok()
        assertEquals(0, repository.state.value.unreadableCompletedCount)
        assertEquals(1, repository.state.value.completedSessions.size)
    }
}
