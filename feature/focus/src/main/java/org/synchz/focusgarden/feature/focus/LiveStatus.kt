package org.synchz.focusgarden.feature.focus

/** The one status line that is announced to screen readers when it changes. */
internal enum class LiveStatus { NONE, LOAD_ERROR, OPERATION_ERROR, SESSION, COMPLETED, INTERRUPTED }

/**
 * Picks the single status line that carries the live region, so a screen reader announces one
 * message per change. Errors come first, then the running or paused session, then the completion,
 * then the restart notice. Other status lines stay on screen but are not announced.
 */
internal fun liveStatusOf(state: FocusUiState): LiveStatus = when {
    state.status == FocusStatus.ERROR -> LiveStatus.LOAD_ERROR
    state.status == FocusStatus.LOADING -> LiveStatus.NONE
    state.operationError != null -> LiveStatus.OPERATION_ERROR
    state.status == FocusStatus.RUNNING || state.status == FocusStatus.PAUSED -> LiveStatus.SESSION
    state.status == FocusStatus.COMPLETED -> LiveStatus.COMPLETED
    state.interruptedSessionId != null -> LiveStatus.INTERRUPTED
    else -> LiveStatus.NONE
}
