package org.synchz.focusgarden.core.domain

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * What happened to a session-scoped request such as pause, resume or cancel, when storage worked.
 * [APPLIED] and [COMPLETED] are successes. [STALE_SESSION] and [REJECTED] are rejections: nothing
 * changed because of the request itself. A storage failure is not a value of this type: it is
 * [RepositoryResult.Failed].
 */
enum class SessionMutationResult {
    /** The request changed the session. */
    APPLIED,

    /** The session's time was up, so it was completed (once) instead of being changed. */
    COMPLETED,

    /** The active session is not the one the caller meant, or no session is active. Nothing changed. */
    STALE_SESSION,

    /** The session is the right one but its status does not allow the request. Nothing changed. */
    REJECTED,
}

/**
 * Storage and transition contract for focus sessions.
 *
 * At most one session is active at a time, and a session that runs to its full length produces
 * exactly one [CompletedSession]. Implementations enforce both rules themselves, so callers do not
 * need to check [state] first.
 *
 * Every operation that changes the active session first completes it if its time is up. So a
 * pause or cancel that arrives after the deadline completes the session instead of changing it,
 * and a start after the deadline records the old session and then starts a new one.
 *
 * Pause, resume and cancel carry the id of the session the caller was looking at. The id is checked
 * inside the same atomic step as the change, so a request that was meant for an earlier session
 * can never change a later one.
 *
 * Completions are acknowledged in the repository, not by the screen, so a screen that is recreated
 * does not show an old completion again. Starting a session, cancelling one and
 * [acknowledgeCompletion] all acknowledge.
 *
 * Failures: no operation throws because storage failed. It returns [RepositoryResult.Failed], and
 * [state] keeps the last committed snapshot, so a failed call never shows as done. Cancellation of
 * the caller is not a failure and propagates as usual.
 *
 * Restarts: a session that was active when the process died is continued only when the device
 * confirms it is still the same boot. After a reboot, or when that cannot be confirmed, the session
 * ends without a completion or reward and [FocusRepositoryState.interruptedSession] says so until
 * [dismissInterruption] is called. Completed history is never touched by this.
 */
interface FocusSessionRepository {
    /** The full snapshot, replaced once per transition. See [FocusRepositoryState.status]. */
    val state: StateFlow<FocusRepositoryState>

    /** The session that is running or paused, or null when none is. Derived from [state]. */
    val activeSession: Flow<ActiveSession?>
        get() = state.map { it.activeSession }.distinctUntilChanged()

    /** Every completed session so far, oldest first. Derived from [state]. */
    val completedSessions: Flow<List<CompletedSession>>
        get() = state.map { it.completedSessions }.distinctUntilChanged()

    /**
     * Starts a running session with [preset] and [tag] and returns it, and acknowledges earlier
     * completions. If a session is still active, no new session is created: the active session is
     * returned unchanged and [preset] and [tag] are ignored. The tag is stored with the session and
     * copied into its completion record.
     */
    suspend fun startSession(
        preset: FocusPreset,
        tag: FocusTag = FocusTag.DEFAULT,
    ): RepositoryResult<ActiveSession>

    /** Pauses session [expectedSessionId] if it is the running session. */
    suspend fun pauseSession(expectedSessionId: Long): RepositoryResult<SessionMutationResult>

    /** Resumes session [expectedSessionId] if it is the paused session. */
    suspend fun resumeSession(expectedSessionId: Long): RepositoryResult<SessionMutationResult>

    /**
     * Ends session [expectedSessionId] without a completion record, if it is the active session
     * and its time is not up yet. A session whose time is up is completed instead and the result
     * is [SessionMutationResult.COMPLETED].
     */
    suspend fun cancelActiveSession(expectedSessionId: Long): RepositoryResult<SessionMutationResult>

    /**
     * Marks the completion of session [sessionId] and every earlier one as presented. Ignored when
     * there is no completion with that id. Repeated calls change nothing more.
     */
    suspend fun acknowledgeCompletion(sessionId: Long): RepositoryResult<Unit>

    /**
     * Clears the interruption notice for session [sessionId]. Ignored when the notice is about a
     * different session or there is none. The dismissal is stored, so it survives process death.
     */
    suspend fun dismissInterruption(sessionId: Long): RepositoryResult<Unit>

    /**
     * Completes the active session if its time is up and returns its record. Returns a null value
     * and records nothing when there is no active session or it still has time left, so repeated
     * or duplicate calls never create a second record.
     */
    suspend fun completeIfExpired(): RepositoryResult<CompletedSession?>

    /**
     * Reads stored data again after [RepositoryStatus.Failed]. Does nothing when the status is
     * already [RepositoryStatus.Ready].
     */
    suspend fun retry(): RepositoryResult<Unit>
}
