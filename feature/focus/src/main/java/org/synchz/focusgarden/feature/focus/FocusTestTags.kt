package org.synchz.focusgarden.feature.focus

import org.synchz.focusgarden.core.domain.FocusPreset
import org.synchz.focusgarden.core.domain.FocusTag

/** Test tags for the Focus screen, so UI tests can find each element. */
object FocusTestTags {
    const val TITLE = "focus_title"
    const val RING = "focus_ring"
    const val START = "focus_start"
    const val PAUSE = "focus_pause"
    const val RESUME = "focus_resume"
    const val CANCEL = "focus_cancel"
    const val DONE = "focus_done"

    /** The mm:ss remaining time text. The CI smoke script reads it. */
    const val REMAINING = "focus_remaining"

    /**
     * The compact mm:ss copy of [REMAINING] in the pinned status line. Present only while a session
     * is running or paused and the ring's digits are not entirely on screen.
     */
    const val PINNED_REMAINING = "focus_pinned_remaining"

    /** Text showing that a session is running or paused. */
    const val SESSION_STATUS = "focus_session_status"

    /** The progress indicator shown until the first load finishes. */
    const val LOADING = "focus_loading"

    /** The message shown when the first load failed. */
    const val ERROR = "focus_error"

    /** The Retry button next to [ERROR]. */
    const val RETRY = "focus_retry"

    /** The message shown when a start, pause, resume, cancel or completion failed. */
    const val OPERATION_ERROR = "focus_operation_error"

    /** The notice that a restart ended the session. */
    const val INTERRUPTED_NOTICE = "focus_interrupted_notice"

    /** The button that dismisses [INTERRUPTED_NOTICE]. */
    const val INTERRUPTED_DISMISS = "focus_interrupted_dismiss"

    /** The Discard session button in the cancel confirmation. */
    const val CONFIRM = "focus_cancel_confirm"

    /** The Keep going button in the cancel confirmation. */
    const val DISMISS = "focus_cancel_dismiss"

    /** The completion message. */
    const val COMPLETED_MESSAGE = "focus_completed_message"

    /** The sprout shown while a completion is on screen. */
    const val CELEBRATION = "focus_celebration"

    /** The row that holds the main controls. */
    const val CONTROLS = "focus_controls"

    /** The pinned area under the content: the status line and the controls. */
    const val ACTIONS = "focus_actions"

    /** The scrolling content above the pinned actions: title, presets, tags, ring and notices. */
    const val CONTENT = "focus_content"

    /** The group of tag chips. */
    const val TAGS = "focus_tags"

    /** The top bar button that opens the preferences sheet. */
    const val PREFERENCES_BUTTON = "focus_preferences_button"

    /** The preferences sheet. */
    const val PREFERENCES_SHEET = "focus_preferences_sheet"

    /** The completion haptic switch row in the preferences sheet. */
    const val PREFERENCES_HAPTICS = "focus_preferences_haptics"

    /** The completion notification switch row in the preferences sheet. */
    const val PREFERENCES_NOTIFICATION = "focus_preferences_notification"

    /** The note that notifications are blocked and completion is shown in the app. */
    const val PREFERENCES_BLOCKED_HINT = "focus_preferences_blocked_hint"

    /** The button next to [PREFERENCES_BLOCKED_HINT] that opens the system notification settings. */
    const val PREFERENCES_OPEN_SETTINGS = "focus_preferences_open_settings"

    /** The message shown when a preference could not be stored. */
    const val PREFERENCES_SAVE_ERROR = "focus_preferences_save_error"

    /** The Close button of the preferences sheet. */
    const val PREFERENCES_CLOSE = "focus_preferences_close"

    private const val PRESET_PREFIX = "focus_preset_"
    private const val TAG_PREFIX = "focus_tag_"

    /** Tag of the chip for [preset]. */
    fun preset(preset: FocusPreset): String = PRESET_PREFIX + preset.name

    /** Tag of the chip for [tag], for example focus_tag_DEEP_WORK. */
    fun tag(tag: FocusTag): String = TAG_PREFIX + tag.name
}
