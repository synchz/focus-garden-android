package org.synchz.focusgarden.feature.focus

import org.synchz.focusgarden.core.domain.FocusPreset
import org.synchz.focusgarden.core.domain.FocusTag

/**
 * The phase the Focus screen is in. [LOADING] lasts until the repository has read its stored data,
 * so a stored session is never preceded by a flash of Idle. [ERROR] means that read failed and the
 * screen offers Retry.
 */
enum class FocusStatus { LOADING, ERROR, IDLE, RUNNING, PAUSED, COMPLETED }

/** The user action or background step that failed, so the screen can say which one. */
enum class FocusOperation { START, PAUSE, RESUME, CANCEL, COMPLETE, DISMISS_NOTICE }

/** Everything the Focus screen needs to draw itself. */
data class FocusUiState(
    val presets: List<FocusPreset> = FocusPreset.entries,
    val selectedPreset: FocusPreset = FocusPreset.MINUTES_25,
    val tags: List<FocusTag> = FocusTag.entries,
    /**
     * The tag the next session starts with, or the tag of the active session while one is running
     * or paused. [FocusTag.GENERAL] unless the user picks another.
     */
    val selectedTag: FocusTag = FocusTag.DEFAULT,
    val status: FocusStatus = FocusStatus.IDLE,
    val remainingMillis: Long = FocusPreset.MINUTES_25.duration.inWholeMilliseconds,
    val totalMillis: Long = FocusPreset.MINUTES_25.duration.inWholeMilliseconds,
    /** Id of the active session this state shows, or null when there is none. */
    val sessionId: Long? = null,
    /** Id of the session the open cancel confirmation is about, or null when it is closed. */
    val pendingCancelSessionId: Long? = null,
    /** Id of the session a restart ended, while its notice is waiting to be dismissed. */
    val interruptedSessionId: Long? = null,
    /** The operation that last failed and has not succeeded since, or null. */
    val operationError: FocusOperation? = null,
    /** Id of the completed session this state shows while [status] is COMPLETED, otherwise null. */
    val completionId: Long? = null,
) {
    /** Share of the session that is done, from 0 (just started) to 1 (complete). */
    val progress: Float
        get() = RingMotion.progressAt(remainingMillis, totalMillis)

    val canStart: Boolean get() = status == FocusStatus.IDLE || status == FocusStatus.COMPLETED
    val canPause: Boolean get() = status == FocusStatus.RUNNING
    val canResume: Boolean get() = status == FocusStatus.PAUSED
    val canCancel: Boolean get() = status == FocusStatus.RUNNING || status == FocusStatus.PAUSED
}
