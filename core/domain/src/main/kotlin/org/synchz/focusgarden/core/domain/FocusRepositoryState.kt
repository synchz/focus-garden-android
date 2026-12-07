package org.synchz.focusgarden.core.domain

/**
 * One immutable snapshot of everything a [FocusSessionRepository] holds. The repository replaces
 * the whole snapshot in a single step per transition, so a collector never sees a session cleared
 * without the completion record that replaced it.
 *
 * @property activeSession The session that is running or paused, or null when none is.
 * @property completedSessions Every completed session so far, oldest first.
 * @property lastAcknowledgedCompletionId Completions with an id at or below this value have been
 * presented to the user already. Zero means none has been acknowledged.
 */
data class FocusRepositoryState(
    val activeSession: ActiveSession? = null,
    val completedSessions: List<CompletedSession> = emptyList(),
    val lastAcknowledgedCompletionId: Long = 0L,
) {
    /**
     * The latest completion the user has not been shown yet, or null. Ids only grow, so the last
     * record is the latest.
     */
    val unacknowledgedCompletion: CompletedSession?
        get() = completedSessions.lastOrNull()?.takeIf { it.id > lastAcknowledgedCompletionId }
}
