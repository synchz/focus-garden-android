package org.synchz.focusgarden.core.domain

import kotlinx.coroutines.flow.Flow

/**
 * Storage and transition contract for focus sessions.
 *
 * At most one session is active at a time, and a session that runs to its full length produces
 * exactly one [CompletedSession]. Implementations enforce both rules themselves, so callers do not
 * need to check [activeSession] first.
 *
 * Every operation that changes the active session first completes it if its time is up. So a
 * pause or cancel that arrives after the deadline completes the session instead of changing it,
 * and a start after the deadline records the old session and then starts a new one.
 */
interface FocusSessionRepository {
    /** The session that is running or paused, or null when none is. */
    val activeSession: Flow<ActiveSession?>

    /** Every completed session so far, oldest first. */
    val completedSessions: Flow<List<CompletedSession>>

    /**
     * Starts a running session with [preset] and returns it. If a session is still active, no new
     * session is created: the active session is returned unchanged and [preset] is ignored.
     */
    suspend fun startSession(preset: FocusPreset): ActiveSession

    /** Pauses the running session. Does nothing when no session is running. */
    suspend fun pauseSession()

    /** Resumes the paused session. Does nothing when no session is paused. */
    suspend fun resumeSession()

    /** Ends the active session without a completion record. Does nothing when none is active. */
    suspend fun cancelActiveSession()

    /**
     * Completes the active session if its time is up and returns its record. Returns null and
     * records nothing when there is no active session or it still has time left, so repeated or
     * duplicate calls never create a second record.
     */
    suspend fun completeIfExpired(): CompletedSession?
}
