package org.synchz.focusgarden.feature.focus

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.synchz.focusgarden.core.domain.ActiveSession
import org.synchz.focusgarden.core.domain.Clock
import org.synchz.focusgarden.core.domain.CompletedSession
import org.synchz.focusgarden.core.domain.FocusPreset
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

    /** Records with an id at or below this value are not shown as a completed message. */
    private val acknowledgedCompletionId = MutableStateFlow(0L)

    /** Emits a clock reading now and, while a session is running, again every tick interval. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private val clockReadings = repository.activeSession
        .map { it?.status == SessionStatus.RUNNING }
        .distinctUntilChanged()
        .flatMapLatest<Boolean, Long> { running ->
            if (!running) {
                flowOf(clock.elapsedRealtimeMillis())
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
        repository.activeSession,
        repository.completedSessions.map { it.lastOrNull() },
        acknowledgedCompletionId,
        clockReadings,
    ) { preset, session, lastCompleted, acknowledgedId, now ->
        buildState(preset, session, lastCompleted, acknowledgedId, now)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
        initialValue = FocusUiState(),
    )

    private fun buildState(
        preset: FocusPreset,
        session: ActiveSession?,
        lastCompleted: CompletedSession?,
        acknowledgedId: Long,
        now: Long,
    ): FocusUiState {
        val presetMillis = preset.duration.inWholeMilliseconds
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
            )
        }
        if (lastCompleted != null && lastCompleted.id > acknowledgedId) {
            return FocusUiState(
                selectedPreset = preset,
                status = FocusStatus.COMPLETED,
                remainingMillis = 0L,
                totalMillis = lastCompleted.focusedMillis,
            )
        }
        return FocusUiState(
            selectedPreset = preset,
            status = FocusStatus.IDLE,
            remainingMillis = presetMillis,
            totalMillis = presetMillis,
        )
    }

    fun onPresetSelected(preset: FocusPreset) {
        selectedPreset.update { preset }
    }

    /**
     * Requests a new session. The one-active-session rule is enforced by the repository, so this
     * does not read [uiState]: that value is stale when nothing is collecting it.
     */
    fun onStartClicked() {
        val preset = selectedPreset.value
        viewModelScope.launch {
            val session = repository.startSession(preset)
            // Ids only grow. Every record of an earlier session is now acknowledged, but this
            // session's own record, when it completes, must still be shown.
            acknowledgedCompletionId.update { maxOf(it, session.id - 1) }
        }
    }

    fun onPauseClicked() {
        viewModelScope.launch { repository.pauseSession() }
    }

    fun onResumeClicked() {
        viewModelScope.launch { repository.resumeSession() }
    }

    fun onCancelClicked() {
        viewModelScope.launch { repository.cancelActiveSession() }
    }

    /** Called when the screen returns to the foreground: reconciles a session that ran out meanwhile. */
    fun onForegrounded() {
        viewModelScope.launch { repository.completeIfExpired() }
    }

    internal companion object {
        const val DEFAULT_TICK_INTERVAL_MILLIS = 1_000L
        private const val STOP_TIMEOUT_MILLIS = 5_000L
    }
}
