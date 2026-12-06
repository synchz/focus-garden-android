package org.synchz.focusgarden.feature.focus

import org.synchz.focusgarden.core.domain.FocusPreset
import org.synchz.focusgarden.core.domain.FocusSession

/** Everything the Focus screen needs to draw itself. */
data class FocusUiState(
    val presets: List<FocusPreset> = FocusPreset.entries,
    val selectedPreset: FocusPreset = FocusPreset.MINUTES_25,
    val activeSession: FocusSession? = null,
) {
    val canStart: Boolean get() = activeSession == null
}
