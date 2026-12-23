package org.synchz.focusgarden.notification

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.synchz.focusgarden.core.domain.ActiveSession
import org.synchz.focusgarden.core.domain.CompletedSession
import org.synchz.focusgarden.core.domain.FocusPreset
import org.synchz.focusgarden.core.domain.FocusRepositoryState
import org.synchz.focusgarden.core.domain.FocusSessionRepository
import org.synchz.focusgarden.core.domain.RepositoryResult
import org.synchz.focusgarden.core.domain.SessionMutationResult

internal fun completion(id: Long) = CompletedSession(id = id, preset = FocusPreset.MINUTES_25, focusedMillis = 25 * 60_000L)

internal class FakeGate(var allowed: Boolean = true, var throwing: RuntimeException? = null) : NotificationGate {
    var queries = 0
        private set

    override fun canPost(): Boolean {
        queries++
        throwing?.let { throw it }
        return allowed
    }
}

internal class FakePoster(var throwOnPost: RuntimeException? = null) : CompletionNotificationPoster {
    val posted = mutableListOf<CompletedSession>()
    var cancels = 0
        private set

    override fun post(completion: CompletedSession) {
        throwOnPost?.let { throw it }
        posted += completion
    }

    override fun cancel() {
        cancels++
    }
}

internal class FakeLedger(var last: Long = 0L) : NotificationLedger {
    val marked = mutableListOf<Long>()

    override fun lastHandledId(): Long = last

    override fun markHandled(id: Long) {
        marked += id
        last = maxOf(last, id)
    }
}

internal class RecordingLog : DiagnosticsLog {
    val events = mutableListOf<String>()

    override fun event(message: String) {
        events += message
    }
}

internal class FakeScheduler : CompletionAlarmScheduler {
    /** Every call in order: a trigger time for schedule, null for cancel. */
    val calls = mutableListOf<Long?>()

    override fun schedule(triggerAtElapsedMillis: Long) {
        calls += triggerAtElapsedMillis
    }

    override fun cancel() {
        calls += null
    }
}

internal class FakeVisibility(visible: Boolean = false) : AppVisibility {
    override val visible = MutableStateFlow(visible)
}

/** Only the parts the alarm code uses: [state] and [completeIfExpired]. */
internal class FakeSessionRepository(initial: FocusRepositoryState = FocusRepositoryState()) : FocusSessionRepository {
    val mutableState = MutableStateFlow(initial)
    override val state: StateFlow<FocusRepositoryState> = mutableState

    /** What [completeIfExpired] returns. A Success with a record also publishes it, like the real one. */
    var expired: RepositoryResult<CompletedSession?> = RepositoryResult.Success(null)
    var completeCalls = 0
        private set

    override suspend fun completeIfExpired(): RepositoryResult<CompletedSession?> {
        completeCalls++
        val result = expired
        val record = (result as? RepositoryResult.Success)?.value
        if (record != null) {
            mutableState.value = mutableState.value.copy(
                activeSession = null,
                completedSessions = mutableState.value.completedSessions + record,
            )
            expired = RepositoryResult.Success(null)
        }
        return result
    }

    override suspend fun startSession(preset: FocusPreset): RepositoryResult<ActiveSession> = error("not used")
    override suspend fun pauseSession(expectedSessionId: Long): RepositoryResult<SessionMutationResult> = error("not used")
    override suspend fun resumeSession(expectedSessionId: Long): RepositoryResult<SessionMutationResult> = error("not used")
    override suspend fun cancelActiveSession(expectedSessionId: Long): RepositoryResult<SessionMutationResult> =
        error("not used")
    override suspend fun acknowledgeCompletion(sessionId: Long): RepositoryResult<Unit> = error("not used")
    override suspend fun dismissInterruption(sessionId: Long): RepositoryResult<Unit> = error("not used")
    override suspend fun retry(): RepositoryResult<Unit> = error("not used")
}
