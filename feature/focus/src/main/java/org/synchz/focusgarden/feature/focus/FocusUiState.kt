package org.synchz.focusgarden.feature.focus

import org.synchz.focusgarden.core.domain.FocusPreset

/** The phase the Focus screen is in. */
enum class FocusStatus { IDLE, RUNNING, PAUSED, COMPLETED }

/** Everything the Focus screen needs to draw itself. */
data class FocusUiState(
    val presets: List<FocusPreset> = FocusPreset.entries,
    val selectedPreset: FocusPreset = FocusPreset.MINUTES_25,
    val status: FocusStatus = FocusStatus.IDLE,
    val remainingMillis: Long = FocusPreset.MINUTES_25.duration.inWholeMilliseconds,
    val totalMillis: Long = FocusPreset.MINUTES_25.duration.inWholeMilliseconds,
    /** Id of the active session this state shows, or null when there is none. */
    val sessionId: Long? = null,
    /** Id of the session the open cancel confirmation is about, or null when it is closed. */
    val pendingCancelSessionId: Long? = null,
) {
    /** Share of the session that is done, from 0 (just started) to 1 (complete). */
    val progress: Float
        get() = if (totalMillis <= 0L) 0f
        else (1f - remainingMillis.toFloat() / totalMillis.toFloat()).coerceIn(0f, 1f)

    val canStart: Boolean get() = status == FocusStatus.IDLE || status == FocusStatus.COMPLETED
    val canPause: Boolean get() = status == FocusStatus.RUNNING
    val canResume: Boolean get() = status == FocusStatus.PAUSED
    val canCancel: Boolean get() = status == FocusStatus.RUNNING || status == FocusStatus.PAUSED
}
