package org.synchz.focusgarden.notification

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import org.synchz.focusgarden.core.domain.CompletedSession
import org.synchz.focusgarden.core.domain.FocusPreferencesRepository

/** What [CompletionNotifier.dispatch] did. Only [POSTED] showed a notification. */
enum class DispatchOutcome {
    /** There was no completion to notify. */
    NO_COMPLETION,

    /** This completion, or a later one, was handled before. Nothing happened. */
    ALREADY_HANDLED,

    /** The app is visible, so the completion is shown on screen and not notified. */
    SHOWN_IN_APP,

    /** The user has not turned completion notifications on, or the choice could not be read. */
    DISABLED,

    /** The system does not allow notifications (permission denied or not granted, or blocked). */
    NOT_PERMITTED,

    /** Posting threw. The app goes on as if notifications were off. */
    FAILED,

    /** The notification was posted. */
    POSTED,
}

/**
 * Decides whether a completion is notified, and posts it at most once.
 *
 * Checks, in order: a completion exists; it was not handled before (the [NotificationLedger]); the
 * app is not visible; the user turned notifications on; the system allows them. Every outcome after
 * the first two marks the completion handled, so dispatch is idempotent: a repeated alarm, a second
 * receiver or a later permission grant never posts an old completion. A mutex makes the check and
 * the mark one step. Nothing here throws on a denied permission: the completion is then shown in
 * the app only, which happens anyway.
 */
@Singleton
class CompletionNotifier @Inject constructor(
    private val preferences: FocusPreferencesRepository,
    private val gate: NotificationGate,
    private val poster: CompletionNotificationPoster,
    private val ledger: NotificationLedger,
    private val log: DiagnosticsLog,
) {
    private val mutex = Mutex()

    suspend fun dispatch(completion: CompletedSession?, appVisible: Boolean): DispatchOutcome {
        val outcome = if (completion == null) {
            DispatchOutcome.NO_COMPLETION
        } else {
            mutex.withLock { decideAndPost(completion, appVisible) }
        }
        log.event("event=completion_notification outcome=${outcome.name.lowercase()}")
        return outcome
    }

    private suspend fun decideAndPost(completion: CompletedSession, appVisible: Boolean): DispatchOutcome {
        if (completion.id <= ledger.lastHandledId()) return DispatchOutcome.ALREADY_HANDLED
        val outcome = when {
            appVisible -> DispatchOutcome.SHOWN_IN_APP
            !notificationsChosen() -> DispatchOutcome.DISABLED
            !canPost() -> DispatchOutcome.NOT_PERMITTED
            else -> post(completion)
        }
        ledger.markHandled(completion.id)
        return outcome
    }

    /** The stored choice. A store that does not answer in time counts as off. */
    private suspend fun notificationsChosen(): Boolean =
        withTimeoutOrNull(PREFERENCES_TIMEOUT_MILLIS) {
            preferences.preferences.filterNotNull().first()
        }?.completionNotificationEnabled == true

    private fun canPost(): Boolean = try {
        gate.canPost()
    } catch (e: RuntimeException) {
        false
    }

    private fun post(completion: CompletedSession): DispatchOutcome = try {
        poster.post(completion)
        DispatchOutcome.POSTED
    } catch (e: RuntimeException) {
        // SecurityException when the permission was revoked between the check and the post.
        DispatchOutcome.FAILED
    }

    internal companion object {
        /** Well inside the 10 seconds a broadcast receiver has. */
        const val PREFERENCES_TIMEOUT_MILLIS = 3_000L
    }
}
