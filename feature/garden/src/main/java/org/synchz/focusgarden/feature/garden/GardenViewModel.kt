package org.synchz.focusgarden.feature.garden

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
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
 */
@HiltViewModel
class GardenViewModel @Inject constructor(
    private val repository: FocusSessionRepository,
) : ViewModel() {

    val uiState: StateFlow<GardenUiState> = repository.state
        .map(GardenUiState::from)
        .distinctUntilChanged()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            // Loading, not Empty: nothing is known until the repository has read its data.
            initialValue = GardenUiState.Loading,
        )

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
    }
}
