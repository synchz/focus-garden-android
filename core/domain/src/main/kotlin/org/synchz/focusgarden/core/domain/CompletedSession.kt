package org.synchz.focusgarden.core.domain

import java.time.LocalDate

/**
 * The record of a session that ran to its full length. A session has at most one record.
 *
 * The three history fields that can be null are null only for a record written before they
 * existed (database version 1). A record written by this version always has all of them.
 *
 * @property id The id of the [ActiveSession] that completed.
 * @property preset The chosen session length.
 * @property focusedMillis Focused time, which is the planned length. Paused time is not counted.
 * @property plannedMillis The planned length of the session.
 * @property startedAtEpochMillis Wall clock reading at the first start of the session.
 * @property recordedAtEpochMillis Wall clock reading when this record was written. For a session
 * that expired while the process was dead this is the time the app noticed, not the deadline.
 * @property recordedLocalDate The calendar date of [recordedAtEpochMillis] in the device zone at
 * the time it was written. Computed once and never recomputed, so a later zone change does not move
 * a record to another day.
 * @property recordedZoneId The id of the zone used for [recordedLocalDate].
 * @property tag The label of the session, copied from the [ActiveSession]. [FocusTag.GENERAL] for a
 * record written before tags existed (database version 2 and earlier).
 */
data class CompletedSession(
    val id: Long,
    val preset: FocusPreset,
    val focusedMillis: Long,
    val plannedMillis: Long = preset.duration.inWholeMilliseconds,
    val startedAtEpochMillis: Long? = null,
    val recordedAtEpochMillis: Long? = null,
    val recordedLocalDate: LocalDate? = null,
    val recordedZoneId: String? = null,
    val tag: FocusTag = FocusTag.DEFAULT,
)
