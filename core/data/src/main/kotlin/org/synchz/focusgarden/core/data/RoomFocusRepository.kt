package org.synchz.focusgarden.core.data

import android.content.Context
import androidx.room.withTransaction
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.synchz.focusgarden.core.data.room.ActiveSessionEntity
import org.synchz.focusgarden.core.data.room.CompletedSessionEntity
import org.synchz.focusgarden.core.data.room.FocusDao
import org.synchz.focusgarden.core.data.room.FocusDatabase
import org.synchz.focusgarden.core.data.room.RepositoryMetaEntity
import org.synchz.focusgarden.core.domain.ActiveSession
import org.synchz.focusgarden.core.domain.BootIdentity
import org.synchz.focusgarden.core.domain.Clock
import org.synchz.focusgarden.core.domain.CompletedSession
import org.synchz.focusgarden.core.domain.FocusPreset
import org.synchz.focusgarden.core.domain.FocusRepositoryState
import org.synchz.focusgarden.core.domain.FocusRules
import org.synchz.focusgarden.core.domain.FocusSessionRepository
import org.synchz.focusgarden.core.domain.RestoreTiming
import org.synchz.focusgarden.core.domain.SessionMutationResult
import org.synchz.focusgarden.core.domain.SessionStatus
import org.synchz.focusgarden.core.domain.WallClock

/**
 * [FocusSessionRepository] stored in a Room database, so completed sessions and a running or paused
 * session survive the end of the process.
 *
 * Atomicity:
 * - Every operation holds one [Mutex] and reads each clock once, before its transaction opens.
 * - Every change runs in one database transaction. If any write throws, the transaction rolls back
 *   and the published snapshot stays as it was.
 * - The snapshot is published once, after the transaction commits, so a collector never sees a
 *   session cleared without its completion record. [state] is a plain state flow, not a Room query
 *   flow, which could report one table before the other.
 * - Once an operation has the lock it runs in [NonCancellable]: a caller that is cancelled between
 *   commit and publish cannot leave the snapshot behind the database. A caller cancelled while it
 *   waits for the lock does nothing.
 * - The completion table is keyed by session id and inserted with IGNORE, so a session has at most
 *   one record even if the same completion were attempted twice.
 *
 * The snapshot is loaded from the database on first use. Until that load finishes (a few
 * milliseconds after the process starts) [state] holds an empty snapshot, but every operation waits
 * for the load first, so no operation acts on the empty one. This class assumes it is the only
 * writer of the database file.
 *
 * After a process restart a running session is brought up to date with [RestoreTiming]. A session
 * that ran out while the process was dead is not completed by the load itself: it is completed by
 * the next [completeIfExpired] or other operation, exactly once.
 */
class RoomFocusRepository internal constructor(
    private val database: FocusDatabase,
    private val clock: Clock,
    private val wallClock: WallClock,
    private val bootIdentity: BootIdentity,
    scope: CoroutineScope,
    private val dao: FocusDao = database.focusDao(),
) : FocusSessionRepository {

    private val mutex = Mutex()
    private val snapshot = MutableStateFlow(FocusRepositoryState())
    private var loaded = false
    private var lastIssuedSessionId = 0L

    override val state: StateFlow<FocusRepositoryState> = snapshot.asStateFlow()

    init {
        // Warm up. A failure here is not lost: the next operation tries the load again and throws.
        scope.launch {
            try {
                locked { }
            } catch (e: Exception) {
                // Not lost: the next operation tries the load again and throws.
            }
        }
    }

    override suspend fun startSession(preset: FocusPreset): ActiveSession = locked {
        transact {
            val now = reading.now
            reconcile(now)
            draft.activeSession?.let { return@transact it }
            val id = lastIssuedSessionId + 1
            val started = FocusRules.start(id, preset, now)
            lastIssuedSessionId = id
            writeActive(started)
            draft = draft.copy(
                activeSession = started,
                lastAcknowledgedCompletionId = draft.latestCompletionId(),
            )
            writeMeta()
            started
        }
    }

    override suspend fun pauseSession(expectedSessionId: Long): SessionMutationResult =
        mutate(expectedSessionId) { session, now -> FocusRules.pause(session, now) }

    override suspend fun resumeSession(expectedSessionId: Long): SessionMutationResult =
        mutate(expectedSessionId) { session, now -> FocusRules.resume(session, now) }

    override suspend fun cancelActiveSession(expectedSessionId: Long): SessionMutationResult =
        locked {
            transact {
                val record = reconcile(reading.now)
                // A session whose time is already up is complete, so cancelling must not discard it.
                if (record?.id == expectedSessionId) return@transact SessionMutationResult.COMPLETED
                if (draft.activeSession?.id != expectedSessionId) {
                    return@transact SessionMutationResult.STALE_SESSION
                }
                dao.clearActiveSession()
                draft = draft.copy(
                    activeSession = null,
                    lastAcknowledgedCompletionId = draft.latestCompletionId(),
                )
                writeMeta()
                SessionMutationResult.APPLIED
            }
        }

    override suspend fun acknowledgeCompletion(sessionId: Long) {
        locked {
            val current = snapshot.value
            if (current.completedSessions.none { it.id == sessionId }) return@locked
            if (sessionId <= current.lastAcknowledgedCompletionId) return@locked
            transact {
                draft = draft.copy(lastAcknowledgedCompletionId = sessionId)
                writeMeta()
            }
        }
    }

    override suspend fun completeIfExpired(): CompletedSession? = locked {
        // Called every second by the screen: no transaction unless something has expired.
        val session = snapshot.value.activeSession ?: return@locked null
        if (!FocusRules.isExpired(session, clock.elapsedRealtimeMillis())) return@locked null
        transact { reconcile(reading.now) }
    }

    /** Applies [transition] to the active session when it is [expectedSessionId]. */
    private suspend fun mutate(
        expectedSessionId: Long,
        transition: (ActiveSession, Long) -> ActiveSession?,
    ): SessionMutationResult = locked {
        transact {
            val now = reading.now
            val record = reconcile(now)
            if (record?.id == expectedSessionId) return@transact SessionMutationResult.COMPLETED
            val session = draft.activeSession
            if (session == null || session.id != expectedSessionId) {
                return@transact SessionMutationResult.STALE_SESSION
            }
            val next = transition(session, now) ?: return@transact SessionMutationResult.REJECTED
            writeActive(next)
            draft = draft.copy(activeSession = next)
            SessionMutationResult.APPLIED
        }
    }

    /** Runs [body] alone, after the first load, and shielded from cancellation of the caller. */
    private suspend fun <T> locked(body: suspend () -> T): T = mutex.withLock {
        // Waiting for the lock can be cancelled. Once the operation has the lock it always finishes.
        withContext(NonCancellable) {
            ensureLoaded()
            body()
        }
    }

    /**
     * Runs [body] in one database transaction and publishes the snapshot it built after the commit.
     * Call only while holding the lock. If [body] or the commit throws, nothing is published.
     */
    private suspend fun <T> transact(body: suspend Work.() -> T): T {
        val work = Work(snapshot.value, readClocks())
        val issuedBefore = lastIssuedSessionId
        val result = try {
            database.withTransaction { work.body() }
        } catch (e: Throwable) {
            // The transaction rolled back, so the id counter must not stay ahead of the database.
            lastIssuedSessionId = issuedBefore
            throw e
        }
        snapshot.value = work.draft
        return result
    }

    /** One reading of every clock, taken before a transaction opens so no lookup runs inside it. */
    private class Reading(val now: Long, val wall: Long, val boot: Long?)

    private fun readClocks() = Reading(
        now = clock.elapsedRealtimeMillis(),
        wall = wallClock.currentTimeMillis(),
        boot = bootIdentity.currentBootId(),
    )

    private suspend fun ensureLoaded() {
        if (loaded) return
        val reading = readClocks()
        val loadedState = database.withTransaction {
            val meta = dao.meta() ?: RepositoryMetaEntity()
            // A row with a value this version does not know (for example after a downgrade) is
            // skipped, and an unreadable active row is dropped, so the app can still start.
            val completed = dao.completedSessions().mapNotNull { runCatching { it.toDomain() }.getOrNull() }
            var row = dao.activeSession()
            var active = row?.let { runCatching { it.toDomain() }.getOrNull() }
            if (row != null && active == null) {
                dao.clearActiveSession()
                row = null
            }
            if (row != null && active != null && active.status == SessionStatus.RUNNING) {
                active = RestoreTiming.restore(
                    active, row.anchor(), reading.now, reading.wall, reading.boot,
                )
                // Write the new anchors back so the next restore starts from this one.
                dao.putActiveSession(ActiveSessionEntity.from(active, reading.wall, reading.boot))
            }
            val highest = maxOf(
                meta.lastIssuedSessionId,
                active?.id ?: 0L,
                completed.lastOrNull()?.id ?: 0L,
            )
            if (highest != meta.lastIssuedSessionId) {
                dao.putMeta(meta.copy(lastIssuedSessionId = highest))
            }
            lastIssuedSessionId = highest
            FocusRepositoryState(
                activeSession = active,
                completedSessions = completed,
                lastAcknowledgedCompletionId = meta.lastAcknowledgedCompletionId,
            )
        }
        snapshot.value = loadedState
        loaded = true
    }

    /** The state being built inside one transaction, and the writes that go with it. */
    private inner class Work(var draft: FocusRepositoryState, val reading: Reading) {

        /**
         * Completes the active session if its time is up: clears the active row and inserts the
         * record. The insert comes second, so a failure there rolls the clear back. Returns the
         * record, or null when nothing expired.
         */
        suspend fun reconcile(now: Long): CompletedSession? {
            val session = draft.activeSession ?: return null
            val record = FocusRules.complete(session, now) ?: return null
            dao.clearActiveSession()
            dao.insertCompleted(CompletedSessionEntity.from(record))
            val records = if (draft.completedSessions.any { it.id == record.id }) {
                draft.completedSessions
            } else {
                draft.completedSessions + record
            }
            draft = draft.copy(activeSession = null, completedSessions = records)
            return record
        }

        suspend fun writeActive(session: ActiveSession) {
            dao.putActiveSession(
                ActiveSessionEntity.from(
                    session,
                    wallClockMillis = reading.wall,
                    bootId = reading.boot,
                ),
            )
        }

        suspend fun writeMeta() {
            dao.putMeta(
                RepositoryMetaEntity(
                    lastIssuedSessionId = lastIssuedSessionId,
                    lastAcknowledgedCompletionId = draft.lastAcknowledgedCompletionId,
                ),
            )
        }
    }

    private fun FocusRepositoryState.latestCompletionId(): Long =
        maxOf(lastAcknowledgedCompletionId, completedSessions.lastOrNull()?.id ?: 0L)

    companion object {
        /**
         * Opens (creating if needed) the database file `focus-garden.db` and returns a repository
         * on it. The only way for other modules to get one, so Room types stay inside this module.
         *
         * @param ioDispatcher Dispatcher for the repository's own start-up load.
         */
        fun create(
            context: Context,
            clock: Clock,
            wallClock: WallClock,
            bootIdentity: BootIdentity,
            ioDispatcher: CoroutineDispatcher,
        ): RoomFocusRepository = RoomFocusRepository(
            database = FocusDatabase.open(context),
            clock = clock,
            wallClock = wallClock,
            bootIdentity = bootIdentity,
            scope = CoroutineScope(SupervisorJob() + ioDispatcher),
        )
    }
}
