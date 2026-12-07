package org.synchz.focusgarden.core.domain

/**
 * The record of a session that ran to its full length. A session has at most one record.
 *
 * @property id The id of the [ActiveSession] that completed.
 * @property preset The chosen session length.
 * @property focusedMillis Focused time, which is the planned length. Paused time is not counted.
 */
data class CompletedSession(
    val id: Long,
    val preset: FocusPreset,
    val focusedMillis: Long,
)
