package org.synchz.focusgarden.feature.focus

/** What to do when the user turns completion notifications on or off. */
enum class OptInAction {
    /** Store the choice now. */
    SAVE,

    /** Ask for the notification permission first, then store the choice whatever the answer. */
    REQUEST_PERMISSION_THEN_SAVE,
}

/**
 * The Android 13 notification permission rules for the opt-in, as pure functions.
 *
 * The permission is a runtime permission from API 33 (Android 13). Before that, notifications are
 * allowed unless the user blocked them in system settings, which the app cannot ask about.
 */
object NotificationOptIn {
    /** First API level on which `POST_NOTIFICATIONS` is a runtime permission. */
    const val RUNTIME_PERMISSION_API = 33

    /** Asks for the permission only when turning on, on API 33 and later, and not yet granted. */
    fun actionFor(enable: Boolean, sdkInt: Int, permissionGranted: Boolean): OptInAction =
        if (enable && sdkInt >= RUNTIME_PERMISSION_API && !permissionGranted) {
            OptInAction.REQUEST_PERMISSION_THEN_SAVE
        } else {
            OptInAction.SAVE
        }

    /**
     * Whether the sheet says that notifications are blocked and completion stays in the app.
     * Only when the user chose notifications but the system does not allow them.
     */
    fun showsBlockedHint(notificationEnabled: Boolean, notificationsAllowed: Boolean): Boolean =
        notificationEnabled && !notificationsAllowed
}

/** When the completion haptic plays. Pure, so it can be tested without a screen. */
internal object CompletionHapticRules {
    /**
     * Once per completion, only for a completion this screen watched happen (as the celebration in
     * [CelebrationRules]) and only when the user allows haptics. Reduced motion does not stop it:
     * it is not an animation.
     */
    fun shouldPerform(
        completionId: Long?,
        performedId: Long?,
        watchedSessionRun: Boolean,
        hapticsEnabled: Boolean,
    ): Boolean = completionId != null && completionId != performedId && watchedSessionRun && hapticsEnabled
}
