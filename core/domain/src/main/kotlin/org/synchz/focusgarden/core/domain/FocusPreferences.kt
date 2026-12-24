package org.synchz.focusgarden.core.domain

import kotlinx.coroutines.flow.StateFlow

/**
 * The user's local choices for completion feedback. Stored on the device only.
 *
 * @property hapticsEnabled A short vibration when a session the screen watched completes. On by
 * default, because it only accompanies feedback the screen already shows.
 * @property completionNotificationEnabled A local notification when a session completes while the
 * app is not visible. Off by default: it is an opt-in, and on Android 13 and later it also needs
 * the notification permission. Without it the completion is still shown in the app.
 */
data class FocusPreferences(
    val hapticsEnabled: Boolean = true,
    val completionNotificationEnabled: Boolean = false,
)

/**
 * Storage contract for [FocusPreferences].
 *
 * Failures follow [FocusSessionRepository]: a write that could not be stored returns
 * [RepositoryResult.Failed] and [preferences] keeps the last stored value, so a failed change never
 * shows as done. Cancellation of the caller is not a failure.
 */
interface FocusPreferencesRepository {
    /**
     * The stored preferences, or null until they have been read. A read that fails gives the
     * defaults, so a broken store never blocks the timer.
     */
    val preferences: StateFlow<FocusPreferences?>

    /** Stores [enabled] as [FocusPreferences.hapticsEnabled]. Waits for the first read. */
    suspend fun setHapticsEnabled(enabled: Boolean): RepositoryResult<Unit>

    /** Stores [enabled] as [FocusPreferences.completionNotificationEnabled]. Waits for the first read. */
    suspend fun setCompletionNotificationEnabled(enabled: Boolean): RepositoryResult<Unit>
}
