package org.synchz.focusgarden.core.domain

/**
 * One immutable snapshot of everything a [FocusSessionRepository] holds. The repository replaces
 * the whole snapshot in a single step per transition, so a collector never sees a session cleared
 * without the completion record that replaced it.
 *
 * @property activeSession The session that is running or paused, or null when none is.
 * @property completedSessions Every readable completed session so far, oldest first.
 * @property lastAcknowledgedCompletionId Completions with an id at or below this value have been
 * presented to the user already. Zero means none has been acknowledged.
 * @property status [RepositoryStatus.Loading] until the first load finishes, then
 * [RepositoryStatus.Ready], or [RepositoryStatus.Failed] when the first load failed. A snapshot in
 * a status other than Ready holds no stored data and must not be shown as an empty history.
 * @property interruptedSession A session that a restart ended without a completion, until the user
 * dismisses the notice with [FocusSessionRepository.dismissInterruption].
 * @property unreadableCompletedCount How many completed rows are stored but could not be read by
 * this version. They stay in the database and are not in [completedSessions].
 */
data class FocusRepositoryState(
    val activeSession: ActiveSession? = null,
    val completedSessions: List<CompletedSession> = emptyList(),
    val lastAcknowledgedCompletionId: Long = 0L,
    val status: RepositoryStatus = RepositoryStatus.Ready,
    val interruptedSession: InterruptedSession? = null,
    val unreadableCompletedCount: Int = 0,
) {
    /**
     * The latest completion the user has not been shown yet, or null. Ids only grow, so the last
     * record is the latest.
     */
    val unacknowledgedCompletion: CompletedSession?
        get() = completedSessions.lastOrNull()?.takeIf { it.id > lastAcknowledgedCompletionId }
}
