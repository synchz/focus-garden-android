package org.synchz.focusgarden.feature.focus

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.synchz.focusgarden.core.domain.Clock
import org.synchz.focusgarden.core.domain.FocusPreset
import org.synchz.focusgarden.core.domain.FocusRepositoryState
import org.synchz.focusgarden.core.domain.FocusRules
import org.synchz.focusgarden.core.domain.FocusTag
import org.synchz.focusgarden.core.domain.FocusSessionRepository
import org.synchz.focusgarden.core.domain.RepositoryError
import org.synchz.focusgarden.core.domain.RepositoryResult
import org.synchz.focusgarden.core.domain.RepositoryStatus
import org.synchz.focusgarden.core.domain.SessionStatus

/**
 * Holds the Focus screen state. It depends on domain contracts only.
 *
 * The ticker only triggers a redraw and asks the repository to complete an expired session. The
 * remaining time is always recomputed from the [Clock], never counted down tick by tick, so a long
 * gap in the background (no ticks) is still accounted for in full.
 *
 * Every repository call returns a result. A failure never crashes a coroutine and is never shown as
 * done: it sets [FocusUiState.operationError] until that operation succeeds or the user acts again.
 * Until the repository has loaded its stored data the screen is Loading, and if that load failed it
 * is Error with a Retry button.
 */
@HiltViewModel
class FocusViewModel internal constructor(
    private val repository: FocusSessionRepository,
    private val clock: Clock,
    private val tickIntervalMillis: Long,
) : ViewModel() {

    @Inject
    constructor(
        repository: FocusSessionRepository,
        clock: Clock,
    ) : this(repository, clock, DEFAULT_TICK_INTERVAL_MILLIS)

    private val selectedPreset = MutableStateFlow(FocusUiState().selectedPreset)

    /** The tag for the next session. An active session shows its own stored tag instead. */
    private val selectedTag = MutableStateFlow(FocusTag.DEFAULT)

    /**
     * The session the open cancel confirmation is about. Held here, not in the composition, so the
     * dialog survives rotation. It is shown only while that session is still the active one.
     */
    private val pendingCancelSessionId = MutableStateFlow<Long?>(null)

    /** The operation that last failed and has not succeeded since. */
    private val operationError = MutableStateFlow<FocusOperation?>(null)

    /** Bumped to restart the clock readings, which gives an immediate fresh reading. */
    private val refreshRequests = MutableStateFlow(0)

    /** Emits a clock reading now and, while a session is running, again every tick interval. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private val clockReadings: Flow<Long> = refreshRequests
        .flatMapLatest<Int, Long> { readings() }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun readings(): Flow<Long> = repository.state
        .map { it.activeSession?.status == SessionStatus.RUNNING }
        .distinctUntilChanged()
        .flatMapLatest<Boolean, Long> { running ->
            if (!running) {
                flow<Long> { emit(clock.elapsedRealtimeMillis()) }
            } else {
                flow<Long> {
                    while (true) {
                        // Idempotent: the repository records a completion at most once. A failure
                        // is reported in the state and the ticker keeps going.
                        call(FocusOperation.COMPLETE) { repository.completeIfExpired() }
                        emit(clock.elapsedRealtimeMillis())
                        delay(tickIntervalMillis)
                    }
                }
            }
        }

    /** The choices for the next session, combined so [uiState] stays within five flows. */
    private val selection = combine(selectedPreset, selectedTag) { preset, tag -> preset to tag }

    val uiState: StateFlow<FocusUiState> = combine(
        selection,
        repository.state,
        pendingCancelSessionId,
        clockReadings,
        operationError,
    ) { (preset, tag), repositoryState, pendingCancelId, now, error ->
        val state = buildState(preset, repositoryState, pendingCancelId, now)
        state.copy(
            // The active session's tag wins over the choice for the next one.
            selectedTag = repositoryState.activeSession?.tag ?: tag,
            interruptedSessionId = repositoryState.interruptedSession?.sessionId,
            operationError = error,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
        // Loading, not Idle: nothing is known until the repository has read its data.
        initialValue = FocusUiState(status = FocusStatus.LOADING),
    )

    private fun buildState(
        preset: FocusPreset,
        repositoryState: FocusRepositoryState,
        pendingCancelId: Long?,
        now: Long,
    ): FocusUiState {
        when (repositoryState.status) {
            RepositoryStatus.Loading -> return FocusUiState(
                selectedPreset = preset,
                status = FocusStatus.LOADING,
            )
            is RepositoryStatus.Failed -> return FocusUiState(
                selectedPreset = preset,
                status = FocusStatus.ERROR,
            )
            RepositoryStatus.Ready -> Unit
        }
        val session = repositoryState.activeSession
        if (session != null) {
            return FocusUiState(
                selectedPreset = session.preset,
                status = if (session.status == SessionStatus.RUNNING) {
                    FocusStatus.RUNNING
                } else {
                    FocusStatus.PAUSED
                },
                remainingMillis = FocusRules.remainingMillis(session, now),
                totalMillis = session.plannedMillis,
                sessionId = session.id,
                // The dialog closes when the session it was about is no longer the active one.
                pendingCancelSessionId = pendingCancelId?.takeIf { it == session.id },
            )
        }
        val completion = repositoryState.unacknowledgedCompletion
        if (completion != null) {
            return FocusUiState(
                selectedPreset = preset,
                status = FocusStatus.COMPLETED,
                remainingMillis = 0L,
                totalMillis = completion.focusedMillis,
                completionId = completion.id,
            )
        }
        val presetMillis = preset.duration.inWholeMilliseconds
        return FocusUiState(
            selectedPreset = preset,
            status = FocusStatus.IDLE,
            remainingMillis = presetMillis,
            totalMillis = presetMillis,
        )
    }

    /** Chooses a length. If a completion is still on screen this acknowledges it. */
    fun onPresetSelected(preset: FocusPreset) {
        selectedPreset.update { preset }
        onCompletionDismissed()
    }

    /**
     * Chooses the tag of the next session. Ignored while a session is active, whose tag is fixed.
     * If a completion is still on screen this acknowledges it, like choosing a length.
     */
    fun onTagSelected(tag: FocusTag) {
        if (repository.state.value.activeSession != null) return
        selectedTag.update { tag }
        onCompletionDismissed()
    }

    /** Acknowledges the completion on screen, if any, so the screen returns to Idle. */
    fun onCompletionDismissed() {
        viewModelScope.launch {
            repository.state.value.unacknowledgedCompletion?.let {
                call(FocusOperation.COMPLETE) { repository.acknowledgeCompletion(it.id) }
            }
        }
    }

    /** Dismisses the notice that a restart ended the session. The repository stores the dismissal. */
    fun onInterruptionDismissed() {
        viewModelScope.launch {
            repository.state.value.interruptedSession?.let {
                call(FocusOperation.DISMISS_NOTICE) { repository.dismissInterruption(it.sessionId) }
            }
        }
    }

    /** Loads the stored data again after a failed load. */
    fun onRetryClicked() {
        viewModelScope.launch { call(FocusOperation.COMPLETE) { repository.retry() } }
    }

    /**
     * Requests a new session. The one-active-session rule is enforced by the repository, so this
     * does not read [uiState]: that value is stale when nothing is collecting it. Starting also
     * acknowledges earlier completions, in the repository.
     */
    fun onStartClicked() {
        // Not while loading or after a failed load: there is nothing to start on yet.
        if (repository.state.value.status != RepositoryStatus.Ready) return
        val preset = selectedPreset.value
        val tag = selectedTag.value
        pendingCancelSessionId.value = null
        operationError.value = null
        viewModelScope.launch { call(FocusOperation.START) { repository.startSession(preset, tag) } }
    }

    /** [sessionId] is the session the screen showed. A different active session is not touched. */
    fun onPauseClicked(sessionId: Long) {
        operationError.value = null
        viewModelScope.launch { call(FocusOperation.PAUSE) { repository.pauseSession(sessionId) } }
    }

    /** [sessionId] is the session the screen showed. A different active session is not touched. */
    fun onResumeClicked(sessionId: Long) {
        operationError.value = null
        viewModelScope.launch { call(FocusOperation.RESUME) { repository.resumeSession(sessionId) } }
    }

    /** Opens the cancel confirmation for [sessionId], the session the screen showed. */
    fun onCancelClicked(sessionId: Long) {
        pendingCancelSessionId.value = sessionId
    }

    /** The user chose to keep the session. */
    fun onCancelDismissed() {
        pendingCancelSessionId.value = null
    }

    /**
     * The user chose to discard the session the dialog was about. If its time ran out meanwhile,
     * the repository completes it instead and keeps its record.
     */
    fun onCancelConfirmed() {
        val sessionId = pendingCancelSessionId.value ?: return
        pendingCancelSessionId.value = null
        operationError.value = null
        viewModelScope.launch { call(FocusOperation.CANCEL) { repository.cancelActiveSession(sessionId) } }
    }

    /**
     * Called when the screen returns to the foreground: reconciles a session that ran out
     * meanwhile and refreshes the clock reading at once, without waiting for the next tick.
     */
    fun onForegrounded() {
        viewModelScope.launch {
            if (repository.state.value.status is RepositoryStatus.Failed) {
                call(FocusOperation.COMPLETE) { repository.retry() }
            }
            call(FocusOperation.COMPLETE) { repository.completeIfExpired() }
            refreshRequests.update { it + 1 }
        }
    }

    /**
     * Runs a repository call and turns its outcome into state. A failure, including an exception
     * that escaped the repository, sets [operationError] for [operation] and returns null. A success
     * clears the error of the same operation. Cancellation is never swallowed.
     */
    private suspend fun <T> call(
        operation: FocusOperation,
        block: suspend () -> RepositoryResult<T>,
    ): T? {
        val result = try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            RepositoryResult.Failed(RepositoryError(e.message))
        }
        return when (result) {
            is RepositoryResult.Success -> {
                operationError.update { if (it == operation) null else it }
                result.value
            }
            is RepositoryResult.Failed -> {
                operationError.value = operation
                null
            }
        }
    }

    internal companion object {
        const val DEFAULT_TICK_INTERVAL_MILLIS = 1_000L
        private const val STOP_TIMEOUT_MILLIS = 5_000L
    }
}
