package org.synchz.focusgarden.notification

import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.synchz.focusgarden.core.domain.FocusPreferences
import org.synchz.focusgarden.core.domain.FocusPreferencesRepository
import org.synchz.focusgarden.core.domain.FocusRepositoryState
import org.synchz.focusgarden.core.domain.FocusSessionRepository
import org.synchz.focusgarden.core.domain.RepositoryStatus
import org.synchz.focusgarden.core.domain.SessionStatus
import org.synchz.focusgarden.core.domain.getOrNull

/** When the deadline wake-up should fire. Pure. */
object CompletionAlarmPlanner {
    /**
     * The deadline of the running session on the elapsed realtime clock, the same clock the
     * session is timed with, or null when no wake-up is needed: notifications are off or not read
     * yet, the stored state is not ready, or no session is running. A deadline in the past is kept
     * as it is: the alarm then fires at once.
     */
    fun triggerAtMillis(state: FocusRepositoryState, preferences: FocusPreferences?): Long? {
        if (preferences?.completionNotificationEnabled != true) return null
        if (state.status != RepositoryStatus.Ready) return null
        val session = state.activeSession ?: return null
        if (session.status != SessionStatus.RUNNING) return null
        return session.lastResumeMillis + session.plannedMillis - session.accumulatedElapsedMillis
    }
}

/**
 * Keeps one deadline wake-up in step with the stored session and the user's choice, for as long as
 * the process lives. A pause, cancel, completion or turning notifications off removes it; a start,
 * resume or turning them on schedules it. When the app becomes visible the completion notification
 * is removed, since the screen shows the completion itself.
 *
 * It also hands every completion recorded in this process after it started to the notifier: the
 * screen's ticker keeps running for a few seconds after the app is left and can record the
 * completion itself, after which the alarm is no longer needed. A completion that was already
 * stored when the process started is left to the alarm path, so opening the app never notifies an
 * old completion. The notifier's ledger keeps both paths to one notification.
 */
@Singleton
class CompletionAlarmCoordinator @Inject constructor(
    private val repository: FocusSessionRepository,
    private val preferences: FocusPreferencesRepository,
    private val scheduler: CompletionAlarmScheduler,
    private val poster: CompletionNotificationPoster,
    private val visibility: AppVisibility,
    private val notifier: CompletionNotifier,
    private val log: DiagnosticsLog,
) {
    /** Starts following the state in [scope]. Call once, from `Application.onCreate`. */
    fun start(scope: CoroutineScope) {
        scope.launch {
            combine(repository.state, preferences.preferences, CompletionAlarmPlanner::triggerAtMillis)
                .distinctUntilChanged()
                .collect { triggerAt -> keepAlarm(triggerAt) }
        }
        scope.launch {
            repository.state
                .filter { it.status == RepositoryStatus.Ready }
                .map { it.unacknowledgedCompletion }
                .distinctUntilChanged { old, new -> old?.id == new?.id }
                // The first ready snapshot holds what was stored before this process: not new.
                .drop(1)
                .filterNotNull()
                .collect { notifier.dispatch(it, appVisible = visibility.visible.value) }
        }
        scope.launch {
            visibility.visible.filter { it }.collect { guarded("cancel_notification") { poster.cancel() } }
        }
    }

    private fun keepAlarm(triggerAt: Long?) {
        guarded("schedule_alarm") {
            if (triggerAt != null) scheduler.schedule(triggerAt) else scheduler.cancel()
        }
    }

    /** One failed system call must not end the collection for the rest of the process. */
    private inline fun guarded(step: String, block: () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: RuntimeException) {
            log.event("event=completion_alarm step=$step outcome=error type=${e.javaClass.simpleName}")
        }
    }
}

/**
 * What the deadline wake-up does: records the completion if the time is up (the repository does
 * this at most once) and hands the result, or a completion recorded earlier and not yet shown, to
 * the [CompletionNotifier].
 */
@Singleton
class CompletionAlarmHandler @Inject constructor(
    private val repository: FocusSessionRepository,
    private val notifier: CompletionNotifier,
    private val visibility: AppVisibility,
) {
    suspend fun onAlarm(): DispatchOutcome {
        val recorded = repository.completeIfExpired().getOrNull()
        val completion = recorded ?: repository.state.value.unacknowledgedCompletion
        return notifier.dispatch(completion, appVisible = visibility.visible.value)
    }
}

/** Whether an activity of the app is started (visible to the user). */
interface AppVisibility {
    val visible: StateFlow<Boolean>
}
