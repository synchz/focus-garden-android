package org.synchz.focusgarden.core.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.runner.RunWith
import org.synchz.focusgarden.core.data.room.FocusDatabase
import org.synchz.focusgarden.core.domain.testing.FakeBootIdentity
import org.synchz.focusgarden.core.domain.testing.FakeClock
import org.synchz.focusgarden.core.domain.testing.FakeWallClock
import org.synchz.focusgarden.core.domain.testing.FakeZoneProvider
import org.synchz.focusgarden.core.domain.testing.FocusRepositoryContractTest
import org.synchz.focusgarden.core.domain.testing.RepositoryHarness

/**
 * Runs the shared repository contract against the Room implementation on a database file. A
 * restart closes the database and opens a new instance and a new repository on the same file, in
 * the same boot.
 */
@RunWith(AndroidJUnit4::class)
class RoomContractTest : FocusRepositoryContractTest() {

    override fun createHarness(): RepositoryHarness {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val fileName = "contract-test.db"
        context.deleteDatabase(fileName)
        val clock = FakeClock()
        val wall = FakeWallClock()
        val boot = FakeBootIdentity(id = 7L)
        val zone = FakeZoneProvider()
        val opened = mutableListOf<Pair<FocusDatabase, CoroutineScope>>()

        fun closeAll() {
            opened.forEach { (db, scope) -> scope.cancel(); db.close() }
            opened.clear()
        }

        suspend fun open(): RoomFocusRepository {
            val db = fileDatabase(context, fileName)
            val scope = newScope()
            opened += db to scope
            val repository = RoomFocusRepository(db, clock, wall, boot, zone, scope)
            repository.retry().ok() // waits for the first load
            return repository
        }

        return RepositoryHarness(
            repository = runBlocking { open() },
            clock = clock,
            wallClock = wall,
            bootIdentity = boot,
            zoneProvider = zone,
            restartSameBoot = {
                closeAll()
                open()
            },
            close = {
                closeAll()
                context.deleteDatabase(fileName)
            },
        )
    }
}
