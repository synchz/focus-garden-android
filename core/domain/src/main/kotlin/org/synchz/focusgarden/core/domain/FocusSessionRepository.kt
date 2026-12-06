package org.synchz.focusgarden.core.domain

import kotlinx.coroutines.flow.Flow

/** Storage contract for focus sessions. */
interface FocusSessionRepository {
    /** The session that is currently running, or null when none is. */
    val activeSession: Flow<FocusSession?>

    /**
     * Starts a session with [preset] and returns it. If a session is already active, that
     * session is returned unchanged and [preset] is ignored.
     */
    suspend fun startSession(preset: FocusPreset): FocusSession

    /** Ends the active session without completing it. Does nothing when none is active. */
    suspend fun cancelActiveSession()
}
