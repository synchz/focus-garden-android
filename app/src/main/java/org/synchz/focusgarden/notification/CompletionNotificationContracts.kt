package org.synchz.focusgarden.notification

import org.synchz.focusgarden.core.domain.CompletedSession

/** Whether the system lets this app post notifications now. Never asks the user. */
fun interface NotificationGate {
    /**
     * False when the Android 13 permission is denied or was never granted, when the user blocked
     * the app's notifications or the completion channel, and when the answer cannot be read.
     */
    fun canPost(): Boolean
}

/** Shows and removes the one completion notification. */
interface CompletionNotificationPoster {
    /** Shows the notification for [completion], replacing any earlier completion notification. */
    fun post(completion: CompletedSession)

    /** Removes the completion notification if it is showing. */
    fun cancel()
}

/** Remembers the highest completion id that was handled, so it is never notified twice. */
interface NotificationLedger {
    fun lastHandledId(): Long

    /** Stores [id] durably. Returns false when the mark did not reach storage. */
    fun markHandled(id: Long): Boolean
}

/** Schedules the wake-up at a session deadline, on the elapsed realtime clock. */
interface CompletionAlarmScheduler {
    /** Replaces any scheduled wake-up with one at [triggerAtElapsedMillis]. */
    fun schedule(triggerAtElapsedMillis: Long)

    /** Removes the scheduled wake-up, if any. */
    fun cancel()
}

/**
 * The one logging facade of the notification code. Messages are `key=value` pairs with constant
 * keys and enum values only: never a session id, a time or anything the user typed.
 */
fun interface DiagnosticsLog {
    fun event(message: String)
}
