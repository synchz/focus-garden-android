package org.synchz.focusgarden.core.domain

/** Whether the countdown of an active session is moving. */
enum class SessionStatus { RUNNING, PAUSED }

/**
 * The one session that is currently counting down or paused.
 *
 * Time is never stored as "remaining". The remaining time is derived from the fields below and a
 * [Clock] reading, see [FocusRules.remainingMillis].
 *
 * @property id Identifier that is unique within one repository.
 * @property preset The chosen session length.
 * @property status [SessionStatus.RUNNING] or [SessionStatus.PAUSED].
 * @property accumulatedElapsedMillis Focused time banked before the last resume.
 * @property lastResumeMillis Reading of [Clock.elapsedRealtimeMillis] when the session last
 * started or resumed. Only meaningful when compared with readings from the same clock.
 * @property startedAtEpochMillis Wall clock reading ([WallClock]) at the first start. Kept
 * unchanged through pause, resume and process death. Used only to label history. Null for a
 * session that was stored before this field existed.
 * @property tag The label chosen before the start. Kept through pause, resume and process death and
 * copied into the [CompletedSession]. [FocusTag.GENERAL] for a session stored before tags existed.
 */
data class ActiveSession(
    val id: Long,
    val preset: FocusPreset,
    val status: SessionStatus,
    val accumulatedElapsedMillis: Long,
    val lastResumeMillis: Long,
    val startedAtEpochMillis: Long? = null,
    val tag: FocusTag = FocusTag.DEFAULT,
) {
    /** The planned length of this session in milliseconds. */
    val plannedMillis: Long get() = preset.duration.inWholeMilliseconds
}
