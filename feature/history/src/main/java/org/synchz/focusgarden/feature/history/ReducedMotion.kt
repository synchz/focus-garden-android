package org.synchz.focusgarden.feature.history

import android.content.Context
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect

// The same rule as in :feature:focus and :feature:garden, repeated because features do not depend
// on each other.

/** The animator duration scale of a device with animations switched off. */
private const val NO_ANIMATIONS = 0f

/** True when the system animator duration scale says the user wants no animations. */
internal fun isReducedMotion(animatorDurationScale: Float): Boolean =
    animatorDurationScale == NO_ANIMATIONS

internal fun readAnimatorDurationScale(context: Context): Float =
    Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)

/** Reads the setting once and again every time the screen resumes. */
@Composable
internal fun rememberReduceMotion(): Boolean {
    val context = LocalContext.current
    var reduce by remember { mutableStateOf(isReducedMotion(readAnimatorDurationScale(context))) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        reduce = isReducedMotion(readAnimatorDurationScale(context))
    }
    return reduce
}
