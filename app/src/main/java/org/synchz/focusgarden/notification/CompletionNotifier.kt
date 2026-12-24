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

    /**
     * The completion could not be marked handled, so nothing was posted: posting without a durable
     * mark could notify the same completion again after a restart.
     */
    NOT_RECORDED,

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
 * receiver or a later permission grant never posts an old completion. The mark is stored before the
 * post, and a mark that cannot be stored means no post ([DispatchOutcome.NOT_RECORDED]), so a crash
 * or a restart never posts the same completion twice. Nothing here throws on a denied permission:
 * the completion is then shown in the app only, which happens anyway.
 *
 * One mutex serialises the decision, the mark, the post and [cancelShown]. Visibility is read from
 * [AppVisibility] under it, again after the preferences wait and right before the post, and once
 * more after the post: so a removal asked for when the app became visible either runs after the
 * post or makes the post not happen, and no notification is left showing over a visible app.
 */
@Singleton
class CompletionNotifier @Inject constructor(
    private val preferences: FocusPreferencesRepository,
    private val gate: NotificationGate,
    private val poster: CompletionNotificationPoster,
    private val ledger: NotificationLedger,
    private val visibility: AppVisibility,
    private val log: DiagnosticsLog,
) {
    private val mutex = Mutex()

    suspend fun dispatch(completion: CompletedSession?): DispatchOutcome {
        val outcome = if (completion == null) {
            DispatchOutcome.NO_COMPLETION
        } else {
            mutex.withLock { decideAndPost(completion) }
        }
        log.event("event=completion_notification outcome=${outcome.name.lowercase()}")
        return outcome
    }

    /**
     * Removes the completion notification. Waits for a dispatch in progress, so it cannot run
     * between that dispatch's visibility check and its post.
     */
    suspend fun cancelShown() {
        mutex.withLock { poster.cancel() }
    }

    private suspend fun decideAndPost(completion: CompletedSession): DispatchOutcome {
        if (completion.id <= ledger.lastHandledId()) return DispatchOutcome.ALREADY_HANDLED
        val decision = when {
            appVisible() -> DispatchOutcome.SHOWN_IN_APP
            !notificationsChosen() -> DispatchOutcome.DISABLED
            !canPost() -> DispatchOutcome.NOT_PERMITTED
            // Checked again: the app may have come to the front during the preferences wait.
            appVisible() -> DispatchOutcome.SHOWN_IN_APP
            else -> DispatchOutcome.POSTED
        }
        val marked = markHandled(completion.id)
        return when {
            decision != DispatchOutcome.POSTED -> decision
            // Fail closed: without a stored mark a restart could post it again.
            !marked -> DispatchOutcome.NOT_RECORDED
            // Right before the post, after the (blocking) mark.
            appVisible() -> DispatchOutcome.SHOWN_IN_APP
            else -> post(completion)
        }
    }

    private fun appVisible(): Boolean = visibility.visible.value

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

    private fun markHandled(id: Long): Boolean = try {
        ledger.markHandled(id)
    } catch (e: RuntimeException) {
        false
    }

    private fun post(completion: CompletedSession): DispatchOutcome {
        try {
            poster.post(completion)
        } catch (e: RuntimeException) {
            // SecurityException when the permission was revoked between the check and the post.
            return DispatchOutcome.FAILED
        }
        // The app came to the front while posting: the screen shows the completion, so remove it.
        if (appVisible()) {
            try {
                poster.cancel()
            } catch (e: RuntimeException) {
                log.event("event=completion_notification step=cancel outcome=error type=${e.javaClass.simpleName}")
            }
        }
        return DispatchOutcome.POSTED
    }

    internal companion object {
        /** Well inside the 10 seconds a broadcast receiver has. */
        const val PREFERENCES_TIMEOUT_MILLIS = 3_000L
    }
}
