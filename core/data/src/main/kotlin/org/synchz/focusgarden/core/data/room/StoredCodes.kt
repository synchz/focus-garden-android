package org.synchz.focusgarden.core.data.room

import org.synchz.focusgarden.core.domain.FocusPreset
import org.synchz.focusgarden.core.domain.FocusTag
import org.synchz.focusgarden.core.domain.SessionStatus

/**
 * The numbers stored for presets, statuses and tags. They are written down here, and not taken from enum
 * names or ordinals, so renaming or reordering an enum value cannot change what is on disk. The
 * `when` expressions have no `else`, so adding an enum value does not compile until it gets a code.
 * Code 0 is never assigned: it marks a value that could not be mapped (see the 1 to 2 migration).
 * Never change or reuse a code.
 */
internal object StoredCodes {
    const val UNKNOWN = 0

    fun presetCode(preset: FocusPreset): Int = when (preset) {
        FocusPreset.MINUTES_1 -> 1
        FocusPreset.MINUTES_15 -> 15
        FocusPreset.MINUTES_25 -> 25
        FocusPreset.MINUTES_50 -> 50
    }

    fun presetOrNull(code: Int): FocusPreset? = when (code) {
        1 -> FocusPreset.MINUTES_1
        15 -> FocusPreset.MINUTES_15
        25 -> FocusPreset.MINUTES_25
        50 -> FocusPreset.MINUTES_50
        else -> null
    }

    fun statusCode(status: SessionStatus): Int = when (status) {
        SessionStatus.RUNNING -> 1
        SessionStatus.PAUSED -> 2
    }

    fun statusOrNull(code: Int): SessionStatus? = when (code) {
        1 -> SessionStatus.RUNNING
        2 -> SessionStatus.PAUSED
        else -> null
    }

    /** Code of [FocusTag.GENERAL], also the column default that the 2 to 3 migration fills in. */
    const val TAG_GENERAL = 1

    fun tagCode(tag: FocusTag): Int = when (tag) {
        FocusTag.GENERAL -> TAG_GENERAL
        FocusTag.DEEP_WORK -> 2
        FocusTag.STUDY -> 3
        FocusTag.READING -> 4
        FocusTag.CREATIVE -> 5
    }

    /**
     * The tag for [code]. Unlike a preset or a status, a tag never affects timing or credit, so an
     * unknown code (0, or one from a later version) reads as [FocusTag.GENERAL] and the session
     * stays readable. An active row is rewritten from the domain value on its next change, so its
     * unknown code then becomes [TAG_GENERAL]; completed rows are never rewritten.
     */
    fun tagOf(code: Int): FocusTag = when (code) {
        2 -> FocusTag.DEEP_WORK
        3 -> FocusTag.STUDY
        4 -> FocusTag.READING
        5 -> FocusTag.CREATIVE
        else -> FocusTag.GENERAL
    }
}
