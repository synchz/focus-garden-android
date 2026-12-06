package org.synchz.focusgarden.feature.focus

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.synchz.focusgarden.core.domain.FocusPreset
import org.synchz.focusgarden.core.domain.FocusSessionRepository

/** Holds the Focus screen state. It depends on the domain contract only. */
@HiltViewModel
class FocusViewModel @Inject constructor(
    private val repository: FocusSessionRepository,
) : ViewModel() {

    private val selectedPreset = MutableStateFlow(FocusUiState().selectedPreset)

    val uiState: StateFlow<FocusUiState> = combine(
        selectedPreset,
        repository.activeSession,
    ) { preset, session ->
        FocusUiState(selectedPreset = preset, activeSession = session)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
        initialValue = FocusUiState(),
    )

    fun onPresetSelected(preset: FocusPreset) {
        selectedPreset.update { preset }
    }

    /**
     * Requests a new session. The one-active-session rule is enforced by the repository, so this
     * does not read [uiState]: that value is stale when nothing is collecting it.
     */
    fun onStartClicked() {
        val preset = selectedPreset.value
        viewModelScope.launch { repository.startSession(preset) }
    }

    fun onCancelClicked() {
        viewModelScope.launch { repository.cancelActiveSession() }
    }

    private companion object {
        const val STOP_TIMEOUT_MILLIS = 5_000L
    }
}
