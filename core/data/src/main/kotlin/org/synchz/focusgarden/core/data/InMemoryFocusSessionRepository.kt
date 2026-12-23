package org.synchz.focusgarden.core.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.synchz.focusgarden.core.domain.ActiveSession
import org.synchz.focusgarden.core.domain.Clock
import org.synchz.focusgarden.core.domain.CompletedSession
import org.synchz.focusgarden.core.domain.FocusPreset
import org.synchz.focusgarden.core.domain.FocusRepositoryState
import org.synchz.focusgarden.core.domain.FocusRules
import org.synchz.focusgarden.core.domain.FocusTag
import org.synchz.focusgarden.core.domain.FocusSessionRepository
import org.synchz.focusgarden.core.domain.RepositoryResult
import org.synchz.focusgarden.core.domain.SessionMutationResult
import org.synchz.focusgarden.core.domain.WallClock
import org.synchz.focusgarden.core.domain.ZoneProvider

/**
 * Keeps the active session, the completion records and the acknowledgement mark in memory. Data is
 * lost when the process ends, so there is no restart to survive, no interruption and no storage
 * failure: it is [org.synchz.focusgarden.core.domain.RepositoryStatus.Ready] from the start and
 * every call succeeds. It is the fast reference implementation of the contract.
 *
 * Every operation runs under one lock, reads the clocks once inside it and publishes at most one new
 * [FocusRepositoryState], so concurrent or repeated events cannot start a second session or record
 * a second completion, and no collector sees a half-finished transition.
 */
class InMemoryFocusSessionRepository(
    private val clock: Clock,
    private val wallClock: WallClock,
    private val zoneProvider: ZoneProvider,
) : FocusSessionRepository {

    private val lock = Any()
    private var nextId = 1L
    private val snapshot = MutableStateFlow(FocusRepositoryState())

    override val state: StateFlow<FocusRepositoryState> = snapshot.asStateFlow()

    override suspend fun startSession(preset: FocusPreset, tag: FocusTag): RepositoryResult<ActiveSession> =
        synchronized(lock) {
            val now = clock.elapsedRealtimeMillis()
            val (reconciled, _) = reconcile(snapshot.value, now)
            reconciled.activeSession?.let {
                // Still running or paused: keep it. An expired one was cleared by reconcile above.
                return RepositoryResult.Success(it)
            }
            val started = FocusRules.start(nextId++, preset, now, wallClock.currentTimeMillis(), tag)
            snapshot.value = reconciled.copy(
                activeSession = started,
                lastAcknowledgedCompletionId = reconciled.latestCompletionId(),
            )
            RepositoryResult.Success(started)
        }

    override suspend fun pauseSession(expectedSessionId: Long): RepositoryResult<SessionMutationResult> =
        mutate(expectedSessionId) { session, now -> FocusRules.pause(session, now) }

    override suspend fun resumeSession(expectedSessionId: Long): RepositoryResult<SessionMutationResult> =
        mutate(expectedSessionId) { session, now -> FocusRules.resume(session, now) }

    override suspend fun cancelActiveSession(
        expectedSessionId: Long,
    ): RepositoryResult<SessionMutationResult> = synchronized(lock) {
        val now = clock.elapsedRealtimeMillis()
        val (reconciled, record) = reconcile(snapshot.value, now)
        // A session whose time is already up is complete, so cancelling it must not discard it.
        if (record != null) snapshot.value = reconciled
        if (record?.id == expectedSessionId) {
            return RepositoryResult.Success(SessionMutationResult.COMPLETED)
        }
        if (reconciled.activeSession?.id != expectedSessionId) {
            return RepositoryResult.Success(SessionMutationResult.STALE_SESSION)
        }
        snapshot.value = reconciled.copy(
            activeSession = null,
            lastAcknowledgedCompletionId = reconciled.latestCompletionId(),
        )
        RepositoryResult.Success(SessionMutationResult.APPLIED)
    }

    override suspend fun acknowledgeCompletion(sessionId: Long): RepositoryResult<Unit> {
        synchronized(lock) {
            val current = snapshot.value
            if (current.completedSessions.none { it.id == sessionId }) return RepositoryResult.Success(Unit)
            if (sessionId > current.lastAcknowledgedCompletionId) {
                snapshot.value = current.copy(lastAcknowledgedCompletionId = sessionId)
            }
        }
        return RepositoryResult.Success(Unit)
    }

    /** Nothing here ever interrupts a session, so there is never a notice to dismiss. */
    override suspend fun dismissInterruption(sessionId: Long): RepositoryResult<Unit> =
        RepositoryResult.Success(Unit)

    override suspend fun completeIfExpired(): RepositoryResult<CompletedSession?> =
        synchronized(lock) {
            val (reconciled, record) = reconcile(snapshot.value, clock.elapsedRealtimeMillis())
            if (record != null) snapshot.value = reconciled
            RepositoryResult.Success(record)
        }

    /** Memory is always loaded. */
    override suspend fun retry(): RepositoryResult<Unit> = RepositoryResult.Success(Unit)

    /**
     * Applies [transition] to the active session when it is [expectedSessionId]. Expiry is
     * reconciled first inside the same lock.
     */
    private fun mutate(
        expectedSessionId: Long,
        transition: (ActiveSession, Long) -> ActiveSession?,
    ): RepositoryResult<SessionMutationResult> = synchronized(lock) {
        val now = clock.elapsedRealtimeMillis()
        val (reconciled, record) = reconcile(snapshot.value, now)
        if (record != null) snapshot.value = reconciled
        if (record?.id == expectedSessionId) {
            return RepositoryResult.Success(SessionMutationResult.COMPLETED)
        }
        val session = reconciled.activeSession
        if (session == null || session.id != expectedSessionId) {
            return RepositoryResult.Success(SessionMutationResult.STALE_SESSION)
        }
        val next = transition(session, now)
            ?: return RepositoryResult.Success(SessionMutationResult.REJECTED)
        snapshot.value = reconciled.copy(activeSession = next)
        RepositoryResult.Success(SessionMutationResult.APPLIED)
    }

    /**
     * Pure step: the snapshot after completing an expired active session, and the record it made
     * (null when nothing expired). Clears the session and records it in one snapshot.
     */
    private fun reconcile(
        current: FocusRepositoryState,
        now: Long,
    ): Pair<FocusRepositoryState, CompletedSession?> {
        val session = current.activeSession ?: return current to null
        val record = FocusRules.complete(
            session, now, wallClock.currentTimeMillis(), zoneProvider.currentZone(),
        ) ?: return current to null
        val records = if (current.completedSessions.any { it.id == record.id }) {
            current.completedSessions
        } else {
            current.completedSessions + record
        }
        return current.copy(activeSession = null, completedSessions = records) to record
    }

    private fun FocusRepositoryState.latestCompletionId(): Long =
        maxOf(lastAcknowledgedCompletionId, completedSessions.lastOrNull()?.id ?: 0L)
}
