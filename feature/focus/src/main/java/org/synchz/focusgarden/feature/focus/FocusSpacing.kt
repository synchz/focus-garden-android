package org.synchz.focusgarden.feature.focus

import androidx.compose.ui.unit.dp

/**
 * Spacing and size steps for the Focus screen. Internal to this module on purpose: it moves to a
 * shared design system module when a second feature needs the same values.
 */
internal object FocusSpacing {
    val xs = 4.dp
    val sm = 8.dp
    val md = 16.dp
    val lg = 24.dp

    /** The smallest size of anything the user can tap. */
    val minTouchTarget = 48.dp

    /** Height of the main action (Start, Pause, Resume). */
    val primaryActionHeight = 56.dp

    val ringMaxSize = 240.dp
    val ringStroke = 16.dp
    val sproutSize = 72.dp
}
