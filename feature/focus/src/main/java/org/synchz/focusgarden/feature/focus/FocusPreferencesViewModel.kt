package org.synchz.focusgarden.feature.focus

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.synchz.focusgarden.core.domain.FocusPreferences
import org.synchz.focusgarden.core.domain.FocusPreferencesRepository
import org.synchz.focusgarden.core.domain.RepositoryResult

/** What the preferences sheet shows. [loaded] is false until the stored values have been read. */
data class FocusPreferencesUiState(
    val loaded: Boolean = false,
    val hapticsEnabled: Boolean = FocusPreferences().hapticsEnabled,
    val completionNotificationEnabled: Boolean = FocusPreferences().completionNotificationEnabled,
    /** The last change could not be stored. Cleared by the next change that is stored. */
    val saveFailed: Boolean = false,
)

/**
 * Holds the completion feedback preferences for the Focus screen. Depends on the domain contract
 * only. A change shows only once it is stored: the switches follow the repository, not the tap.
 */
@HiltViewModel
class FocusPreferencesViewModel @Inject constructor(
    private val repository: FocusPreferencesRepository,
) : ViewModel() {

    private val saveFailed = MutableStateFlow(false)

    val uiState: StateFlow<FocusPreferencesUiState> = combine(repository.preferences, saveFailed) { prefs, failed ->
        if (prefs == null) {
            FocusPreferencesUiState(saveFailed = failed)
        } else {
            FocusPreferencesUiState(
                loaded = true,
                hapticsEnabled = prefs.hapticsEnabled,
                completionNotificationEnabled = prefs.completionNotificationEnabled,
                saveFailed = failed,
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), FocusPreferencesUiState())

    fun onHapticsChanged(enabled: Boolean) {
        save { repository.setHapticsEnabled(enabled) }
    }

    /**
     * Stores the notification choice. The permission request, when one is needed, has already
     * happened in the route: a denied permission still stores the choice, and the app then falls
     * back to in-app feedback until notifications are allowed (see [NotificationOptIn]).
     */
    fun onCompletionNotificationChanged(enabled: Boolean) {
        save { repository.setCompletionNotificationEnabled(enabled) }
    }

    private fun save(block: suspend () -> RepositoryResult<Unit>) {
        viewModelScope.launch {
            val result = try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            saveFailed.value = result !is RepositoryResult.Success
        }
    }

    private companion object {
        const val STOP_TIMEOUT_MILLIS = 5_000L
    }
}
