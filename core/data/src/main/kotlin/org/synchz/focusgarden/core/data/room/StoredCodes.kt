package org.synchz.focusgarden.core.data.room

import org.synchz.focusgarden.core.domain.FocusPreset
import org.synchz.focusgarden.core.domain.SessionStatus

/**
 * The numbers stored for presets and statuses. They are written down here, and not taken from enum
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
}
