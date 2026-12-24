package org.synchz.focusgarden.feature.focus

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback

/**
 * Performs one confirmation haptic for a completion this screen watched, when [hapticsEnabled].
 * The id of the last completion handled is saved with the instance state, so rotation, recreation
 * and process restore never repeat it. A completion is marked as handled the moment it is first
 * seen, whether the haptic plays or not, so turning haptics on later does not play an old one.
 *
 * @param onPerformed Called each time the haptic is performed. For tests.
 */
@Composable
internal fun CompletionHaptic(
    completionId: Long?,
    watchedSessionRun: Boolean,
    hapticsEnabled: Boolean,
    onPerformed: () -> Unit,
) {
    var performedId by rememberSaveable { mutableStateOf<Long?>(null) }
    val haptics = LocalHapticFeedback.current
    val perform = CompletionHapticRules.shouldPerform(completionId, performedId, watchedSessionRun, hapticsEnabled)
    val currentOnPerformed by rememberUpdatedState(onPerformed)
    LaunchedEffect(completionId) {
        if (completionId == null) return@LaunchedEffect
        performedId = completionId
        if (perform) {
            haptics.performHapticFeedback(HapticFeedbackType.Confirm)
            currentOnPerformed()
        }
    }
}
