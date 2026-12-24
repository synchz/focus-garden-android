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
import android.database.sqlite.SQLiteException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.synchz.focusgarden.core.data.room.ActiveSessionEntity
import org.synchz.focusgarden.core.data.room.CompletedSessionEntity
import org.synchz.focusgarden.core.data.room.FocusDatabase
import org.synchz.focusgarden.core.data.room.MIGRATION_1_2
import org.synchz.focusgarden.core.data.room.MIGRATION_2_3
import org.synchz.focusgarden.core.data.room.RepositoryMetaEntity
import org.synchz.focusgarden.core.domain.FocusPreset
import org.synchz.focusgarden.core.domain.FocusTag
import org.synchz.focusgarden.core.domain.InterruptedSession
import org.synchz.focusgarden.core.domain.SessionStatus

/**
 * Creates a version 1 or 2 database from the exported `1.json` or `2.json`, inserts rows of that
 * version, runs the migrations and validates the result against the exported schema of the target
 * version (2 or 3). Then opens the migrated file with the real database class, which migrates on to
 * the current version 3, and uses it.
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

    /**
     * A version 2 database with an active paused session, a completed row with every history
     * field, a legacy row without history fields (as migrated from version 1) and a row with an
     * unknown preset code.
     */
    private fun createVersion2WithRows() {
        helper.createDatabase(name, 2).apply {
            execSQL(
                "INSERT INTO active_session (slot, sessionId, preset, status, accumulatedElapsedMillis, " +
                    "lastResumeElapsedRealtimeMillis, lastResumeBootId, startedAtEpochMillis) " +
                    "VALUES (1, 12, 15, 2, 60000, 5000, 7, 1700000000000)",
            )
            execSQL(
                "INSERT INTO completed_session VALUES " +
                    "(10, 25, 1500000, 1500000, 1000, 1501000, '2026-12-20', 'Europe/Berlin')",
            )
            execSQL("INSERT INTO completed_session VALUES (4, 50, 3000000, 3000000, NULL, NULL, NULL, NULL)")
            execSQL("INSERT INTO completed_session VALUES (5, 0, 1000, 1000, NULL, NULL, NULL, NULL)")
            execSQL("INSERT INTO repository_meta VALUES (1, 12, 10, 3, 25)")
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

    // Version 2 to 3

    @Test
    fun exportedVersion2SchemaOpensWithVersion2Rows() {
        createVersion2WithRows()
        helper.runMigrationsAndValidate(name, 2, true).close()
    }

    @Test
    fun migration2To3KeepsEveryRowAndTagsItGeneral() {
        createVersion2WithRows()
        val db = helper.runMigrationsAndValidate(name, 3, true, MIGRATION_2_3)

        assertEquals(
            listOf(listOf<Long?>(1, 12, 15, 2, 60_000, 5_000, 7, 1_700_000_000_000, 1)),
            db.longs(
                "SELECT slot, sessionId, preset, status, accumulatedElapsedMillis, " +
                    "lastResumeElapsedRealtimeMillis, lastResumeBootId, startedAtEpochMillis, tag " +
                    "FROM active_session",
            ),
        )
        assertEquals(
            listOf(
                listOf<Long?>(4, 50, 3_000_000, 3_000_000, null, null, 1),
                listOf<Long?>(5, 0, 1_000, 1_000, null, null, 1),
                listOf<Long?>(10, 25, 1_500_000, 1_500_000, 1_000, 1_501_000, 1),
            ),
            db.longs(
                "SELECT sessionId, preset, plannedMillis, focusedMillis, startedAtEpochMillis, " +
                    "recordedAtEpochMillis, tag FROM completed_session ORDER BY sessionId",
            ),
        )
        db.query("SELECT recordedLocalDate, recordedZoneId FROM completed_session WHERE sessionId = 10").use {
            it.moveToFirst()
            assertEquals("2026-12-20", it.getString(0))
            assertEquals("Europe/Berlin", it.getString(1))
        }
        assertEquals(
            listOf(listOf<Long?>(1, 12, 10, 3, 25)),
            db.longs(
                "SELECT slot, lastIssuedSessionId, lastAcknowledgedCompletionId, " +
                    "interruptedSessionId, interruptedPreset FROM repository_meta",
            ),
        )
        db.close()
    }

    @Test
    fun migration2To3KeepsTheSlotTriggers() {
        createVersion2WithRows()
        val db = helper.runMigrationsAndValidate(name, 3, true, MIGRATION_2_3)
        try {
            assertEquals(
                listOf(listOf<Long?>(4)),
                db.longs("SELECT COUNT(*) FROM sqlite_master WHERE type = 'trigger'"),
            )
            assertThrows(SQLiteException::class.java) {
                db.execSQL(
                    "INSERT INTO active_session (slot, sessionId, preset, status, accumulatedElapsedMillis, " +
                        "lastResumeElapsedRealtimeMillis, lastResumeBootId, startedAtEpochMillis, tag) " +
                        "VALUES (2, 13, 25, 1, 0, 0, NULL, NULL, 3)",
                )
            }
            assertThrows(SQLiteException::class.java) {
                db.execSQL("UPDATE repository_meta SET slot = 2")
            }
        } finally {
            db.close()
        }
    }

    @Test
    fun theFullChainFrom1To3KeepsVersion1Rows() {
        createVersion1WithRows()
        val db = helper.runMigrationsAndValidate(name, 3, true, MIGRATION_1_2, MIGRATION_2_3)
        assertEquals(
            listOf(listOf<Long?>(9, 25, 2, 120_000, 1)),
            db.longs("SELECT sessionId, preset, status, accumulatedElapsedMillis, tag FROM active_session"),
        )
        assertEquals(
            listOf(
                listOf<Long?>(1, 25, 1_500_000, null, 1),
                listOf<Long?>(2, 1, 60_000, null, 1),
                listOf<Long?>(3, 0, 1_000, null, 1),
            ),
            db.longs(
                "SELECT sessionId, preset, focusedMillis, recordedAtEpochMillis, tag " +
                    "FROM completed_session ORDER BY sessionId",
            ),
        )
        assertEquals(
            listOf(listOf<Long?>(4)),
            db.longs("SELECT COUNT(*) FROM sqlite_master WHERE type = 'trigger'"),
        )
        db.close()
    }

    @Test
    fun theRepositoryReadsAVersion2DatabaseAsGeneralAndStoresNewTags() = runBlocking<Unit> {
        createVersion2WithRows()
        helper.runMigrationsAndValidate(name, 3, true, MIGRATION_2_3).close()
        val clock = org.synchz.focusgarden.core.domain.testing.FakeClock(start = 6_000L)
        val db = fileDatabase(context, name)
        val scope = newScope()
        try {
            val repository = RoomFocusRepository(
                db,
                clock,
                org.synchz.focusgarden.core.domain.testing.FakeWallClock(),
                org.synchz.focusgarden.core.domain.testing.FakeBootIdentity(7L),
                org.synchz.focusgarden.core.domain.testing.FakeZoneProvider(),
                scope,
            )
            repository.retry().ok()
            val state = repository.state.value
            // The unknown preset row is still unreadable: the tag change rescues nothing.
            assertEquals(1, state.unreadableCompletedCount)
            assertEquals(listOf(4L, 10L), state.completedSessions.map { it.id })
            assertEquals(listOf(FocusTag.GENERAL, FocusTag.GENERAL), state.completedSessions.map { it.tag })
            assertEquals(FocusTag.GENERAL, state.activeSession?.tag)
            assertEquals(3L, state.interruptedSession?.sessionId)

            // Finish the migrated session, then a new tagged one is stored with its tag.
            repository.cancelActiveSession(12L).ok()
            val tagged = repository.startSession(FocusPreset.MINUTES_1, FocusTag.CREATIVE).ok()
            assertEquals(13L, tagged.id)
            assertEquals(5, db.focusDao().activeSession()?.tag)
            clock.now += 60_000L
            assertEquals(FocusTag.CREATIVE, repository.completeIfExpired().ok()?.tag)
            assertEquals(5, db.focusDao().completedSessions().single { it.sessionId == 13L }.tag)
        } finally {
            scope.cancel()
            db.close()
        }
    }

    @Test
    fun aFreshVersion3DatabaseDefaultsTheTagAndHasTheTriggers() = runBlocking<Unit> {
        val db = fileDatabase(context, name)
        try {
            val sql = db.openHelper.writableDatabase
            assertEquals(
                listOf(listOf<Long?>(4)),
                sql.longs("SELECT COUNT(*) FROM sqlite_master WHERE type = 'trigger'"),
            )
            // A writer that leaves the column out gets the General code.
            sql.execSQL("INSERT INTO completed_session (sessionId, preset, plannedMillis, focusedMillis) VALUES (1, 25, 1500000, 1500000)")
            assertEquals(FocusTag.GENERAL, db.focusDao().completedSessions().single().toDomainOrNull()?.tag)
            assertEquals(3, sql.version)
        } finally {
            db.close()
        }
    }
}
