package org.synchz.focusgarden.feature.focus

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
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
import org.synchz.focusgarden.core.domain.FocusSessionRepository
import org.synchz.focusgarden.core.domain.SessionStatus

/**
 * Holds the Focus screen state. It depends on domain contracts only.
 *
 * The ticker only triggers a redraw and asks the repository to complete an expired session. The
 * remaining time is always recomputed from the [Clock], never counted down tick by tick, so a long
 * gap in the background (no ticks) is still accounted for in full.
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

    /**
     * The session the open cancel confirmation is about. Held here, not in the composition, so the
     * dialog survives rotation. It is shown only while that session is still the active one.
     */
    private val pendingCancelSessionId = MutableStateFlow<Long?>(null)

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
                        // Idempotent: the repository records a completion at most once.
                        repository.completeIfExpired()
                        emit(clock.elapsedRealtimeMillis())
                        delay(tickIntervalMillis)
                    }
                }
            }
        }

    val uiState: StateFlow<FocusUiState> = combine(
        selectedPreset,
        repository.state,
        pendingCancelSessionId,
        clockReadings,
    ) { preset, repositoryState, pendingCancelId, now ->
        buildState(preset, repositoryState, pendingCancelId, now)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
        initialValue = FocusUiState(),
    )

    private fun buildState(
        preset: FocusPreset,
        repositoryState: FocusRepositoryState,
        pendingCancelId: Long?,
        now: Long,
    ): FocusUiState {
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

    /** Acknowledges the completion on screen, if any, so the screen returns to Idle. */
    fun onCompletionDismissed() {
        viewModelScope.launch {
            repository.state.value.unacknowledgedCompletion?.let {
                repository.acknowledgeCompletion(it.id)
            }
        }
    }

    /**
     * Requests a new session. The one-active-session rule is enforced by the repository, so this
     * does not read [uiState]: that value is stale when nothing is collecting it. Starting also
     * acknowledges earlier completions, in the repository.
     */
    fun onStartClicked() {
        val preset = selectedPreset.value
        pendingCancelSessionId.value = null
        viewModelScope.launch { repository.startSession(preset) }
    }

    /** [sessionId] is the session the screen showed. A different active session is not touched. */
    fun onPauseClicked(sessionId: Long) {
        viewModelScope.launch { repository.pauseSession(sessionId) }
    }

    /** [sessionId] is the session the screen showed. A different active session is not touched. */
    fun onResumeClicked(sessionId: Long) {
        viewModelScope.launch { repository.resumeSession(sessionId) }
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
        viewModelScope.launch { repository.cancelActiveSession(sessionId) }
    }

    /**
     * Called when the screen returns to the foreground: reconciles a session that ran out
     * meanwhile and refreshes the clock reading at once, without waiting for the next tick.
     */
    fun onForegrounded() {
        viewModelScope.launch {
            repository.completeIfExpired()
            refreshRequests.update { it + 1 }
        }
    }

    internal companion object {
        const val DEFAULT_TICK_INTERVAL_MILLIS = 1_000L
        private const val STOP_TIMEOUT_MILLIS = 5_000L
    }
}
