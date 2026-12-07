package org.synchz.focusgarden.core.data

import android.content.Context
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.synchz.focusgarden.core.data.room.ActiveSessionEntity
import org.synchz.focusgarden.core.data.room.CompletedSessionEntity
import org.synchz.focusgarden.core.data.room.FocusDatabase
import org.synchz.focusgarden.core.data.room.MIGRATION_1_2
import org.synchz.focusgarden.core.data.room.RepositoryMetaEntity
import org.synchz.focusgarden.core.domain.FocusPreset
import org.synchz.focusgarden.core.domain.InterruptedSession
import org.synchz.focusgarden.core.domain.SessionStatus

/**
 * Creates a version 1 database from the exported `1.json`, inserts version 1 rows, runs
 * Migration(1, 2) and validates the result against the version 2 schema that the build exports.
 * Then opens the migrated file with the real database class and uses it.
 */
@RunWith(AndroidJUnit4::class)
class MigrationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val name = "migration-test.db"

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        FocusDatabase::class.java,
    )

    @Before
    fun clean() {
        context.deleteDatabase(name)
    }

    @After
    fun cleanUp() {
        context.deleteDatabase(name)
    }

    private fun createVersion1WithRows() {
        helper.createDatabase(name, 1).apply {
            execSQL(
                "INSERT INTO active_session (slot, sessionId, preset, status, " +
                    "accumulatedElapsedMillis, lastResumeElapsedRealtimeMillis, " +
                    "lastResumeWallClockMillis, lastResumeBootId) " +
                    "VALUES (1, 9, 'MINUTES_25', 'PAUSED', 120000, 5000, 1700000000000, 7)",
            )
            execSQL("INSERT INTO completed_session VALUES (1, 'MINUTES_25', 1500000)")
            execSQL("INSERT INTO completed_session VALUES (2, 'MINUTES_1', 60000)")
            execSQL("INSERT INTO completed_session VALUES (3, 'MINUTES_UNKNOWN', 1000)")
            execSQL("INSERT INTO repository_meta VALUES (1, 9, 2)")
            close()
        }
    }

    private fun SupportSQLiteDatabase.longs(sql: String): List<List<Long?>> = query(sql).use {
        val rows = mutableListOf<List<Long?>>()
        while (it.moveToNext()) {
            rows += (0 until it.columnCount).map { c -> if (it.isNull(c)) null else it.getLong(c) }
        }
        rows
    }

    @Test
    fun exportedVersion1SchemaOpensWithVersion1Rows() {
        createVersion1WithRows()
        helper.runMigrationsAndValidate(name, 1, true).close()
    }

    @Test
    fun migrationMapsRowsToCodesAndAddsTheHistoryColumns() {
        createVersion1WithRows()
        val db = helper.runMigrationsAndValidate(name, 2, true, MIGRATION_1_2)

        // active: preset and status as codes, started-at null, wall clock column gone.
        assertEquals(
            listOf(listOf<Long?>(1, 9, 25, 2, 120_000, 5_000, 7, null)),
            db.longs(
                "SELECT slot, sessionId, preset, status, accumulatedElapsedMillis, " +
                    "lastResumeElapsedRealtimeMillis, lastResumeBootId, startedAtEpochMillis " +
                    "FROM active_session",
            ),
        )
        // completed: codes, planned = focused, history columns null. An unknown name becomes 0.
        assertEquals(
            listOf(
                listOf<Long?>(1, 25, 1_500_000, 1_500_000, null, null),
                listOf<Long?>(2, 1, 60_000, 60_000, null, null),
                listOf<Long?>(3, 0, 1_000, 1_000, null, null),
            ),
            db.longs(
                "SELECT sessionId, preset, plannedMillis, focusedMillis, startedAtEpochMillis, " +
                    "recordedAtEpochMillis FROM completed_session ORDER BY sessionId",
            ),
        )
        assertEquals(
            listOf(listOf<Long?>(2, 0)),
            db.longs(
                "SELECT COUNT(*), COUNT(recordedLocalDate) + COUNT(recordedZoneId) " +
                    "FROM completed_session WHERE preset <> 0",
            ),
        )
        // meta: counters kept, no interruption.
        assertEquals(
            listOf(listOf<Long?>(1, 9, 2, null, null)),
            db.longs(
                "SELECT slot, lastIssuedSessionId, lastAcknowledgedCompletionId, " +
                    "interruptedSessionId, interruptedPreset FROM repository_meta",
            ),
        )
        // The slot triggers exist after the migration.
        assertEquals(
            listOf(listOf<Long?>(4)),
            db.longs("SELECT COUNT(*) FROM sqlite_master WHERE type = 'trigger'"),
        )
        db.close()
    }

    @Test
    fun theMigratedFileOpensWithTheDatabaseClassAndNewRowsWithEveryFieldWork() = runBlocking<Unit> {
        createVersion1WithRows()
        helper.runMigrationsAndValidate(name, 2, true, MIGRATION_1_2).close()

        val db = fileDatabase(context, name)
        try {
            val dao = db.focusDao()

            // Migrated rows read back. The null history fields mean "recorded before they existed".
            val migrated = dao.completedSessions().map { it.sessionId to it.toDomainOrNull() }
            assertEquals(listOf(1L, 2L, 3L), migrated.map { it.first })
            val first = migrated[0].second!!
            assertEquals(FocusPreset.MINUTES_25, first.preset)
            assertEquals(1_500_000L, first.plannedMillis)
            assertNull(first.startedAtEpochMillis)
            assertNull(first.recordedAtEpochMillis)
            assertNull(first.recordedLocalDate)
            assertNull(first.recordedZoneId)
            assertNull(migrated[2].second) // the unknown preset stays in the table, unreadable

            val active = dao.activeSession()!!.toDomainOrNull()!!
            assertEquals(SessionStatus.PAUSED, active.status)
            assertEquals(FocusPreset.MINUTES_25, active.preset)
            assertNull(active.startedAtEpochMillis)

            // New rows with all fields work.
            dao.putActiveSession(ActiveSessionEntity.from(active.copy(startedAtEpochMillis = 42L), 8L))
            assertEquals(42L, dao.activeSession()?.startedAtEpochMillis)
            val full = CompletedSessionEntity(
                sessionId = 10,
                preset = 50,
                plannedMillis = 3_000_000,
                focusedMillis = 3_000_000,
                startedAtEpochMillis = 1_000L,
                recordedAtEpochMillis = 2_000L,
                recordedLocalDate = "2026-03-11",
                recordedZoneId = "Europe/Berlin",
            )
            dao.insertCompleted(full)
            assertEquals(full, dao.completedSessions().last())
            assertEquals("2026-03-11", dao.completedSessions().last().toDomainOrNull()?.recordedLocalDate.toString())
            val notice = InterruptedSession(9, FocusPreset.MINUTES_25)
            dao.putMeta(RepositoryMetaEntity.of(10, 2, notice))
            assertEquals(notice, dao.meta()?.interruption())
        } finally {
            db.close()
        }
    }

    @Test
    fun theRepositoryOpensAMigratedDatabaseAndCountsTheUnreadableRow() = runBlocking<Unit> {
        createVersion1WithRows()
        helper.runMigrationsAndValidate(name, 2, true, MIGRATION_1_2).close()
        val db = fileDatabase(context, name)
        val scope = newScope()
        try {
            val repository = RoomFocusRepository(
                db,
                org.synchz.focusgarden.core.domain.testing.FakeClock(start = 6_000L),
                org.synchz.focusgarden.core.domain.testing.FakeWallClock(),
                org.synchz.focusgarden.core.domain.testing.FakeBootIdentity(7L),
                org.synchz.focusgarden.core.domain.testing.FakeZoneProvider(),
                scope,
            )
            repository.retry().ok()
            val state = repository.state.value
            assertEquals(listOf(1L, 2L), state.completedSessions.map { it.id })
            assertEquals(1, state.unreadableCompletedCount)
            // The paused v1 session is restored in the same boot.
            assertEquals(9L, state.activeSession?.id)
            assertEquals(SessionStatus.PAUSED, state.activeSession?.status)
        } finally {
            scope.cancel()
            db.close()
        }
    }
}
