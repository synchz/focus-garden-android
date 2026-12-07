package org.synchz.focusgarden.core.domain

import kotlinx.coroutines.flow.Flow

/**
 * Storage contract for focus sessions.
 *
 * At most one session is active at a time. Implementations enforce this themselves, so callers
 * do not need to check [activeSession] before calling [startSession].
 */
interface FocusSessionRepository {
    /** The session that is currently running, or null when none is. */
    val activeSession: Flow<FocusSession?>

    /**
     * Starts a session with [preset] and returns it. If a session is already active, no new
     * session is created: the active session is returned unchanged and [preset] is ignored.
     */
    suspend fun startSession(preset: FocusPreset): FocusSession

    /** Ends the active session without completing it. Does nothing when none is active. */
    suspend fun cancelActiveSession()
}
