package org.synchz.focusgarden.core.data

import androidx.room.withTransaction
import java.time.ZoneId
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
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
import org.synchz.focusgarden.core.data.room.StoredCodes
import org.synchz.focusgarden.core.domain.ActiveSession
import org.synchz.focusgarden.core.domain.BootIdentity
import org.synchz.focusgarden.core.domain.Clock
import org.synchz.focusgarden.core.domain.CompletedSession
import org.synchz.focusgarden.core.domain.FocusPreset
import org.synchz.focusgarden.core.domain.FocusRepositoryState
import org.synchz.focusgarden.core.domain.FocusRules
import org.synchz.focusgarden.core.domain.FocusTag
import org.synchz.focusgarden.core.domain.FocusSessionRepository
import org.synchz.focusgarden.core.domain.InterruptedSession
import org.synchz.focusgarden.core.domain.RepositoryError
import org.synchz.focusgarden.core.domain.RepositoryResult
import org.synchz.focusgarden.core.domain.RepositoryStatus
import org.synchz.focusgarden.core.domain.RestoreResult
import org.synchz.focusgarden.core.domain.RestoreTiming
import org.synchz.focusgarden.core.domain.SessionMutationResult
import org.synchz.focusgarden.core.domain.WallClock
import org.synchz.focusgarden.core.domain.ZoneProvider

/**
 * [FocusSessionRepository] stored in a Room database, so completed sessions and a running or paused
 * session survive the end of the process. Other modules get one only through
 * [FocusRepositoryFactory].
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
 * Failures: a storage exception is caught and returned as [RepositoryResult.Failed]. A
 * [CancellationException] is never caught. After a failed change the published snapshot is the last
 * committed one. Until the first load succeeds, [state] has status [RepositoryStatus.Loading], and
 * after a failed load [RepositoryStatus.Failed] with no data, never an empty Ready snapshot.
 * Every operation tries the load again if it has not succeeded yet, and [retry] does only that.
 *
 * Restart: the first load applies [RestoreTiming]. A session is continued only when the same boot
 * is confirmed. Otherwise it is cleared without a completion row, and an interruption notice is
 * stored in the meta row in the same transaction. Rows this version cannot read are never deleted:
 * an unreadable completed row is counted in [FocusRepositoryState.unreadableCompletedCount], and an
 * unreadable active row becomes an interruption notice.
 *
 * This class assumes it is the only writer of the database file.
 */
internal class RoomFocusRepository(
    private val database: FocusDatabase,
    private val clock: Clock,
    private val wallClock: WallClock,
    private val bootIdentity: BootIdentity,
    private val zoneProvider: ZoneProvider,
    scope: CoroutineScope,
    private val dao: FocusDao = database.focusDao(),
) : FocusSessionRepository {

    private val mutex = Mutex()
    private val snapshot = MutableStateFlow(FocusRepositoryState(status = RepositoryStatus.Loading))
    private var loaded = false
    private var lastIssuedSessionId = 0L

    override val state: StateFlow<FocusRepositoryState> = snapshot.asStateFlow()

    init {
        // Warm up. A failure is published as RepositoryStatus.Failed, and the screen offers Retry.
        scope.launch { locked { } }
    }

    override suspend fun startSession(
        preset: FocusPreset,
        tag: FocusTag,
    ): RepositoryResult<ActiveSession> = locked {
        transact {
            val now = reading.now
            reconcile()
            draft.activeSession?.let { return@transact it }
            val id = lastIssuedSessionId + 1
            val started = FocusRules.start(id, preset, now, startedAtEpochMillis = reading.wall, tag = tag)
            lastIssuedSessionId = id
            writeActive(started)
            draft = draft.copy(
                activeSession = started,
                lastAcknowledgedCompletionId = draft.latestCompletionId(),
                // Starting a new session also puts away the notice about an earlier interruption.
                interruptedSession = null,
            )
            writeMeta()
            started
        }
    }

    override suspend fun pauseSession(expectedSessionId: Long): RepositoryResult<SessionMutationResult> =
        mutate(expectedSessionId) { session, now -> FocusRules.pause(session, now) }

    override suspend fun resumeSession(expectedSessionId: Long): RepositoryResult<SessionMutationResult> =
        mutate(expectedSessionId) { session, now -> FocusRules.resume(session, now) }

    override suspend fun cancelActiveSession(
        expectedSessionId: Long,
    ): RepositoryResult<SessionMutationResult> = locked {
        transact {
            val record = reconcile()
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

    override suspend fun acknowledgeCompletion(sessionId: Long): RepositoryResult<Unit> = locked {
        val current = snapshot.value
        if (current.completedSessions.none { it.id == sessionId }) return@locked
        if (sessionId <= current.lastAcknowledgedCompletionId) return@locked
        transact {
            draft = draft.copy(lastAcknowledgedCompletionId = sessionId)
            writeMeta()
        }
    }

    override suspend fun dismissInterruption(sessionId: Long): RepositoryResult<Unit> = locked {
        if (snapshot.value.interruptedSession?.sessionId != sessionId) return@locked
        transact {
            draft = draft.copy(interruptedSession = null)
            writeMeta()
        }
    }

    override suspend fun completeIfExpired(): RepositoryResult<CompletedSession?> = locked {
        // Called every second by the screen: no transaction unless something has expired.
        val session = snapshot.value.activeSession ?: return@locked null
        if (!FocusRules.isExpired(session, clock.elapsedRealtimeMillis())) return@locked null
        transact { reconcile() }
    }

    override suspend fun retry(): RepositoryResult<Unit> = locked { }

    /** Applies [transition] to the active session when it is [expectedSessionId]. */
    private suspend fun mutate(
        expectedSessionId: Long,
        transition: (ActiveSession, Long) -> ActiveSession?,
    ): RepositoryResult<SessionMutationResult> = locked {
        transact {
            val now = reading.now
            val record = reconcile()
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

    /**
     * Runs [body] alone, after the first load, and shielded from cancellation of the caller.
     * Storage exceptions become [RepositoryResult.Failed]. A [CancellationException] is rethrown.
     */
    private suspend fun <T> locked(body: suspend () -> T): RepositoryResult<T> = mutex.withLock {
        // Waiting for the lock can be cancelled. Once the operation has the lock it always finishes.
        withContext(NonCancellable) {
            try {
                ensureLoaded()
                RepositoryResult.Success(body())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val error = RepositoryError(message = e.message ?: e.javaClass.simpleName)
                if (!loaded) {
                    // The first load failed. Say so: an empty Ready state would look like no history.
                    snapshot.value = FocusRepositoryState(status = RepositoryStatus.Failed(error))
                }
                RepositoryResult.Failed(error)
            }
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
    private class Reading(val now: Long, val wall: Long, val boot: Long?, val zone: ZoneId)

    private fun readClocks() = Reading(
        now = clock.elapsedRealtimeMillis(),
        wall = wallClock.currentTimeMillis(),
        boot = bootIdentity.currentBootId(),
        zone = zoneProvider.currentZone(),
    )

    private suspend fun ensureLoaded() {
        if (loaded) return
        val reading = readClocks()
        var highestId = 0L
        val loadedState = database.withTransaction {
            val meta = dao.meta() ?: RepositoryMetaEntity.of()
            val entities = dao.completedSessions()
            val completed = entities.mapNotNull { it.toDomainOrNull() }
            var interruption = meta.interruption()
            var active: ActiveSession? = null
            val row = dao.activeSession()
            if (row != null) {
                val readable = row.toDomainOrNull()
                if (readable == null) {
                    // Keep the fact that a session existed. The row itself is cleared so the
                    // screen is not stuck, and the notice replaces the silent delete.
                    dao.clearActiveSession()
                    interruption = InterruptedSession(
                        sessionId = row.sessionId,
                        preset = StoredCodes.presetOrNull(row.preset),
                    )
                } else {
                    when (val result = RestoreTiming.restore(readable, row.anchor(), reading.now, reading.boot)) {
                        is RestoreResult.Interrupted -> {
                            dao.clearActiveSession()
                            interruption = InterruptedSession(readable.id, readable.preset)
                        }
                        is RestoreResult.Restored -> {
                            active = result.session
                            if (result.session != readable) {
                                // Write the new anchor back so the next restore starts from it.
                                dao.putActiveSession(ActiveSessionEntity.from(result.session, reading.boot))
                            }
                        }
                    }
                }
            }
            highestId = maxOf(
                meta.lastIssuedSessionId,
                row?.sessionId ?: 0L,
                entities.maxOfOrNull { it.sessionId } ?: 0L,
            )
            if (highestId != meta.lastIssuedSessionId || interruption != meta.interruption()) {
                dao.putMeta(
                    RepositoryMetaEntity.of(
                        lastIssuedSessionId = highestId,
                        lastAcknowledgedCompletionId = meta.lastAcknowledgedCompletionId,
                        interruption = interruption,
                    ),
                )
            }
            FocusRepositoryState(
                activeSession = active,
                completedSessions = completed,
                lastAcknowledgedCompletionId = meta.lastAcknowledgedCompletionId,
                status = RepositoryStatus.Ready,
                interruptedSession = interruption,
                unreadableCompletedCount = entities.size - completed.size,
            )
        }
        lastIssuedSessionId = highestId
        snapshot.value = loadedState
        loaded = true
    }

    /** The state being built inside one transaction, and the writes that go with it. */
    private inner class Work(var draft: FocusRepositoryState, val reading: Reading) {

        /**
         * Completes the active session if its time is up: clears the active row and inserts the
         * record, stamped with the wall clock and zone read for this operation. The insert comes
         * second, so a failure there rolls the clear back. Returns the record, or null when
         * nothing expired.
         */
        suspend fun reconcile(): CompletedSession? {
            val session = draft.activeSession ?: return null
            val record = FocusRules.complete(session, reading.now, reading.wall, reading.zone)
                ?: return null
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
            dao.putActiveSession(ActiveSessionEntity.from(session, bootId = reading.boot))
        }

        suspend fun writeMeta() {
            dao.putMeta(
                RepositoryMetaEntity.of(
                    lastIssuedSessionId = lastIssuedSessionId,
                    lastAcknowledgedCompletionId = draft.lastAcknowledgedCompletionId,
                    interruption = draft.interruptedSession,
                ),
            )
        }
    }

    private fun FocusRepositoryState.latestCompletionId(): Long =
        maxOf(lastAcknowledgedCompletionId, completedSessions.lastOrNull()?.id ?: 0L)
}
