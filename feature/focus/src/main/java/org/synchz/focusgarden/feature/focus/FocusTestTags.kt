package org.synchz.focusgarden.feature.focus

import org.synchz.focusgarden.core.domain.FocusPreset

/** Test tags for the Focus screen, so UI tests can find each element. */
object FocusTestTags {
    const val TITLE = "focus_title"
    const val RING = "focus_ring"
    const val START = "focus_start"
    const val PAUSE = "focus_pause"
    const val RESUME = "focus_resume"
    const val CANCEL = "focus_cancel"
    const val DONE = "focus_done"

    /** Text showing that a session is running or paused. */
    const val SESSION_STATUS = "focus_session_status"

    /** The Discard session button in the cancel confirmation. */
    const val CONFIRM = "focus_cancel_confirm"

    /** The Keep going button in the cancel confirmation. */
    const val DISMISS = "focus_cancel_dismiss"

    private const val PRESET_PREFIX = "focus_preset_"

    /** Tag of the chip for [preset]. */
    fun preset(preset: FocusPreset): String = PRESET_PREFIX + preset.name
}
