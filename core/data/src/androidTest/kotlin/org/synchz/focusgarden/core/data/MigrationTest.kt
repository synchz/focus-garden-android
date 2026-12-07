package org.synchz.focusgarden.core.data

import androidx.room.testing.MigrationTestHelper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.synchz.focusgarden.core.data.room.FocusDatabase

/**
 * There is no migration yet. This opens the exported version 1 schema (`core/data/schemas`) to show
 * the export is valid and still matches the entities. Add `runMigrationsAndValidate` cases here
 * when version 2 arrives.
 */
@RunWith(AndroidJUnit4::class)
class MigrationTest {
    private val name = "migration-test.db"

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        FocusDatabase::class.java,
    )

    @Test
    fun exportedVersion1SchemaOpensAndMatchesTheEntities() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        context.deleteDatabase(name)
        helper.createDatabase(name, 1).apply {
            execSQL("INSERT INTO completed_session (sessionId, preset, focusedMillis) VALUES (4, 'MINUTES_25', 1500000)")
            close()
        }
        // Validates the file against the current entities, with no migration.
        helper.runMigrationsAndValidate(name, 1, true).close()

        val db = fileDatabase(context, name)
        try {
            assertEquals(listOf(4L), db.focusDao().completedSessions().map { it.sessionId })
        } finally {
            db.close()
            context.deleteDatabase(name)
        }
    }
}
