package org.synchz.focusgarden.feature.garden

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.synchz.focusgarden.core.domain.FocusSessionRepository
import org.synchz.focusgarden.core.domain.RepositoryResult
import org.synchz.focusgarden.core.domain.RepositoryStatus

/**
 * Holds the Garden screen state. It depends on the domain contract only and stores nothing of its
 * own: every plant is derived from the repository snapshot by [GardenUiState.from], so a session
 * that completes anywhere in the app shows up here as soon as the repository publishes it.
 *
 * The only thing it keeps is which plant's detail sheet is open, in [SavedStateHandle], so the
 * sheet stays open across rotation and process death and closes when the user dismisses it.
 */
@HiltViewModel
class GardenViewModel @Inject constructor(
    private val repository: FocusSessionRepository,
    private val savedStateHandle: SavedStateHandle,
) : ViewModel() {

    private val selectedSessionId: StateFlow<Long?> =
        savedStateHandle.getStateFlow<Long?>(KEY_SELECTED_SESSION, null)

    // The garden is derived once per repository snapshot. Opening or closing a plant only copies
    // the state with a new selection, so the plant list keeps its identity and the cells skip.
    val uiState: StateFlow<GardenUiState> = combine(
        repository.state.map { GardenUiState.from(it) }.distinctUntilChanged(),
        selectedSessionId,
    ) { garden, selected -> garden.withSelection(selected) }
        .distinctUntilChanged()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            // Loading, not Empty: nothing is known until the repository has read its data.
            initialValue = GardenUiState.Loading,
        )

    /** Opens the detail of the plant for [sessionId]. An id with no shown plant opens nothing. */
    fun onPlantSelected(sessionId: Long) {
        savedStateHandle[KEY_SELECTED_SESSION] = sessionId
    }

    /** Closes the plant detail. */
    fun onDetailDismissed() {
        savedStateHandle[KEY_SELECTED_SESSION] = null
    }

    /** Loads the stored data again after a failed load. The state follows the repository. */
    fun retry() {
        viewModelScope.launch { ignoreFailure { repository.retry() } }
    }

    /**
     * Called when the screen returns to the foreground. A session that ran out while the app was
     * in the background is completed (at most once, by the repository), so its plant appears.
     */
    fun onForegrounded() {
        viewModelScope.launch {
            if (repository.state.value.status != RepositoryStatus.Ready) return@launch
            ignoreFailure { repository.completeIfExpired() }
        }
    }

    /**
     * Runs a repository call whose failure needs no message of its own: the repository keeps its
     * last committed state, and a failed load is already shown as [GardenUiState.Failed].
     */
    private suspend fun ignoreFailure(block: suspend () -> RepositoryResult<*>) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // The state stays as the repository published it.
        }
    }

    private companion object {
        const val STOP_TIMEOUT_MILLIS = 5_000L
        const val KEY_SELECTED_SESSION = "garden_selected_session"
    }
}
