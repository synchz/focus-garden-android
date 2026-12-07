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
import org.synchz.focusgarden.core.domain.FocusSessionRepository
import org.synchz.focusgarden.core.domain.SessionMutationResult

/**
 * Keeps the active session, the completion records and the acknowledgement mark in memory. Data is
 * lost when the process ends. A database-backed implementation replaces this class in a later
 * change.
 *
 * Every operation runs under one lock, reads the clock once inside it and publishes at most one new
 * [FocusRepositoryState], so concurrent or repeated events cannot start a second session or record
 * a second completion, and no collector sees a half-finished transition.
 */
class InMemoryFocusSessionRepository(
    private val clock: Clock,
) : FocusSessionRepository {

    private val lock = Any()
    private var nextId = 1L
    private val snapshot = MutableStateFlow(FocusRepositoryState())

    override val state: StateFlow<FocusRepositoryState> = snapshot.asStateFlow()

    override suspend fun startSession(preset: FocusPreset): ActiveSession = synchronized(lock) {
        val now = clock.elapsedRealtimeMillis()
        val (reconciled, _) = reconcile(snapshot.value, now)
        reconciled.activeSession?.let {
            // Still running or paused: keep it. An expired one was cleared by reconcile above.
            return it
        }
        val started = FocusRules.start(nextId++, preset, now)
        snapshot.value = reconciled.copy(
            activeSession = started,
            lastAcknowledgedCompletionId = reconciled.latestCompletionId(),
        )
        started
    }

    override suspend fun pauseSession(expectedSessionId: Long): SessionMutationResult =
        mutate(expectedSessionId) { session, now -> FocusRules.pause(session, now) }

    override suspend fun resumeSession(expectedSessionId: Long): SessionMutationResult =
        mutate(expectedSessionId) { session, now -> FocusRules.resume(session, now) }

    override suspend fun cancelActiveSession(expectedSessionId: Long): SessionMutationResult =
        synchronized(lock) {
            val now = clock.elapsedRealtimeMillis()
            val (reconciled, record) = reconcile(snapshot.value, now)
            // A session whose time is already up is complete, so cancelling it must not discard it.
            if (record != null) snapshot.value = reconciled
            if (record?.id == expectedSessionId) return SessionMutationResult.COMPLETED
            if (reconciled.activeSession?.id != expectedSessionId) {
                return SessionMutationResult.STALE_SESSION
            }
            snapshot.value = reconciled.copy(
                activeSession = null,
                lastAcknowledgedCompletionId = reconciled.latestCompletionId(),
            )
            SessionMutationResult.APPLIED
        }

    override suspend fun acknowledgeCompletion(sessionId: Long) {
        synchronized(lock) {
            val current = snapshot.value
            if (current.completedSessions.none { it.id == sessionId }) return
            if (sessionId > current.lastAcknowledgedCompletionId) {
                snapshot.value = current.copy(lastAcknowledgedCompletionId = sessionId)
            }
        }
    }

    override suspend fun completeIfExpired(): CompletedSession? = synchronized(lock) {
        val (reconciled, record) = reconcile(snapshot.value, clock.elapsedRealtimeMillis())
        if (record != null) snapshot.value = reconciled
        record
    }

    /**
     * Applies [transition] to the active session when it is [expectedSessionId]. Expiry is
     * reconciled first inside the same lock.
     */
    private fun mutate(
        expectedSessionId: Long,
        transition: (ActiveSession, Long) -> ActiveSession?,
    ): SessionMutationResult = synchronized(lock) {
        val now = clock.elapsedRealtimeMillis()
        val (reconciled, record) = reconcile(snapshot.value, now)
        if (record != null) snapshot.value = reconciled
        if (record?.id == expectedSessionId) return SessionMutationResult.COMPLETED
        val session = reconciled.activeSession
        if (session == null || session.id != expectedSessionId) {
            return SessionMutationResult.STALE_SESSION
        }
        val next = transition(session, now) ?: return SessionMutationResult.REJECTED
        snapshot.value = reconciled.copy(activeSession = next)
        SessionMutationResult.APPLIED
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
        val record = FocusRules.complete(session, now) ?: return current to null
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
