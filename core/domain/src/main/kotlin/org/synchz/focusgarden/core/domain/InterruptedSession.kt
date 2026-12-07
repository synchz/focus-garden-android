package org.synchz.focusgarden.core.domain

/**
 * A session that was ended by a device restart (or could not be read back), so it was neither
 * completed nor rewarded. The repository keeps the notice until the user dismisses it, also across
 * process death.
 *
 * @property sessionId Id of the session that was interrupted.
 * @property preset Its length, or null when the stored value could not be read.
 */
data class InterruptedSession(
    val sessionId: Long,
    val preset: FocusPreset?,
)
