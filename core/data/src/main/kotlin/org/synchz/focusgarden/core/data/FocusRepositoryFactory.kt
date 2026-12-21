package org.synchz.focusgarden.core.data

import android.content.Context
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import org.synchz.focusgarden.core.data.room.FocusDatabase
import org.synchz.focusgarden.core.domain.BootIdentity
import org.synchz.focusgarden.core.domain.Clock
import org.synchz.focusgarden.core.domain.FocusSessionRepository
import org.synchz.focusgarden.core.domain.WallClock
import org.synchz.focusgarden.core.domain.ZoneProvider

/**
 * The only way for other modules to get the database-backed repository. It builds the Room database
 * and returns the domain contract, so Room types stay inside this module.
 */
object FocusRepositoryFactory {

    /**
     * Opens (creating if needed) the database file `focus-garden.db` and returns a repository on
     * it. Call once per process: two repositories on one file would not see each other's changes.
     *
     * @param ioDispatcher Dispatcher for the repository's own start-up load.
     */
    fun create(
        context: Context,
        clock: Clock,
        wallClock: WallClock,
        bootIdentity: BootIdentity,
        zoneProvider: ZoneProvider,
        ioDispatcher: CoroutineDispatcher,
    ): FocusSessionRepository = RoomFocusRepository(
        database = FocusDatabase.open(context),
        clock = clock,
        wallClock = wallClock,
        bootIdentity = bootIdentity,
        zoneProvider = zoneProvider,
        scope = CoroutineScope(SupervisorJob() + ioDispatcher),
    )

    /**
     * A repository on a fresh in-memory Room database, for instrumented tests in other modules.
     * It runs the same Room code, schema and migrations as [create], but the data is gone when the
     * process ends and it never touches the app's database file, so a test can seed it with its
     * own clocks without disturbing the installed app's data. Not used by the app itself.
     */
    fun createInMemory(
        context: Context,
        clock: Clock,
        wallClock: WallClock,
        bootIdentity: BootIdentity,
        zoneProvider: ZoneProvider,
        ioDispatcher: CoroutineDispatcher,
    ): FocusSessionRepository = RoomFocusRepository(
        database = FocusDatabase.inMemory(context),
        clock = clock,
        wallClock = wallClock,
        bootIdentity = bootIdentity,
        zoneProvider = zoneProvider,
        scope = CoroutineScope(SupervisorJob() + ioDispatcher),
    )
}
